# CRM Bulk CSV Import Platform

A multi-tenant, production-hardened bulk CSV customer import platform built with **Java 21**, **Spring Boot 4.2.1**, **MySQL 8**, **Flyway**, **AWS S3 / SQS**, and a **React + TypeScript + Vite** frontend.

## Documentation
- [Architecture & Design Document](docs/design.md)
- [AWS Deployment Preparation Guide](docs/aws-deployment.md)
- [Seed Data & CSV Generator Guide](scripts/README.md)
- [Playwright E2E Test Strategy](frontend/e2e/TEST_STRATEGY.md)

---

## Key Features
- **Asynchronous Bulk Imports**: Streams 50K–200K+ row CSVs in 500-row batches within a **512 MB** backend container.
- **Validation & Security**: UTF-8 + BOM validation, duplicate header rejection, field-length checks, CSV formula-injection neutralization on error exports, sanitized failure reasons, and strict JWT tenant isolation.
- **Reliability & Recovery**: Transactional outbox, SQS + DB fallback scheduler, `Idempotency-Key` deduplication with orphan-file cleanup, 2-minute worker leases with checkpoint recovery, MySQL savepoint fallback for concurrent duplicate `external_ref`s, and partial-commit job cancellation.
- **Frontend Dashboard**: Live job polling, multi-step CSV import wizard (dry-run & live), field mapping editor with versioning, paginated import history with status/date filters, row-level errors & CSV export, and local-timezone timestamp formatting.

---

## Local Setup

### Prerequisites
- Java 21, Maven (`./mvnw`)
- Node.js 20+ (`npm`)
- Docker Desktop (for MySQL + Backend Compose)
- Python 3 (optional, for seed data and CSV generation)

### 1. Start Backend & MySQL (Docker Compose)
Frontend is **not** Dockerized; run it manually with `npm run dev`.

```powershell
$env:JWT_SECRET = "local-dev-test-jwt-secret-minimum-32-bytes!"
docker compose up -d --build
```
- **Backend API**: `http://localhost:8081`
- **Health / Probes**: `http://localhost:8081/actuator/health` (`/liveness`, `/readiness`)
- **MySQL**: `localhost:3307` (`crm_import`)

*(Alternatively, run Spring Boot directly against local MySQL on `3306` with `.\mvnw.cmd spring-boot:run`.)*

### 2. Start Frontend (`npm run dev`)
```powershell
cd frontend
npm ci
npm run dev
```
- **Frontend URL**: `http://localhost:5173` (CORS is pre-configured for `http://localhost:5173` and `http://127.0.0.1:5173`).

---

## Environment Variables
| Variable | Purpose | Default (`local`) |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Spring profile (`local` or `aws`) | `local` |
| `JWT_SECRET` | HS256 JWT secret (>= 32 bytes) | *Required* |
| `DB_URL` | MySQL JDBC URL | `jdbc:mysql://localhost:3306/crm_import?rewriteBatchedStatements=true` |
| `DB_USERNAME` | MySQL username | `root` |
| `DB_PASSWORD` | MySQL password | `1234` (in `local` only) |
| `CORS_ALLOWED_ORIGINS` | Comma-separated allowed origins | `http://localhost:5173,http://127.0.0.1:5173` |
| `AWS_REGION` | AWS region (`aws` profile) | `ap-southeast-2` |
| `S3_BUCKET` | S3 bucket (`aws` profile) | *Required in `aws`* |
| `SQS_QUEUE_URL` / `SQS_DLQ_URL` | SQS queue & DLQ URLs (`aws` profile) | *Required in `aws`* |

---

## Testing
### Backend
```powershell
$env:JWT_SECRET = "local-dev-test-jwt-secret-minimum-32-bytes!"
# Non-integration unit & slice tests
.\mvnw.cmd test "-Dtest=!*IntegrationTest"
# MySQL integration tests (requires MySQL crm_import_test)
.\mvnw.cmd test "-Dtest=ImportBatchProcessorIntegrationTest,ImportJobRepositoryIntegrationTest"
# Full verify + JaCoCo report (target/site/jacoco/index.html)
.\mvnw.cmd clean verify
```

### Frontend
```powershell
cd frontend
npm run lint
npm test
npm run build
```

---

## Performance Benchmarks (512 MB Backend Container)
- **50,000 rows**: 50,000 created, 0 failed.
- **200,000 rows**: 200,000 created, 0 failed (peak container memory ~410 MB under `512m` limit).
- **100,000+ seeded history/customer rows**: Server-side paginated history & error drill-down via `scripts/seed_data.py`.
