@Library('EnterpriseDeliveryLib@2.4.0') _

import groovy.json.JsonSlurperClassic
import groovy.json.JsonOutput

// DEMO PIPELINE: Fleet Operations Platform
// Synthetic example for CI/CD analysis and refactoring practice.
// All hosts, job names, credentials IDs and resource names are fictional.

def documentationUrl = "https://docs.example.invalid/fleet-operations-platform"
def description = "This job provisions, deploys, validates and manages the logistics platform. " +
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
        string(name: 'FLEET_PROFILE', defaultValue: 'regional-demo', description: 'Synthetic fleet profile', trim: true),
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
    'fleet-db': deployDatabase,
    'dispatch-services': deployApplication,
    'tracking-workers': deployWorkers,
    'route-planner': true,
    'operations-console': true,
]
def disabledComponents = componentSelection.findAll { key, enabled -> !enabled }.keySet().collect { "component.${it}" }
def componentFilter = disabledComponents ? disabledComponents.join(',') : 'all-components'
def deploymentMetadata = [
    project: 'Fleet Operations Platform',
    domain: 'logistics',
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
    PROJECT_NAME: 'Fleet Operations Platform',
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

            stage('Validate Fleet Release') {
                currentStage = env.STAGE_NAME
                validateLifecycle(environmentName, environmentId, action)
                if (!releaseVersion || !sourceBranch) { error('Fleet release details are incomplete') }
                log.info("Preparing fleet operations release ${{artifactVersion}}")
            }

            stage('Checkout Logistics Platform') {
                checkoutLogisticsPlatform()
            }

            stage('Validate Route and Shipment Schemas') {
                currentStage = env.STAGE_NAME
                apiValidator.validateOpenApi('contracts/fleet-api.yaml')
                dataTools.validateSchema('contracts/shipment-event.json')
                dataTools.validateSchema('contracts/route-plan.json')
            }

            stage('Resolve Fleet Dependencies') {
                resolveFleetDependencies()
            }

            stage('Build Dispatch Service') {
                buildDispatchService()
            }

            stage('Build Tracking Services') {
                buildTrackingServices()
            }

            stage('Build Operations Console') {
                buildOperationsConsole()
            }

            stage('Dispatch Unit Tests') {
                dispatchUnitTests()
            }

            stage('Tracking Unit Tests') {
                trackingUnitTests()
            }

            stage('Route Optimization Tests') {
                routeOptimizationTests()
            }

            stage('External Carrier Contract Tests') {
                externalCarrierContractTests()
            }

            stage('Database and Event Store Checks') {
                databaseAndEventStoreChecks()
            }

            stage('Quality and Security Review') {
                currentStage = env.STAGE_NAME
                qualityScanner.run('fleet-operations-platform')
                qualityScanner.enforceQualityGate()
                if (runSecurityScan) { securityScanner.scanDependencies('fleet-lockfiles'); securityScanner.scanSource('fleet-operations-platform') }
            }

            stage('Package Fleet Services') {
                packageFleetServices()
            }

            stage('Build Fleet Container Images') {
                buildFleetContainerImages()
            }

            stage('Scan and Publish Images') {
                scanAndPublishImages()
            }

            stage('Provision Fleet Infrastructure') {
                currentStage = env.STAGE_NAME
                infrastructure.runPlan('fleet-platform', deploymentMetadata)
                infrastructure.applyPlan('fleet-platform', infrastructureAction)
                lifecycleConfigured = true
            }

            stage('Prepare Fleet Database') {
                prepareFleetDatabase()
            }

            stage('Deploy Dispatch and Route Services') {
                deployDispatchAndRouteServices()
            }

            stage('Deploy Tracking Workers') {
                deployTrackingWorkers()
            }

            stage('Deploy Operations Console') {
                deployOperationsConsole()
            }

            stage('Fleet Workflow Smoke Tests') {
                fleetWorkflowSmokeTests()
            }

            stage('End-to-End Fleet Tests') {
                endToEndFleetTests()
            }

            stage('Peak Traffic and GPS Load Tests') {
                peakTrafficAndGpsLoadTests()
            }

            stage('Failover and Recovery Tests') {
                failoverAndRecoveryTests()
            }

            stage('Production Rollout Approval') {
                productionRolloutApproval()
            }


            deploymentSucceeded = true
        } catch (Exception ex) {
            log.error("${currentStage} failed: ${ex.getMessage()}")
            notifications.publish(channel: notificationChannel, status: 'FAILED', message: "Fleet Operations Platform: ${currentStage} failed for ${resourcePrefix}")
            throw ex
        } finally {
            if (lifecycleConfigured) {
                log.info("Applying lifecycle policy ${shutdownPolicy} to ${resourcePrefix}")
                environmentLifecycle.applyPolicy(resourcePrefix, shutdownPolicy)
            }
            if (deploymentSucceeded) {
                notifications.publish(channel: notificationChannel, status: 'SUCCESS', message: "Fleet Operations Platform: ${artifactVersion} completed for ${resourcePrefix}")
            }
            cleanWs()
        }
    }
}

// Helper methods intentionally included to resemble a real shared-library Jenkinsfile.
def validateLifecycle(String envName, String id, String requestedAction) {
    if (!id || !(envName in ['dev', 'test', 'stage', 'prod'])) { throw new IllegalArgumentException('Invalid fleet environment') }
    if (!(requestedAction in ['deploy', 'update', 'destroy', 'rebuild'])) { throw new IllegalArgumentException('Invalid lifecycle action') }
}

def verifyFleetComponents(List components) {
    components.each { component -> releaseChecks.verifyRequiredService(component) }
    return true
}

def buildFleetDeploymentMap(String envName, String id, String version) {
    return [environment: envName, environmentId: id, version: version, rolloutStrategy: 'rolling', gpsStreamEnabled: true]
}

// ------------------------------------------------------------------------------
// STRATEGY 1: EXTRACTED HEAVY HELPER METHODS (Hybrid Safe ~45 KB • Keeps Light Stages Inline)
// ------------------------------------------------------------------------------
void checkoutLogisticsPlatform() {
    currentStage = env.STAGE_NAME
    scmCheckout.checkoutRepository('fleet-operations-platform', sourceBranch)
    scmCheckout.verifyRevision()
    scmCheckout.verifySubmoduleVersions()
}

void resolveFleetDependencies() {
    currentStage = env.STAGE_NAME
    buildTools.resolveDependencies('gradle', 'fleet-services')
    buildTools.resolveDependencies('npm', 'operations-console')
    buildTools.verifyDependencyLock()
}

void buildDispatchService() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('dispatch-service')
    buildTools.compileModule('route-planner')
    buildTools.verifyBuildOutputs()
}

void buildTrackingServices() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('vehicle-tracking')
    buildTools.compileModule('shipment-tracking')
    buildTools.compileModule('geofence-worker')
}

void buildOperationsConsole() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('operations-console')
    buildTools.runFrontendLint('operations-console')
    buildTools.packageModule('operations-console', artifactVersion)
}

void dispatchUnitTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('dispatch-unit-tests', testParameters)
    testRunner.runSuite('route-planner-tests', testParameters)
    testRunner.publishReports('dispatch-tests')
}

void trackingUnitTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('vehicle-tracking-tests', testParameters)
    testRunner.runSuite('shipment-tracking-tests', testParameters)
    testRunner.runSuite('geofence-tests', testParameters)
}

void routeOptimizationTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('route-optimization-tests', testParameters)
    performanceTests.verifyRouteCalculationBudget('route-planner', 2500)
    testRunner.publishReports('route-optimization')
}

void externalCarrierContractTests() {
    currentStage = env.STAGE_NAME
    apiValidator.checkBackwardCompatibility('carrier-adapter-api')
    testRunner.runSuite('carrier-contract-tests', testParameters)
    apiValidator.validateWebhookSchemas()
}

void databaseAndEventStoreChecks() {
    currentStage = env.STAGE_NAME
    databaseTasks.validateMigrations('fleet-schema')
    dataTools.verifyEventRetentionPolicy('shipment-events')
    databaseTasks.verifyRollbackScripts()
}

void packageFleetServices() {
    currentStage = env.STAGE_NAME
    ['dispatch-service', 'route-planner', 'vehicle-tracking', 'shipment-tracking'].each { buildTools.packageModule(it, artifactVersion) }
    artifactStore.publish('fleet-operations-platform', artifactVersion)
}

void buildFleetContainerImages() {
    currentStage = env.STAGE_NAME
    containerTools.buildImage('dispatch-service', artifactVersion)
    containerTools.buildImage('tracking-worker', artifactVersion)
    containerTools.buildImage('geofence-worker', artifactVersion)
}

void scanAndPublishImages() {
    currentStage = env.STAGE_NAME
    securityScanner.scanImage('dispatch-service', artifactVersion)
    securityScanner.scanImage('tracking-worker', artifactVersion)
    containerTools.pushImage('dispatch-service', artifactVersion)
    containerTools.pushImage('tracking-worker', artifactVersion)
}

void prepareFleetDatabase() {
    currentStage = env.STAGE_NAME
    if (deployDatabase && installApplication) {
    if (backupMode == 'backup') { databaseTasks.createBackup(backupParameters) }
    if (backupMode == 'restore') { databaseTasks.restoreBackup(backupParameters) }
    databaseTasks.applyMigrations('fleet-schema', releaseVersion)
    }
}

void deployDispatchAndRouteServices() {
    currentStage = env.STAGE_NAME
    if (deployApplication && installApplication) {
    deployment.runService('dispatch-service', artifactVersion, selectedConfig)
    deployment.runService('route-planner', artifactVersion, selectedConfig)
    deployment.waitForHealthy(applicationCluster)
    }
}

void deployTrackingWorkers() {
    currentStage = env.STAGE_NAME
    if (deployWorkers && installApplication) {
    deployment.runWorker('vehicle-tracking', artifactVersion, workerPool)
    deployment.runWorker('shipment-tracking', artifactVersion, workerPool)
    deployment.runWorker('geofence-worker', artifactVersion, workerPool)
    }
}

void deployOperationsConsole() {
    currentStage = env.STAGE_NAME
    if (deployApplication && installApplication) {
    deployment.runFrontend('operations-console', artifactVersion, selectedConfig)
    deployment.verifyIngress('fleet-console')
    }
}

void fleetWorkflowSmokeTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSmoke('dispatch-assignment', testParameters)
    testRunner.runSmoke('shipment-status-update', testParameters)
    testRunner.runSmoke('vehicle-geofence-event', testParameters)
}

void endToEndFleetTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('fleet-e2e-tests', testParameters)
    testRunner.verifyEventPropagation('shipment-events')
    testRunner.publishReports('fleet-e2e')
}

void peakTrafficAndGpsLoadTests() {
    currentStage = env.STAGE_NAME
    performanceTests.runScenario('gps-event-ingestion', 12000)
    performanceTests.runScenario('dispatch-search', 500)
    performanceTests.publishReport()
}

void failoverAndRecoveryTests() {
    currentStage = env.STAGE_NAME
    resilienceTests.verifyWorkerRestart('vehicle-tracking')
    resilienceTests.verifyQueueRecovery('shipment-events')
    resilienceTests.verifyDatabaseRecovery(databaseCluster)
}

void productionRolloutApproval() {
    currentStage = env.STAGE_NAME
    if (environmentName == 'prod' && requireApproval) {
    timeout(time: 30, unit: 'MINUTES') { input message: 'Approve fleet platform production rollout?', ok: 'Approve' }
    }
    releaseChecks.verifyRollbackPlan(resourcePrefix)
    releaseRegistry.record('fleet-operations-platform', artifactVersion, environmentName)
}