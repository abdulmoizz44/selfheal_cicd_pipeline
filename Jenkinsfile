pipeline {
    agent any
    
    environment {
        GCP_PROJECT_ID = 'updeed-a20ab'  // Change to your GCP project ID
        GCP_REGION = 'europe-west2'  // Change to your preferred GCP region
        ACR_REGISTRY = 'your-acr-registry.azurecr.io'  // ACR registry URL
        ACR_REPOSITORY = 'cartoon-animation-web'  // ACR repository name
        IMAGE_TAG = "${BUILD_NUMBER}"
        SERVICE_NAME = 'cartoon-animation-web'
        PORT = '3000'
    }
    
    stages {
        stage('Checkout') {
            steps {
                echo 'Checking out code from repository...'
                checkout scm
            }
        }
        
        stage('Build Docker Image') {
            steps {
                echo 'Building Docker image...'
                sh '''
                    docker build -t ${ACR_REPOSITORY}:${IMAGE_TAG} .
                    docker tag ${ACR_REPOSITORY}:${IMAGE_TAG} ${ACR_REPOSITORY}:latest
                '''
            }
        }
        

        
        stage('Login to ACR') {
            steps {
                echo 'Logging in to Azure Container Registry...'
                withCredentials([string(credentialsId: 'ACR_USERNAME', variable: 'ACR_USERNAME'), 
                                string(credentialsId: 'ACR_PASSWORD', variable: 'ACR_PASSWORD')]) {
                    sh '''
                        echo ${ACR_PASSWORD} | docker login ${ACR_REGISTRY} --username ${ACR_USERNAME} --password-stdin
                    '''
                }
            }
        }
        
        stage('Push to ACR') {
            steps {
                echo 'Pushing Docker image to ACR...'
                withCredentials([string(credentialsId: 'ACR_USERNAME', variable: 'ACR_USERNAME'), 
                                string(credentialsId: 'ACR_PASSWORD', variable: 'ACR_PASSWORD')]) {
                    sh '''
                        docker tag ${ACR_REPOSITORY}:${IMAGE_TAG} ${ACR_REGISTRY}/${ACR_REPOSITORY}:${IMAGE_TAG}
                        docker tag ${ACR_REPOSITORY}:latest ${ACR_REGISTRY}/${ACR_REPOSITORY}:latest
                        docker push ${ACR_REGISTRY}/${ACR_REPOSITORY}:${IMAGE_TAG}
                        docker push ${ACR_REGISTRY}/${ACR_REPOSITORY}:latest
                    '''
                }
            }
        }
        

        
        stage('Deploy to Cloud Run') {
            steps {
                echo 'Deploying application to Google Cloud Run...'
                withCredentials([string(credentialsId: 'GCP_SERVICE_ACCOUNT_KEY', variable: 'GCP_SERVICE_ACCOUNT_KEY')]) {
                    sh '''
                        # Authenticate with Google Cloud
                        echo "${GCP_SERVICE_ACCOUNT_KEY}" > /tmp/gcp-key.json
                        gcloud auth activate-service-account --key-file=/tmp/gcp-key.json
                        gcloud config set project ${GCP_PROJECT_ID}
                        
                        # Deploy to Cloud Run
                        gcloud run deploy ${SERVICE_NAME} \
                            --image ${ACR_REGISTRY}/${ACR_REPOSITORY}:${IMAGE_TAG} \
                            --region ${GCP_REGION} \
                            --platform managed \
                            --allow-unauthenticated \
                            --port ${PORT} \
                            --memory 1Gi \
                            --cpu 1 \
                            --max-instances 10 \
                            --min-instances 0
                        
                        # Get the service URL
                        SERVICE_URL=$(gcloud run services describe ${SERVICE_NAME} --region=${GCP_REGION} --format="value(status.url)")
                        echo "Service deployed successfully at: ${SERVICE_URL}"
                        
                        # Clean up the service account key file
                        rm -f /tmp/gcp-key.json
                    '''
                }
            }
        }
    }
    
    post {
        success {
            echo 'Pipeline completed successfully!'
            echo "Application deployed to Cloud Run service: ${SERVICE_NAME}"
            echo "Service region: ${GCP_REGION}"
            echo "Image: ${ACR_REGISTRY}/${ACR_REPOSITORY}:${IMAGE_TAG}"
        }
        failure {
            echo 'Pipeline failed!'
        }
        always {
            echo 'Cleaning up workspace...'
            cleanWs()
        }
    }
}
