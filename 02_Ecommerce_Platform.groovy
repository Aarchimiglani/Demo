/*
 * E-commerce Platform - Jenkins Declarative Pipeline
 * Functional sample for a Maven multi-module repository:
 * product-service/, cart-service/, order-service/ and payment-service/ each contain pom.xml.
 * Each service should also contain a Dockerfile for container builds.
 */

pipeline {
    agent any

    options {
        timestamps()
        timeout(time: 60, unit: 'MINUTES')
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }

    parameters {
        choice(name: 'TARGET_ENV', choices: ['dev', 'qa'], description: 'Deployment namespace')
        booleanParam(name: 'BUILD_IMAGES', defaultValue: true, description: 'Build service container images')
        booleanParam(name: 'PUSH_IMAGES', defaultValue: false, description: 'Push service images to registry')
        booleanParam(name: 'DEPLOY_SERVICES', defaultValue: false, description: 'Deploy services to Kubernetes')
    }

    environment {
        REGISTRY = 'registry.example.invalid'
        IMAGE_PREFIX = 'retail'
    }

    stages {
        stage('Validate Repository') {
            steps {
                script {
                    validateReleaseOptions(params.PUSH_IMAGES, params.DEPLOY_SERVICES)
                    env.RELEASE_TAG = "${env.BUILD_NUMBER}"
                }
                checkout scm
                sh 'git status --short'
                sh 'for service in product-service cart-service order-service payment-service; do test -f "$service/pom.xml" || exit 1; done'
            }
        }

        stage('Toolchain') {
            steps {
                sh 'java -version'
                sh 'mvn -version'
                sh 'docker --version'
            }
        }

        stage('Build and Test Services') {
            parallel {
                stage('Product Service') {
                    steps {
                        sh 'mvn -B -ntp -f product-service/pom.xml clean verify'
                    }
                    post {
                        always {
                            junit allowEmptyResults: true, testResults: 'product-service/**/target/surefire-reports/*.xml'
                        }
                    }
                }
                stage('Cart Service') {
                    steps {
                        sh 'mvn -B -ntp -f cart-service/pom.xml clean verify'
                    }
                    post {
                        always {
                            junit allowEmptyResults: true, testResults: 'cart-service/**/target/surefire-reports/*.xml'
                        }
                    }
                }
                stage('Order Service') {
                    steps {
                        sh 'mvn -B -ntp -f order-service/pom.xml clean verify'
                    }
                    post {
                        always {
                            junit allowEmptyResults: true, testResults: 'order-service/**/target/surefire-reports/*.xml'
                        }
                    }
                }
                stage('Payment Service') {
                    steps {
                        sh 'mvn -B -ntp -f payment-service/pom.xml clean verify'
                    }
                    post {
                        always {
                            junit allowEmptyResults: true, testResults: 'payment-service/**/target/surefire-reports/*.xml'
                        }
                    }
                }
            }
        }

        stage('Archive Service Artifacts') {
            steps {
                archiveArtifacts artifacts: '*/target/*.jar', fingerprint: true
            }
        }

        stage('Build Container Images') {
            when { expression { return params.BUILD_IMAGES } }
            steps {
                script {
                    buildServiceImages(['product-service', 'cart-service', 'order-service', 'payment-service'])
                }
            }
        }

        stage('Push Container Images') {
            when { expression { return params.PUSH_IMAGES } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'retail-registry-creds', usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                    sh '''
                        set +x
                        printf '%s' "$REGISTRY_PASSWORD" | docker login "$REGISTRY" --username "$REGISTRY_USER" --password-stdin
                        for service in product-service cart-service order-service payment-service; do
                            docker push "$REGISTRY/$IMAGE_PREFIX/$service:$RELEASE_TAG"
                        done
                        docker logout "$REGISTRY"
                    '''
                }
            }
        }

        stage('Deploy to Kubernetes') {
            when { expression { return params.DEPLOY_SERVICES } }
            steps {
                script {
                    deployServiceImages(['product-service', 'cart-service', 'order-service', 'payment-service'], params.TARGET_ENV)
                }
            }
        }

        stage('Verify Deployments') {
            when { expression { return params.DEPLOY_SERVICES } }
            steps {
                sh '''
                    for service in product-service cart-service order-service payment-service; do
                        kubectl -n "$TARGET_ENV" rollout status deployment/"$service" --timeout=180s
                        kubectl -n "$TARGET_ENV" get deployment "$service"
                    done
                '''
            }
        }
    }

    post {
        success {
            echo "Retail platform build ${env.BUILD_NUMBER} completed successfully."
        }
        failure {
            echo 'Retail platform pipeline failed. Check the failed service stage and test reports.'
        }
        always {
            archiveArtifacts artifacts: '*/target/surefire-reports/*.xml', allowEmptyArchive: true
            cleanWs()
        }
    }
}

// Validate option combinations before running expensive build or deployment steps.
def validateReleaseOptions(boolean pushImages, boolean deployServices) {
    if (deployServices && !pushImages) {
        error('DEPLOY_SERVICES requires PUSH_IMAGES to be enabled.')
    }
}

// Build each service image from its own Dockerfile and Maven output directory.
def buildServiceImages(List<String> services) {
    services.each { service ->
        sh "test -f '${service}/Dockerfile'"
        sh "docker build --pull -t '${env.REGISTRY}/${env.IMAGE_PREFIX}/${service}:${env.RELEASE_TAG}' '${service}'"
    }
}

// Update the existing Kubernetes Deployment for each service and wait for rollout.
def deployServiceImages(List<String> services, String namespace) {
    services.each { service ->
        sh "kubectl -n '${namespace}' set image deployment/'${service}' '${service}'='${env.REGISTRY}/${env.IMAGE_PREFIX}/${service}:${env.RELEASE_TAG}'"
    }
}
