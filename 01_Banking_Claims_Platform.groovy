/*
 * Banking Claims Platform - Jenkins Declarative Pipeline
 * Functional sample: expects a Maven project with pom.xml and a Dockerfile.
 * Optional publish/deploy steps require Jenkins credentials and target infrastructure.
 */

pipeline {
    agent any

    options {
        timestamps()
        timeout(time: 45, unit: 'MINUTES')
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }

    parameters {
        choice(name: 'TARGET_ENV', choices: ['dev', 'qa'], description: 'Deployment target')
        booleanParam(name: 'BUILD_CONTAINER', defaultValue: true, description: 'Build a Docker image')
        booleanParam(name: 'PUSH_CONTAINER', defaultValue: false, description: 'Push image to the configured registry')
        booleanParam(name: 'DEPLOY_TO_K8S', defaultValue: false, description: 'Deploy to Kubernetes')
    }

    environment {
        APP_NAME = 'claims-service'
        REGISTRY = 'registry.example.invalid'
        IMAGE_NAME = "${REGISTRY}/banking/claims-service"
        K8S_DEPLOYMENT = 'claims-service'
        K8S_CONTAINER = 'claims-service'
    }

    stages {
        stage('Validate Input') {
            steps {
                script {
                    validateOptions(params.PUSH_CONTAINER, params.DEPLOY_TO_K8S)
                    env.IMAGE_TAG = "${env.BUILD_NUMBER}-${env.GIT_COMMIT ?: 'local'}"
                }
            }
        }

        stage('Checkout') {
            steps {
                checkout scm
                sh 'git status --short'
                sh 'git log -1 --oneline'
            }
        }

        stage('Toolchain Validation') {
            steps {
                sh 'java -version'
                sh 'mvn -version'
                sh 'git --version'
            }
        }

        stage('Validate Project') {
            steps {
                sh 'test -f pom.xml'
                sh 'mvn -B -ntp validate'
            }
        }

        stage('Compile') {
            steps {
                sh 'mvn -B -ntp -DskipTests compile'
            }
        }

        stage('Unit Tests') {
            steps {
                sh 'mvn -B -ntp test'
            }
            post {
                always {
                    junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml'
                }
            }
        }

        stage('Static Analysis') {
            steps {
                sh 'mvn -B -ntp -DskipTests verify'
            }
        }

        stage('Package') {
            steps {
                sh 'mvn -B -ntp -DskipTests package'
                archiveArtifacts artifacts: '**/target/*.jar', fingerprint: true
            }
        }

        stage('Build Container') {
            when { expression { return params.BUILD_CONTAINER } }
            steps {
                sh 'test -f Dockerfile'
                sh 'docker build --pull -t "$IMAGE_NAME:$IMAGE_TAG" .'
            }
        }

        stage('Push Container') {
            when { expression { return params.PUSH_CONTAINER } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'banking-registry-creds', usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                    sh '''
                        set +x
                        printf '%s' "$REGISTRY_PASSWORD" | docker login "$REGISTRY" --username "$REGISTRY_USER" --password-stdin
                        docker push "$IMAGE_NAME:$IMAGE_TAG"
                        docker logout "$REGISTRY"
                    '''
                }
            }
        }

        stage('Deploy to Kubernetes') {
            when { expression { return params.DEPLOY_TO_K8S } }
            steps {
                sh '''
                    kubectl config current-context
                    kubectl -n "$TARGET_ENV" set image deployment/"$K8S_DEPLOYMENT" \
                      "$K8S_CONTAINER"="$IMAGE_NAME:$IMAGE_TAG"
                    kubectl -n "$TARGET_ENV" rollout status deployment/"$K8S_DEPLOYMENT" --timeout=180s
                '''
            }
        }

        stage('Deployment Smoke Test') {
            when { expression { return params.DEPLOY_TO_K8S } }
            steps {
                sh '''
                    kubectl -n "$TARGET_ENV" get deployment "$K8S_DEPLOYMENT"
                    kubectl -n "$TARGET_ENV" get pods -l app="$K8S_DEPLOYMENT" --no-headers
                '''
            }
        }
    }

    post {
        success {
            echo "Claims service pipeline completed: ${env.BUILD_NUMBER}"
        }
        failure {
            echo "Claims service pipeline failed. Review stage logs and test reports."
        }
        always {
            archiveArtifacts artifacts: '**/target/*.jar, **/target/surefire-reports/*.xml', allowEmptyArchive: true
            cleanWs()
        }
    }
}

// Keep helper methods small and focused to make the pipeline easier to maintain.
def validateOptions(boolean pushImage, boolean deploy) {
    if (deploy && !pushImage) {
        error('DEPLOY_TO_K8S requires PUSH_CONTAINER to be enabled.')
    }
}
