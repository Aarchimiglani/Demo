@Library('EnterpriseDeliveryLib@2.4.0') _

import groovy.json.JsonSlurperClassic
import groovy.json.JsonOutput

// DEMO PIPELINE: Clinical Platform
// Synthetic example for CI/CD analysis and refactoring practice.
// All hosts, job names, credentials IDs and resource names are fictional.

def documentationUrl = "https://docs.example.invalid/clinical-platform"
def description = "This job provisions, deploys, validates and manages the healthcare software platform. " +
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
        choice(name: 'DATA_PROFILE', choices: ['synthetic', 'masked', 'test-fixture'], description: 'Non-production test data profile'),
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
    'clinical-db': deployDatabase,
    'patient-services': deployApplication,
    'clinical-workers': deployWorkers,
    'audit-service': true,
    'document-store': true,
]
def disabledComponents = componentSelection.findAll { key, enabled -> !enabled }.keySet().collect { "component.${it}" }
def componentFilter = disabledComponents ? disabledComponents.join(',') : 'all-components'
def deploymentMetadata = [
    project: 'Clinical Platform',
    domain: 'healthcare software',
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
    PROJECT_NAME: 'Clinical Platform',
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

            stage('Validate Clinical Release') {
                currentStage = env.STAGE_NAME
                validateLifecycle(environmentName, environmentId, action)
                if (!releaseVersion || !sourceBranch) { error('Clinical release inputs are incomplete') }
                log.info("Clinical platform release ${{artifactVersion}} requested")
            }

            stage('Checkout Clinical Platform') {
                checkoutClinicalPlatform()
            }

            stage('Validate Compliance Configuration') {
                currentStage = env.STAGE_NAME
                complianceChecks.validatePolicy('demo-health-data-policy')
                complianceChecks.verifyAuditLogging()
                complianceChecks.verifyEncryptionConfiguration()
            }

            stage('Resolve Clinical Dependencies') {
                resolveClinicalDependencies()
            }

            stage('Compile Patient Registry') {
                compilePatientRegistry()
            }

            stage('Compile Appointment Service') {
                compileAppointmentService()
            }

            stage('Compile Clinical Records Service') {
                compileClinicalRecordsService()
            }

            stage('Patient Registry Unit Tests') {
                patientRegistryUnitTests()
            }

            stage('Appointment and Scheduling Tests') {
                appointmentAndSchedulingTests()
            }

            stage('Clinical Records Tests') {
                clinicalRecordsTests()
            }

            stage('Identity and Access Tests') {
                identityAndAccessTests()
            }

            stage('API Schema Validation') {
                apiSchemaValidation()
            }

            stage('Data Migration Validation') {
                currentStage = env.STAGE_NAME
                databaseTasks.validateMigrations('clinical-schema')
                databaseTasks.verifyRollbackScripts()
                databaseTasks.checkReferenceData()
            }

            stage('Privacy and Audit Scan') {
                privacyAndAuditScan()
            }

            stage('Quality and Coverage Gate') {
                currentStage = env.STAGE_NAME
                qualityScanner.run('clinical-platform')
                qualityScanner.enforceQualityGate()
                qualityScanner.verifyCoverage(85)
            }

            stage('Package Clinical Components') {
                packageClinicalComponents()
            }

            stage('Build Runtime Images') {
                buildRuntimeImages()
            }

            stage('Container and SBOM Scan') {
                containerAndSbomScan()
            }

            stage('Provision Clinical Environment') {
                currentStage = env.STAGE_NAME
                infrastructure.runPlan('clinical-environment', deploymentMetadata)
                infrastructure.applyPlan('clinical-environment', infrastructureAction)
                lifecycleConfigured = true
            }

            stage('Prepare Clinical Database') {
                prepareClinicalDatabase()
            }

            stage('Deploy Patient and Appointment Services') {
                deployPatientAndAppointmentServices()
            }

            stage('Deploy Clinical Records Services') {
                deployClinicalRecordsServices()
            }

            stage('Clinical Workflow Smoke Tests') {
                clinicalWorkflowSmokeTests()
            }

            stage('Clinical Regression Suite') {
                clinicalRegressionSuite()
            }

            stage('Audit and Recovery Validation') {
                currentStage = env.STAGE_NAME
                complianceChecks.verifyAuditTrail('synthetic-patient-001')
                resilienceTests.verifyDatabaseRecovery(databaseCluster)
                releaseChecks.verifyBackupRestoreProcedure(resourcePrefix)
            }

            stage('Clinical Release Approval') {
                clinicalReleaseApproval()
            }


            deploymentSucceeded = true
        } catch (Exception ex) {
            log.error("${currentStage} failed: ${ex.getMessage()}")
            notifications.publish(channel: notificationChannel, status: 'FAILED', message: "Clinical Platform: ${currentStage} failed for ${resourcePrefix}")
            throw ex
        } finally {
            if (lifecycleConfigured) {
                log.info("Applying lifecycle policy ${shutdownPolicy} to ${resourcePrefix}")
                environmentLifecycle.applyPolicy(resourcePrefix, shutdownPolicy)
            }
            if (deploymentSucceeded) {
                notifications.publish(channel: notificationChannel, status: 'SUCCESS', message: "Clinical Platform: ${artifactVersion} completed for ${resourcePrefix}")
            }
            cleanWs()
        }
    }
}

// Helper methods intentionally included to resemble a real shared-library Jenkinsfile.
def validateLifecycle(String envName, String id, String requestedAction) {
    if (!id || !(envName in ['dev', 'test', 'stage', 'prod'])) { throw new IllegalArgumentException('Invalid clinical environment') }
    if (!(requestedAction in ['deploy', 'update', 'destroy', 'rebuild'])) { throw new IllegalArgumentException('Invalid lifecycle action') }
}

def validateClinicalDataProfile(String profile) {
    if (!(profile in ['synthetic', 'masked', 'test-fixture'])) { throw new IllegalArgumentException('Unapproved demo data profile') }
    return true
}

def buildClinicalReleaseMetadata(Map base, String version) {
    def result = new LinkedHashMap(base)
    result.releaseVersion = version
    result.dataClassification = 'synthetic-only'
    result.auditRequired = true
    return result
}

// ------------------------------------------------------------------------------
// STRATEGY 1: EXTRACTED HEAVY HELPER METHODS (Hybrid Safe ~45 KB • Keeps Light Stages Inline)
// ------------------------------------------------------------------------------
void checkoutClinicalPlatform() {
    currentStage = env.STAGE_NAME
    scmCheckout.checkoutRepository('clinical-platform', sourceBranch)
    scmCheckout.verifyRevision()
    scmCheckout.verifySignedCommit()
}

void resolveClinicalDependencies() {
    currentStage = env.STAGE_NAME
    buildTools.resolveDependencies('maven', 'clinical-platform')
    buildTools.verifyDependencyLock()
    buildTools.checkDeprecatedLibraries()
}

void compilePatientRegistry() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('patient-registry')
    buildTools.verifyBuildOutputs()
}

void compileAppointmentService() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('appointment-service')
    buildTools.compileModule('scheduling-engine')
}

void compileClinicalRecordsService() {
    currentStage = env.STAGE_NAME
    buildTools.compileModule('clinical-records')
    buildTools.compileModule('document-service')
}

void patientRegistryUnitTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('patient-registry-unit', testParameters)
    testRunner.publishReports('patient-registry-unit')
}

void appointmentAndSchedulingTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('appointment-unit', testParameters)
    testRunner.runSuite('scheduling-unit', testParameters)
    testRunner.checkThreshold('scheduling-unit', 85)
}

void clinicalRecordsTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSuite('clinical-records-unit', testParameters)
    testRunner.runSuite('document-service-unit', testParameters)
}

void identityAndAccessTests() {
    currentStage = env.STAGE_NAME
    securityTests.verifyRole('clinician', ['read-record', 'update-record'])
    securityTests.verifyRole('scheduler', ['manage-appointment'])
    securityTests.verifyUnauthorizedAccess()
}

void apiSchemaValidation() {
    currentStage = env.STAGE_NAME
    apiValidator.validateOpenApi('contracts/clinical-api.yaml')
    apiValidator.checkBackwardCompatibility('clinical-api')
    apiValidator.validateRequiredFields()
}

void privacyAndAuditScan() {
    currentStage = env.STAGE_NAME
    if (runSecurityScan) {
    securityScanner.scanSource('clinical-platform')
    securityScanner.scanDependencies('clinical-dependencies')
    complianceChecks.scanForSensitiveDataInLogs()
    complianceChecks.verifyAuditEvents()
    }
}

void packageClinicalComponents() {
    currentStage = env.STAGE_NAME
    ['patient-registry', 'appointment-service', 'clinical-records', 'document-service'].each {
    buildTools.packageModule(it, artifactVersion)
    }
    artifactStore.publish('clinical-platform', artifactVersion)
}

void buildRuntimeImages() {
    currentStage = env.STAGE_NAME
    containerTools.buildImage('patient-registry', artifactVersion)
    containerTools.buildImage('clinical-api', artifactVersion)
    containerTools.verifyImageLabels(artifactVersion)
}

void containerAndSbomScan() {
    currentStage = env.STAGE_NAME
    securityScanner.scanImage('clinical-api', artifactVersion)
    securityScanner.generateSbom('clinical-api', artifactVersion)
    securityScanner.enforcePolicy('critical')
}

void prepareClinicalDatabase() {
    currentStage = env.STAGE_NAME
    if (deployDatabase && installApplication) {
    if (backupMode == 'backup') { databaseTasks.createBackup(backupParameters) }
    if (backupMode == 'restore') {
    if (!restoreReference) { error('A restore reference is required') }
    databaseTasks.restoreBackup(backupParameters)
    }
    databaseTasks.applyMigrations('clinical-schema', releaseVersion)
    }
}

void deployPatientAndAppointmentServices() {
    currentStage = env.STAGE_NAME
    if (deployApplication && installApplication) {
    deployment.runService('patient-registry', artifactVersion, selectedConfig)
    deployment.runService('appointment-service', artifactVersion, selectedConfig)
    deployment.waitForHealthy(applicationCluster)
    }
}

void deployClinicalRecordsServices() {
    currentStage = env.STAGE_NAME
    if (deployWorkers && installApplication) {
    deployment.runService('clinical-records', artifactVersion, selectedConfig)
    deployment.runService('document-service', artifactVersion, selectedConfig)
    deployment.verifyPrivateEndpoints()
    }
}

void clinicalWorkflowSmokeTests() {
    currentStage = env.STAGE_NAME
    testRunner.runSmoke('patient-registration', testParameters)
    testRunner.runSmoke('appointment-booking', testParameters)
    testRunner.runSmoke('clinical-record-retrieval', testParameters)
}

void clinicalRegressionSuite() {
    currentStage = env.STAGE_NAME
    if (runRegression) {
    testRunner.runSuite('clinical-regression', testParameters)
    testRunner.runSuite('access-control-regression', testParameters)
    testRunner.publishReports('clinical-regression')
    }
}

void clinicalReleaseApproval() {
    currentStage = env.STAGE_NAME
    if (environmentName == 'prod' && requireApproval) {
    timeout(time: 30, unit: 'MINUTES') { input message: 'Approve clinical platform release?', ok: 'Approve' }
    }
    releaseChecks.verifyArtifact(artifactVersion)
    releaseRegistry.record('clinical-platform', artifactVersion, environmentName)
}