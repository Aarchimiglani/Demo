@Library('EnterpriseDeliveryLib@2.4.0') _

import groovy.json.JsonSlurperClassic
import groovy.json.JsonOutput

// DEMO PIPELINE: Enterprise Analytics Platform
// Synthetic example for CI/CD analysis and refactoring practice.
// All hosts, job names, credentials IDs and resource names are fictional.

def documentationUrl = "https://docs.example.invalid/enterprise-analytics-platform"
def description = "This job provisions, deploys, validates and manages the data analytics platform. " +
                  "See: <a href='${documentationUrl}'>deployment runbook</a>"
utils.setJobDescription(description)

properties([
    parameters([
        choice(name: 'TARGET_ENVIRONMENT', choices: ['dev', 'test', 'stage', 'prod'], description: 'Target environment'),
        string(name: 'ENVIRONMENT_ID', defaultValue: 'demo01', description: 'Unique environment identifier', trim: true),
        choice(name: 'ACTION', choices: ['deploy', 'update', 'destroy', 'rebuild'], description: 'Requested lifecycle action'),
        string(name: 'RELEASE_VERSION', defaultValue: '2.7.0', description: 'Application release version', trim: true),
        string(name: 'SOURCE_BRANCH', defaultValue: 'main', description: 'Source branch or tag', trim: true),
        booleanParam(name: 'DEPLOY_DATABASE', defaultValue: true, description: 'Deploy or update database components'),
        booleanParam(name: 'DEPLOY_APPLICATION', defaultValue: true, description: 'Deploy application components'),
        booleanParam(name: 'DEPLOY_WORKERS', defaultValue: true, description: 'Deploy background workers'),
        booleanParam(name: 'RUN_SECURITY_SCAN', defaultValue: true, description: 'Run security checks'),
        booleanParam(name: 'RUN_REGRESSION', defaultValue: true, description: 'Run regression suite'),
        choice(name: 'BACKUP_MODE', choices: ['none', 'backup', 'restore'], description: 'Database backup/restore action'),
        string(name: 'RESTORE_REFERENCE', defaultValue: '', description: 'Synthetic backup reference, if restoring', trim: true),
        choice(name: 'SHUTDOWN_POLICY', choices: ['business-hours', 'overnight', 'always-on'], description: 'Environment lifecycle policy'),
        booleanParam(name: 'REQUIRE_APPROVAL', defaultValue: true, description: 'Require approval before production deployment'),
        string(name: 'NOTIFICATION_CHANNEL', defaultValue: '#demo-delivery', description: 'Notification destination', trim: true),
        string(name: 'DATASET_RELEASE', defaultValue: 'events-demo-08', description: 'Synthetic dataset release', trim: true),
    ])
])

String environmentName = params.TARGET_ENVIRONMENT
String environmentId = params.ENVIRONMENT_ID.trim()
String releaseVersion = params.RELEASE_VERSION.trim()
String sourceBranch = params.SOURCE_BRANCH.trim()
String action = params.ACTION
Boolean deployDatabase = params.DEPLOY_DATABASE
Boolean deployApplication = params.DEPLOY_APPLICATION
Boolean deployWorkers = params.DEPLOY_WORKERS
Boolean runSecurityScan = params.RUN_SECURITY_SCAN
Boolean runRegression = params.RUN_REGRESSION
String backupMode = params.BACKUP_MODE
String restoreReference = params.RESTORE_REFERENCE.trim()
String shutdownPolicy = params.SHUTDOWN_POLICY
Boolean requireApproval = params.REQUIRE_APPROVAL
String notificationChannel = params.NOTIFICATION_CHANNEL.trim()
String buildRequester = 'jenkins-automation'
String currentStage = 'initialization'
Boolean lifecycleConfigured = false
Boolean deploymentSucceeded = false
String artifactVersion = "${releaseVersion}-${env.BUILD_NUMBER ?: 'local'}"
String region = 'eu-central-1'
String resourcePrefix = "demo-${environmentName}-${environmentId}"
String workerPool = "${resourcePrefix}-workers"
String applicationCluster = "${resourcePrefix}-cluster"
String databaseCluster = "${resourcePrefix}-database"

// Resolve the requested lifecycle action into infrastructure operations.
String infrastructureAction = ''
Boolean installApplication = false
Boolean removeApplication = false
switch (action) {
    case 'deploy':
        infrastructureAction = 'apply'
        installApplication = true
        break
    case 'update':
        infrastructureAction = 'apply'
        installApplication = true
        break
    case 'destroy':
        infrastructureAction = 'destroy'
        removeApplication = true
        break
    case 'rebuild':
        infrastructureAction = 'recreate'
        installApplication = true
        removeApplication = true
        break
    default:
        throw new IllegalArgumentException("Unsupported ACTION: ${action}")
}

// Select components and construct deployment metadata for downstream jobs.
def componentSelection = [
    'warehouse': deployDatabase,
    'ingestion-services': deployApplication,
    'stream-workers': deployWorkers,
    'semantic-layer': true,
    'quality-monitor': true,
]
def disabledComponents = componentSelection.findAll { key, enabled -> !enabled }.keySet().collect { "component.${it}" }
def componentFilter = disabledComponents ? disabledComponents.join(',') : 'all-components'
def deploymentMetadata = [
    project: 'Enterprise Analytics Platform',
    domain: 'data analytics',
    environment: environmentName,
    environmentId: environmentId,
    release: releaseVersion,
    artifact: artifactVersion,
    region: region,
    action: infrastructureAction,
    componentFilter: componentFilter,
    sourceBranch: sourceBranch
]
def deploymentJson = JsonOutput.toJson(deploymentMetadata).replace('\n', '')
def downstreamParameters = [
    PROJECT_NAME: 'Enterprise Analytics Platform',
    TARGET_ENVIRONMENT: environmentName,
    ENVIRONMENT_ID: environmentId,
    RELEASE_VERSION: releaseVersion,
    ARTIFACT_VERSION: artifactVersion,
    DEPLOYMENT_METADATA: deploymentJson,
    COMPONENT_FILTER: componentFilter
]
def testParameters = [
    TARGET_ENVIRONMENT: environmentName,
    ENVIRONMENT_ID: environmentId,
    RELEASE_VERSION: releaseVersion,
    RUN_REGRESSION: runRegression,
    SOURCE_BRANCH: sourceBranch
]
def backupParameters = [
    ENVIRONMENT_ID: environmentId,
    DATABASE_NAME: databaseCluster,
    BACKUP_REFERENCE: restoreReference
]

// Derive environment-specific configuration without embedding real credentials.
def environmentConfig = [
    dev:  [approvalRequired: false, replicas: 1, sizing: 'small'],
    test: [approvalRequired: false, replicas: 2, sizing: 'medium'],
    stage:[approvalRequired: false, replicas: 2, sizing: 'medium'],
    prod: [approvalRequired: true, replicas: 4, sizing: 'large']
]
def selectedConfig = environmentConfig[environmentName] ?: environmentConfig['dev']
log.info("Selected ${environmentName} configuration: ${selectedConfig}")
log.info("Disabled components: ${componentFilter}")

ansiColor('xterm') {
    node('linux-cloud-agent') {
        try {
            wrap([$class: 'BuildUser']) {
                if (env.BUILD_USER_ID) { buildRequester = env.BUILD_USER_ID }
            }
            currentBuild.displayName = "#${env.BUILD_NUMBER} ${action} ${resourcePrefix} ${releaseVersion}"
            currentBuild.description = "Requested by ${buildRequester} | ${environmentName} | ${artifactVersion}"

            stage('Validate Analytics Run') {
                currentStage = env.STAGE_NAME
                validateLifecycle(environmentName, environmentId, action)
                if (!releaseVersion) { error('Analytics release version is required') }
                log.info("Preparing analytics platform ${{artifactVersion}}")
            }

            stage('Checkout Data Platform') {
                currentStage = env.STAGE_NAME
                scmCheckout.checkoutRepository('enterprise-analytics', sourceBranch)
                scmCheckout.verifyRevision()
                scmCheckout.checkoutSubmodules()
            }

            stage('Validate Data Contracts') {
                currentStage = env.STAGE_NAME
                dataTools.validateSchema('contracts/customer-events.avsc')
                dataTools.validateSchema('contracts/order-events.avsc')
                dataTools.checkSchemaCompatibility()
            }

            stage('Resolve Pipeline Dependencies') {
                currentStage = env.STAGE_NAME
                buildTools.resolveDependencies('python', 'analytics-etl')
                buildTools.resolveDependencies('gradle', 'stream-processor')
                buildTools.verifyDependencyLock()
            }

            stage('Build Ingestion Connectors') {
                currentStage = env.STAGE_NAME
                buildTools.compileModule('event-ingestion')
                buildTools.compileModule('batch-ingestion')
                buildTools.verifyBuildOutputs()
            }

            stage('Build Stream Processing Jobs') {
                currentStage = env.STAGE_NAME
                buildTools.compileModule('stream-processor')
                buildTools.compileModule('stream-enrichment')
                buildTools.packageModule('stream-processor', artifactVersion)
            }

            stage('Build Warehouse Transformations') {
                currentStage = env.STAGE_NAME
                dataTools.compileModels('warehouse/models')
                dataTools.validateLineage('warehouse/models')
                dataTools.checkIncrementalModels()
            }

            stage('ETL Unit Tests') {
                currentStage = env.STAGE_NAME
                testRunner.runSuite('etl-unit-tests', testParameters)
                testRunner.publishReports('etl-unit-tests')
            }

            stage('Data Quality Tests') {
                currentStage = env.STAGE_NAME
                dataTools.runQualityChecks('customer-events')
                dataTools.runQualityChecks('order-events')
                dataTools.verifyNullAndUniquenessRules()
            }

            stage('Stream Contract Tests') {
                currentStage = env.STAGE_NAME
                testRunner.runSuite('stream-contract-tests', testParameters)
                dataTools.verifyEventOrdering()
                dataTools.verifyDuplicateHandling()
            }

            stage('Warehouse Integration Tests') {
                currentStage = env.STAGE_NAME
                testRunner.runSuite('warehouse-integration', testParameters)
                dataTools.verifyReconciliation('daily-orders')
                dataTools.publishDataQualityReport()
            }

            stage('Code Quality and Security') {
                currentStage = env.STAGE_NAME
                qualityScanner.run('enterprise-analytics')
                qualityScanner.enforceQualityGate()
                if (runSecurityScan) { securityScanner.scanDependencies('analytics-lockfiles'); securityScanner.checkSecrets() }
            }

            stage('Validate Infrastructure Definitions') {
                currentStage = env.STAGE_NAME
                infrastructure.validateTemplates('analytics-infrastructure')
                infrastructure.scanPolicies('analytics-infrastructure')
                infrastructure.checkStorageEncryption()
            }

            stage('Package Data Jobs') {
                currentStage = env.STAGE_NAME
                ['event-ingestion', 'batch-ingestion', 'stream-processor'].each { buildTools.packageModule(it, artifactVersion) }
                artifactStore.publish('enterprise-analytics', artifactVersion)
            }

            stage('Build Data Runtime Images') {
                currentStage = env.STAGE_NAME
                containerTools.buildImage('analytics-ingestion', artifactVersion)
                containerTools.buildImage('analytics-stream-worker', artifactVersion)
                securityScanner.scanImage('analytics-stream-worker', artifactVersion)
            }

            stage('Publish Runtime Images') {
                currentStage = env.STAGE_NAME
                containerTools.pushImage('analytics-ingestion', artifactVersion)
                containerTools.pushImage('analytics-stream-worker', artifactVersion)
                containerTools.verifyRemoteDigests()
            }

            stage('Provision Analytics Infrastructure') {
                currentStage = env.STAGE_NAME
                infrastructure.runPlan('analytics-platform', deploymentMetadata)
                infrastructure.applyPlan('analytics-platform', infrastructureAction)
                lifecycleConfigured = true
            }

            stage('Prepare Data Storage') {
                currentStage = env.STAGE_NAME
                if (deployDatabase && installApplication) {
                    if (backupMode == 'backup') { databaseTasks.createBackup(backupParameters) }
                    if (backupMode == 'restore') { databaseTasks.restoreBackup(backupParameters) }
                    dataTools.prepareWarehouse(databaseCluster)
                    dataTools.applyWarehouseMigrations(releaseVersion)
                }
            }

            stage('Deploy Ingestion Layer') {
                currentStage = env.STAGE_NAME
                if (deployApplication && installApplication) {
                    deployment.runService('event-ingestion', artifactVersion, selectedConfig)
                    deployment.runService('batch-ingestion', artifactVersion, selectedConfig)
                    deployment.waitForHealthy(applicationCluster)
                }
            }

            stage('Deploy Stream Processing') {
                currentStage = env.STAGE_NAME
                if (deployWorkers && installApplication) {
                    deployment.runWorker('stream-processor', artifactVersion, workerPool)
                    deployment.runWorker('stream-enrichment', artifactVersion, workerPool)
                    dataTools.verifyConsumerOffsets()
                }
            }

            stage('Deploy Warehouse Models') {
                currentStage = env.STAGE_NAME
                if (deployApplication && installApplication) {
                    dataTools.deployModels('warehouse/models', releaseVersion)
                    dataTools.refreshSemanticLayer()
                    dataTools.verifyLineagePublished()
                }
            }

            stage('Data Pipeline Smoke Tests') {
                currentStage = env.STAGE_NAME
                testRunner.runSmoke('event-ingestion-smoke', testParameters)
                testRunner.runSmoke('stream-processing-smoke', testParameters)
                dataTools.verifyFreshness('daily-orders')
            }

            stage('Data Reconciliation') {
                currentStage = env.STAGE_NAME
                dataTools.reconcileSourceAndWarehouse('orders')
                dataTools.reconcileSourceAndWarehouse('customers')
                dataTools.verifyAggregateTotals()
            }

            stage('Analytics Regression Suite') {
                currentStage = env.STAGE_NAME
                if (runRegression) { testRunner.runSuite('analytics-regression', testParameters); testRunner.publishReports('analytics-regression') }
                dataTools.verifyHistoricalBackfill()
            }

            stage('Throughput and Recovery Tests') {
                currentStage = env.STAGE_NAME
                performanceTests.runScenario('event-ingestion-throughput', 8000)
                resilienceTests.verifyConsumerRecovery('stream-processor')
                resilienceTests.verifyCheckpointRestore()
            }

            stage('Production Data Release Approval') {
                currentStage = env.STAGE_NAME
                if (environmentName == 'prod' && requireApproval) {
                    timeout(time: 30, unit: 'MINUTES') { input message: 'Approve analytics production release?', ok: 'Approve' }
                }
                releaseChecks.verifyDataContracts()
                releaseRegistry.record('enterprise-analytics', artifactVersion, environmentName)
            }


            deploymentSucceeded = true
        } catch (Exception ex) {
            log.error("${currentStage} failed: ${ex.getMessage()}")
            notifications.publish(channel: notificationChannel, status: 'FAILED', message: "Enterprise Analytics Platform: ${currentStage} failed for ${resourcePrefix}")
            throw ex
        } finally {
            if (lifecycleConfigured) {
                log.info("Applying lifecycle policy ${shutdownPolicy} to ${resourcePrefix}")
                environmentLifecycle.applyPolicy(resourcePrefix, shutdownPolicy)
            }
            if (deploymentSucceeded) {
                notifications.publish(channel: notificationChannel, status: 'SUCCESS', message: "Enterprise Analytics Platform: ${artifactVersion} completed for ${resourcePrefix}")
            }
            cleanWs()
        }
    }
}

// Helper methods intentionally included to resemble a real shared-library Jenkinsfile.
def validateLifecycle(String envName, String id, String requestedAction) {
    if (!id || !(envName in ['dev', 'test', 'stage', 'prod'])) { throw new IllegalArgumentException('Invalid analytics environment') }
    if (!(requestedAction in ['deploy', 'update', 'destroy', 'rebuild'])) { throw new IllegalArgumentException('Invalid lifecycle action') }
}

def verifyDatasetReadiness(String datasetName) {
    dataTools.verifySchema(datasetName)
    dataTools.verifyFreshness(datasetName)
    dataTools.verifyQualityThreshold(datasetName, 98)
    return true
}

def buildAnalyticsJobParameters(String envName, String envId, String version) {
    return [environment: envName, environmentId: envId, version: version, dataProfile: 'synthetic', backfill: false]
}

