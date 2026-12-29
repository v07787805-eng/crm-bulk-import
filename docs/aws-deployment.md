# AWS Deployment Preparation Guide

> **Note:** This document describes how to deploy the hardened `aws` profile to AWS. Live AWS deployment and live AWS resource verification must be executed separately in your target AWS account.

## 1. Target AWS Architecture (`ap-southeast-2`)
- **Frontend**: Static React build (`frontend/dist`) hosted on S3 + CloudFront (or ALB), calling the backend API over HTTPS.
- **Backend**: `Dockerfile` image running on **ECS Fargate** (`512 MiB` task memory, `SPRING_PROFILES_ACTIVE=aws`, port `8081`).
- **Database**: **Amazon RDS for MySQL 8.0** (Flyway runs automatically on startup).
- **Storage**: **Amazon S3** bucket `crm-import-files-akash` (`ap-southeast-2`).
- **Messaging**: **Amazon SQS** standard queue `crm-import-queue` with Dead-Letter Queue (`crm-import-dlq`) redrive policy (`maxReceiveCount` e.g. `5`).
- **Observability**: **Amazon CloudWatch Logs** + ALB target group health checks on `/actuator/health/readiness` and ECS container health checks on `/actuator/health/liveness`.

## 2. IAM Permissions (ECS Task Role)
Use the AWS **DefaultCredentialsProvider** chain via an ECS Task IAM Role (never embed access keys in environment variables or images):
- **S3 (`arn:aws:s3:::crm-import-files-akash/*`)**: `s3:PutObject`, `s3:GetObject`, `s3:DeleteObject`.
- **SQS (`crm-import-queue`)**: `sqs:SendMessage`, `sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:GetQueueAttributes`.
- **S3 Lifecycle Rule (Recommended)**: Expire orphaned objects under the import prefix after e.g. 7–30 days in case an S3 delete fails during a DB rollback.

## 3. Required Environment Variables (`aws` profile)
Set these in ECS Task Definition / AWS Secrets Manager / SSM Parameter Store:

| Variable | Description | Example / Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | `aws` |
| `DB_URL` | RDS MySQL JDBC URL | `jdbc:mysql://<rds-endpoint>:3306/crm_import?rewriteBatchedStatements=true` |
| `DB_USERNAME` | RDS username | From Secrets Manager |
| `DB_PASSWORD` | RDS password | From Secrets Manager |
| `JWT_SECRET` | HS256 signing secret (>= 32 bytes) | From Secrets Manager |
| `AWS_REGION` | AWS region | `ap-southeast-2` |
| `S3_BUCKET` | S3 bucket name | `crm-import-files-akash` |
| `SQS_QUEUE_URL` | Primary SQS queue URL | `https://sqs.ap-southeast-2.amazonaws.com/<account>/crm-import-queue` |
| `SQS_DLQ_URL` | Dead-letter queue URL | `https://sqs.ap-southeast-2.amazonaws.com/<account>/crm-import-dlq` |
| `CORS_ALLOWED_ORIGINS` | Allowed frontend origin(s) | `https://app.example.com` |
| `SPRINGDOC_ENABLED` | Keep Swagger disabled in prod | `false` (default in `aws`) |

## 4. Deployment & Rollback Steps
1. **Build & Push**: Build backend image from `Dockerfile` and push immutable tag to Amazon ECR. Build frontend (`cd frontend && npm ci && npm run build`) with production `VITE_API_BASE_URL`.
2. **Pre-Deploy Check**: Verify Flyway migrations are backward-compatible (`V1`–`V9` are additive) before updating the ECS service.
3. **Rolling Deploy**: Update ECS Fargate task definition to the new ECR image tag. ECS waits for `/actuator/health/readiness` (`200 OK`) before draining old tasks (`server.shutdown=graceful`, `30s` drain).
4. **Rollback**: Update the ECS service back to the previous task definition revision; active workers stop accepting new SQS/scheduler work cleanly and unexpired/recovered jobs resume from `import_checkpoint`.
