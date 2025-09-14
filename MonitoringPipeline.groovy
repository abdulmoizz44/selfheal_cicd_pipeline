pipeline {
    agent any
    
    environment {
        CONTAINER_NAME = 'cartoon-animation-web'
        PORT = '3000'
        HEALTH_CHECK_URL = "http://localhost:${PORT}"
        LOG_MONITORING_DURATION = '60'  // Monitor for 1 minute (60 seconds)
        ERROR_THRESHOLD = '5'  // Number of errors before triggering recovery
        RECOVERY_ATTEMPTS = '3'  // Maximum recovery attempts
        ECR_REGISTRY = '084828598848.dkr.ecr.us-east-1.amazonaws.com'
        ECR_REPOSITORY = 'self-heal-repo'
        CURRENT_BUILD_NUMBER = "${params.DEPLOYMENT_BUILD_NUMBER ?: '1'}"
    }
    
    stages {
        stage('Wait for Deployment') {
            steps {
                script {
                    def currentBuild = params.DEPLOYMENT_BUILD_NUMBER ?: '1'
                    def rollbackBuild = (currentBuild as Integer) - 1
                    env.ROLLBACK_BUILD_NUMBER = rollbackBuild.toString()
                    
                    echo "Monitoring deployment from build #${currentBuild}"
                    echo "Rollback will use build #${rollbackBuild} if issues detected"
                }
                echo 'Waiting for deployment to stabilize...'
                sleep 30  // Wait 30 seconds for deployment to fully start
            }
        }
        
        stage('Health Check') {
            steps {
                echo 'Performing initial health check...'
                script {
                    def healthCheck = sh(
                        script: "curl -f ${HEALTH_CHECK_URL} || echo 'Health check failed'",
                        returnStatus: true
                    )
                    
                    if (healthCheck != 0) {
                        echo 'Initial health check failed!'
                        currentBuild.result = 'UNSTABLE'
                    } else {
                        echo 'Initial health check passed!'
                    }
                }
            }
        }
        
        stage('Monitor Application Logs') {
            steps {
                echo 'Starting log monitoring for errors...'
                script {
                    def errorCount = 0
                    def monitoringStartTime = System.currentTimeMillis()
                    def monitoringDuration = Integer.parseInt(LOG_MONITORING_DURATION) * 1000
                    
                    while ((System.currentTimeMillis() - monitoringStartTime) < monitoringDuration) {
                        // Check container status
                        def containerStatus = sh(
                            script: "docker ps --filter name=${CONTAINER_NAME} --format '{{.Status}}'",
                            returnStdout: true
                        ).trim()
                        
                        if (!containerStatus.contains('Up')) {
                            echo "Container ${CONTAINER_NAME} is not running!"
                            errorCount++
                            break
                        }
                        
                        // Check for errors in logs
                        def recentLogs = sh(
                            script: "docker logs --since 1m ${CONTAINER_NAME} 2>&1 | grep -i 'error\\|exception\\|failed\\|fatal' | wc -l",
                            returnStdout: true
                        ).trim()
                        
                        def logErrorCount = Integer.parseInt(recentLogs)
                        if (logErrorCount > 0) {
                            echo "Found ${logErrorCount} errors in recent logs"
                            errorCount += logErrorCount
                        }
                        
                        // Check application response
                        def responseCheck = sh(
                            script: "curl -f -s ${HEALTH_CHECK_URL} > /dev/null || echo '1'",
                            returnStdout: true
                        ).trim()
                        
                        if (responseCheck == '1') {
                            echo 'Application is not responding properly'
                            errorCount++
                        }
                        
                        if (errorCount >= Integer.parseInt(ERROR_THRESHOLD)) {
                            echo "Error threshold reached: ${errorCount} errors detected"
                            break
                        }
                        
                        echo "Monitoring... Errors detected so far: ${errorCount}"
                        sleep 30  // Check every 30 seconds
                    }
                    
                    if (errorCount >= Integer.parseInt(ERROR_THRESHOLD)) {
                        echo "Issues detected! Triggering recovery process..."
                        currentBuild.result = 'UNSTABLE'
                        env.RECOVERY_NEEDED = 'true'
                    } else {
                        echo "Monitoring completed successfully. No critical issues detected."
                        env.RECOVERY_NEEDED = 'false'
                    }
                }
            }
        }
        
        stage('Recovery Process') {
            when {
                expression { env.RECOVERY_NEEDED == 'true' }
            }
            steps {
                echo 'Starting rollback recovery process...'
                echo "Rolling back from build #${CURRENT_BUILD_NUMBER} to build #${ROLLBACK_BUILD_NUMBER}"
                script {
                    def recoveryAttempts = 0
                    def maxAttempts = Integer.parseInt(RECOVERY_ATTEMPTS)
                    
                    while (recoveryAttempts < maxAttempts) {
                        recoveryAttempts++
                        echo "Rollback attempt ${recoveryAttempts}/${maxAttempts}"
                        
                        // Stop and remove current container
                        sh "docker stop ${CONTAINER_NAME} || true"
                        sh "docker rm ${CONTAINER_NAME} || true"
                        
                        // Wait a moment
                        sleep 10
                        
                        // Try to pull the rollback image first
                        def rollbackImageExists = sh(
                            script: "docker pull ${ECR_REGISTRY}/${ECR_REPOSITORY}:${ROLLBACK_BUILD_NUMBER} || echo 'Rollback image not found'",
                            returnStatus: true
                        )
                        
                        if (rollbackImageExists == 0) {
                            echo "Using rollback image: ${ECR_REGISTRY}/${ECR_REPOSITORY}:${ROLLBACK_BUILD_NUMBER}"
                            // Restart container with rollback image
                            sh """
                                docker run -d \
                                    --name ${CONTAINER_NAME} \
                                    -p ${PORT}:3000 \
                                    --restart unless-stopped \
                                    ${ECR_REGISTRY}/${ECR_REPOSITORY}:${ROLLBACK_BUILD_NUMBER}
                            """
                        } else {
                            echo "Rollback image not found, using latest stable image"
                            // Fallback to latest if rollback image doesn't exist
                            sh """
                                docker run -d \
                                    --name ${CONTAINER_NAME} \
                                    -p ${PORT}:3000 \
                                    --restart unless-stopped \
                                    ${ECR_REGISTRY}/${ECR_REPOSITORY}:latest
                            """
                        }
                        
                        // Wait for container to start
                        sleep 30
                        
                        // Check if recovery was successful
                        def healthCheck = sh(
                            script: "curl -f ${HEALTH_CHECK_URL} || echo 'Health check failed'",
                            returnStatus: true
                        )
                        
                        if (healthCheck == 0) {
                            echo "Rollback successful on attempt ${recoveryAttempts}!"
                            echo "Application rolled back to build #${ROLLBACK_BUILD_NUMBER}"
                            env.RECOVERY_SUCCESS = 'true'
                            env.ROLLBACK_USED = 'true'
                            break
                        } else {
                            echo "Rollback attempt ${recoveryAttempts} failed"
                        }
                    }
                    
                    if (env.RECOVERY_SUCCESS != 'true') {
                        echo "All rollback attempts failed!"
                        currentBuild.result = 'FAILURE'
                        // You can add notification logic here (email, Slack, etc.)
                    }
                }
            }
        }
        
        stage('Post-Recovery Monitoring') {
            when {
                expression { env.RECOVERY_SUCCESS == 'true' }
            }
            steps {
                echo 'Performing post-recovery monitoring...'
                script {
                    sleep 60  // Wait 1 minute after recovery
                    
                    def finalHealthCheck = sh(
                        script: "curl -f ${HEALTH_CHECK_URL} || echo 'Health check failed'",
                        returnStatus: true
                    )
                    
                    if (finalHealthCheck == 0) {
                        echo 'Application is healthy after recovery!'
                        currentBuild.result = 'SUCCESS'
                    } else {
                        echo 'Application still has issues after recovery'
                        currentBuild.result = 'FAILURE'
                    }
                }
            }
        }
    }
    
    post {
        always {
            echo 'Monitoring pipeline completed'
            script {
                // Generate monitoring report
                sh """
                    echo "=== MONITORING REPORT ===" > monitoring_report.txt
                    echo "Current Build: ${CURRENT_BUILD_NUMBER}" >> monitoring_report.txt
                    echo "Rollback Build: ${ROLLBACK_BUILD_NUMBER}" >> monitoring_report.txt
                    echo "Container: ${CONTAINER_NAME}" >> monitoring_report.txt
                    echo "Port: ${PORT}" >> monitoring_report.txt
                    echo "Recovery Needed: ${env.RECOVERY_NEEDED ?: 'false'}" >> monitoring_report.txt
                    echo "Recovery Success: ${env.RECOVERY_SUCCESS ?: 'false'}" >> monitoring_report.txt
                    echo "Rollback Used: ${env.ROLLBACK_USED ?: 'false'}" >> monitoring_report.txt
                    echo "Build Result: ${currentBuild.result}" >> monitoring_report.txt
                    echo "=========================" >> monitoring_report.txt
                """
                archiveArtifacts artifacts: 'monitoring_report.txt'
            }
        }
        success {
            echo 'Monitoring completed successfully!'
        }
        failure {
            echo 'Monitoring detected critical issues!'
        }
        unstable {
            echo 'Monitoring detected issues that required recovery!'
        }
    }
}
