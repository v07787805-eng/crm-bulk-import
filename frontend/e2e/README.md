# Playwright E2E Test Suite

End-to-end, regression, security, and performance tests for the CRM Bulk CSV Import Platform (`frontend/` + `import-api` backend).

## Prerequisites

1. Backend running on `http://localhost:8081` with MySQL 8.
2. Frontend dependencies and Chromium installed:
   ```powershell
   cd frontend
   npm install
   npx playwright install chromium
   ```

## Environment Variables

Copy `.env.e2e.example` if overriding defaults or running 100k+ seeded dataset performance tests:

- `E2E_BASE_URL` (default `http://localhost:5173`)
- `E2E_API_URL` (default `http://localhost:8081`)
- `E2E_SEED_TENANT_ID`, `E2E_SEED_EMAIL`, `E2E_SEED_PASSWORD` (optional, for `P1` 100k+ seeded dataset timing test)

## Commands

```powershell
# Run all E2E suites
npm run test:e2e

# Run individual suites
npm run test:e2e:smoke
npm run test:e2e:regression
npm run test:e2e:security
npm run test:e2e:performance

# Open HTML report
npm run test:e2e:report
```
