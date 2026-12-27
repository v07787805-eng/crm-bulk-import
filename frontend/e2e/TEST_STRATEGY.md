# E2E Test Strategy — CRM Bulk CSV Import Platform

## 1. Architecture & Test Isolation
- **Real Backend Integration**: All core workflow tests (`@smoke`, `@regression`, `@security`, `@performance`) run against the live Spring Boot API (`http://localhost:8081`) + MySQL 8 + Vite dev server (`http://localhost:5173`).
- **Per-Test Tenant Isolation**: Each test suite/test provisions a fresh tenant + user via `POST /api/auth/register` and `POST /api/auth/login` with unique timestamps/UUIDs so tests are order-independent, deterministic, and never pollute existing data.
- **Controlled Failure Simulation**: Playwright `page.route` interception is used **only** for deterministic negative/fault-injection cases (HTTP `403`, `500`, backend unavailable, slow network, network interruption during upload) that cannot be safely triggered on demand against a healthy local server.
- **No Arbitrary Sleeps**: All synchronization uses Playwright web-first assertions (`toBeVisible`, `toHaveURL`, `toContainText`) and explicit polling-completion waits.

## 2. Suite Breakdown
| Suite | Tag | Scope |
| :--- | :--- | :--- |
| **Smoke** | `@smoke` | Login/Register, Dashboard load, Mapping create, Dry-run & Live CSV import end-to-end, Row errors + CSV download |
| **Regression** | `@regression` | Full Auth matrix, CSV upload edge cases (empty, malformed, missing/duplicate headers, bad email/phone/country, extra cols, unsupported ext, 0-byte), Mapping CRUD + versioning, Import workflow (idempotency, duplicate external_ref, refresh during polling, multi-import isolation), History pagination & filters, Operational-failed vs completed empty states |
| **Security** | `@security` | Protected route guards, expired/invalid JWT handling, cross-tenant isolation (tenant A cannot read/import/download tenant B jobs/mappings/errors), HTTP 400/401/403/404/500/offline handling, no console errors or secret leakage |
| **Performance** | `@performance` | Seeded 100k+ dataset timings (Dashboard, History, Pagination, Status filter, Job details, Error table) + 1k, 50k, 100k, 200k-row dry-run CSV tests |

## 3. Known Backend Constraints Accounted For
- **Retry exhaustion**: Backend `ImportJobFailureService` retries up to 5 times with 30s–900s exponential backoff; operational failure empty-state is verified both via seeded `FAILED` jobs (when `E2E_SEED_*` is configured) and deterministic fault/seeded job checks.
- **No `data-testid` bloat**: Locators use accessible roles, labels, headings, and text; no business logic is altered for tests.
