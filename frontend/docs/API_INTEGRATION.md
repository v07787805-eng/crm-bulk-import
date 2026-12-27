# CRM Bulk CSV Import Platform — Backend API Integration Contract

Inspected from `import-api` Spring Boot source code (`http://localhost:8081`).

## 1. Authentication & Security

- **Security Model**: Stateless JWT (`HS256`, `Authorization: Bearer <token>`), configured in `SecurityConfig.java`.
- **Token Lifetime**: `3600000` ms (1 hour). No refresh token endpoint.
- **Public Endpoints**:
  - `GET /actuator/health`
  - `POST /api/auth/register`
  - `POST /api/auth/login`
  - `/swagger-ui/**`, `/swagger-ui.html`, `/v3/api-docs/**`
- **All other `/api/**` endpoints** require a valid JWT with `userId`, `tenantId`, `email`, and `role` claims.
- **CORS Note**: `SecurityConfig.java` does not currently configure CORS (`cors()`). Local development uses Vite's dev proxy (`/api` and `/actuator` -> `http://localhost:8081`); production/Docker uses Nginx same-origin reverse proxy (`/api` -> backend).

### 1.1 Register (`POST /api/auth/register`)
- **Auth**: Public
- **Request Body (`RegisterRequest`)**:
  ```json
  {
    "name": "string (required, max 150)",
    "email": "string (required, valid email, max 255)",
    "password": "string (required, 8-72 chars)",
    "tenantName": "string (required, max 150)"
  }
  ```
- **Response (`201 Created` - `RegisterResponse`)**:
  ```json
  {
    "userId": 1,
    "tenantId": 1,
    "name": "string",
    "email": "string",
    "role": "USER",
    "message": "Registration successful"
  }
  ```
  *Note*: Registration creates a new `Tenant` and the first `AppUser` for that tenant. Note `tenantId` for login.

### 1.2 Login (`POST /api/auth/login`)
- **Auth**: Public
- **Request Body (`LoginRequest`)**:
  ```json
  {
    "email": "string (required, valid email)",
    "password": "string (required, max 72)",
    "tenantId": "string (required, numeric tenant ID)"
  }
  ```
- **Response (`200 OK` - `AuthResponse`)**:
  ```json
  {
    "accessToken": "eyJ...",
    "tokenType": "Bearer",
    "userId": 1,
    "tenantId": 1,
    "name": "string",
    "email": "string",
    "role": "USER"
  }
  ```

---

## 2. Import Jobs (`/api/imports`)

### 2.1 Create Bulk Import (`POST /api/imports`)
- **Auth**: Required
- **Content-Type**: `multipart/form-data` (do not manually set boundary)
- **Headers**:
  - `Authorization: Bearer <token>`
  - `Idempotency-Key` (optional, string, max 150 chars)
- **Multipart Parts**:
  - `file`: `.csv` file (UTF-8, max 50 MB; max total request 51 MB)
  - `request`: JSON string matching `CreateImportRequest`:
    ```json
    {"mappingId": 7, "dryRun": false}
    ```
- **Response (`202 Accepted` - `CreateImportResponse`)**:
  ```json
  {
    "jobId": 1,
    "status": "QUEUED",
    "dryRun": false
  }
  ```
- **Error Responses**: `400` (invalid CSV/UTF-8/JSON/validation), `409` (idempotency key conflict).

### 2.2 Get Import History (`GET /api/imports`)
- **Auth**: Required
- **Query Params**:
  - `status` (optional): `QUEUED | PROCESSING | COMPLETED | FAILED`
  - `fromDate` (optional): ISO DateTime (`YYYY-MM-DDTHH:mm:ss`)
  - `toDate` (optional): ISO DateTime (`YYYY-MM-DDTHH:mm:ss`)
  - `page` (default `0`, `>= 0`)
  - `size` (default `20`, `1..100`)
- **Response (`200 OK` - `Page<ImportHistoryResponse>`)**:
  - Sorted newest first (`createdAt DESC`).
  - Item fields: `jobId`, `originalFileName`, `status`, `dryRun`, `totalRecords`, `processedRecords`, `createdRecords`, `failedRecords`, `createdAt`, `completedAt`.

### 2.3 Get Import Job Details (`GET /api/imports/{id}`)
- **Auth**: Required
- **Response (`200 OK` - `ImportJobDetailsResponse`)**:
  ```json
  {
    "jobId": 8,
    "originalFileName": "customers.csv",
    "status": "PROCESSING",
    "dryRun": false,
    "totalRecords": 1000,
    "processedRecords": 500,
    "createdRecords": 490,
    "failedRecords": 10,
    "failureReason": null,
    "attemptCount": 1,
    "createdAt": "2026-12-27T10:00:00",
    "startedAt": "2026-12-27T10:00:05",
    "completedAt": null
  }
  ```
- **Error Responses**: `404` (`Import job not found`).

### 2.4 Get Row-Level Import Errors (`GET /api/imports/{id}/errors`)
- **Auth**: Required
- **Query Params**: `page` (default `0`), `size` (default `20`, `1..100`)
- **Response (`200 OK` - `Page<ImportErrorResponse>`)**:
  - Item fields: `errorId`, `recordNumber`, `columnName`, `rejectedValue`, `errorMessage`, `createdAt`.

### 2.5 Download Import Errors CSV (`GET /api/imports/{id}/errors.csv`)
- **Auth**: Required
- **Response (`200 OK`)**: `text/csv;charset=UTF-8`, `Content-Disposition: attachment; filename="import-{id}-errors.csv"`.
- **CSV Header**: `record_number,column_name,rejected_value,error_message,created_at`.

---

## 3. Field Mappings (`/api/mappings`)

### 3.1 List Mappings (`GET /api/mappings`)
- **Auth**: Required
- **Response (`200 OK` - `MappingResponse[]`)**:
  ```json
  [
    {
      "id": 7,
      "name": "Default CRM Mapping",
      "version": 1,
      "mappingRules": "{\"external_ref\":\"Customer ID\",\"full_name\":\"Name\",\"email\":\"Email\",\"phone\":\"Phone\",\"country_code\":\"Country\"}",
      "createdAt": "2026-12-27T09:00:00",
      "updatedAt": "2026-12-27T09:00:00"
    }
  ]
  ```

### 3.2 Get Mapping (`GET /api/mappings/{id}`)
- **Auth**: Required
- **Response (`200 OK` - `MappingResponse`)**

### 3.3 Create Mapping (`POST /api/mappings`)
- **Auth**: Required
- **Request Body (`CreateMappingRequest`)**:
  ```json
  {
    "name": "string (required, max 150)",
    "mappingRules": "JSON string mapping CRM fields to CSV headers"
  }
  ```
- **CRM Fields expected by `CsvBatchImportService`**:
  - `external_ref` (required in row & mapping)
  - `full_name` (required in row & mapping)
  - `email` (required in row & mapping)
  - `phone` (optional in row, required in `CsvBatchImportService` header mapping; 7-15 digits)
  - `country_code` (optional in row, required in `CsvBatchImportService` header mapping; 2-letter ISO code)
- **Response (`201 Created` - `MappingResponse`)**

### 3.4 Update Mapping (`PUT /api/mappings/{id}`)
- **Auth**: Required
- **Request Body (`UpdateMappingRequest`)**: `{ "name": "string", "mappingRules": "string" }`
- **Response (`200 OK` - `MappingResponse`)** — creates a new `version` in the same `mappingFamilyId`.

### 3.5 Delete Mapping (`DELETE /api/mappings/{id}`)
- **Auth**: Required
- **Response (`204 No Content`)** — soft deletes the mapping.

---

## 4. Global Error Response (`ApiErrorResponse`)

Returned by `GlobalExceptionHandler` on `400`, `401`, `404`, `409`, `500`:
```json
{
  "timestamp": "2026-12-27T10:00:00",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/mappings",
  "fieldErrors": {
    "name": "Mapping name is required"
  }
}
```

---

## 5. Backend Limitations Identified (Not Fabricated in Frontend)

1. **No CORS configuration** in `SecurityConfig.java` (mitigated via Vite dev proxy and Nginx prod proxy).
2. **No dashboard aggregation/stats endpoint** (e.g., `/api/imports/stats`) — Dashboard computes summary metrics from the paginated `/api/imports` response and clearly labels the scope rather than loading 100k+ records.
3. **No filename/jobId search or custom sort parameters** on `GET /api/imports` (only `status`, `fromDate`, `toDate`, `page`, `size` are supported).
4. **No manual retry or cancel job endpoints** — Retries are automatic on the backend (`MAX_ATTEMPTS = 5`, exponential backoff `30s, 60s, 120s, 240s`, cap `900s`).
5. **No `nextAttemptAt` or checkpoint record number** exposed in `ImportJobDetailsResponse` (even though stored in `import_job.next_attempt_at` and `import_checkpoint`).
6. **No `/actuator/health` or `CustomerService` integration-interface** — `CustomerService` is a concrete class rather than an interface with mock/real implementations.
