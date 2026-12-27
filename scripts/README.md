# Performance Testing & 100,000+ Seed Data Scripts

Standalone scripts for generating bulk CSV test files and seeding 100,000+ database records without touching application code, Flyway migrations, or existing tenant data.

## Prerequisites

- Python 3.10+
- `pymysql` (only required for `seed_data.py`):

```powershell
python -m pip install pymysql
```

---

## 1. Generate Bulk CSV Test Files (`generate_test_csvs.py`)

Streams `1,000`, `50,000`, `100,000`, and `200,000`-row UTF-8 CSV files with headers:
`Customer ID,Name,Email,Phone,Country`

```powershell
# Generate default sizes (1k, 50k, 100k, 200k) with 2% invalid rows
python scripts\generate_test_csvs.py --out-dir .\test-csvs

# Custom sizes or invalid row ratio
python scripts\generate_test_csvs.py --out-dir .\test-csvs --sizes 1000 50000 --invalid-rate 0.05
```

> Do not commit generated `test-csvs/` files to Git.

---

## 2. Seed 100,000+ Database Records (`seed_data.py`)

Populates a dedicated `Seed Performance Tenant` with:
- `100,000` `customer` records (`SEED-CUST-000001`..`SEED-CUST-100000`)
- `100,000` `import_job` records (`COMPLETED` and `FAILED` only, `seed/job-000001.csv`..`seed/job-100000.csv`)
- `1,000` sample `import_error` rows (25 errors across 40 failed/partial seed jobs)

### Safety Guarantees
- Uses a dedicated `Seed Performance Tenant` — existing tenants and jobs are untouched.
- Never inserts `QUEUED` / `PROCESSING` jobs or `import_outbox` rows, so async workers/SQS are never triggered.
- Safe to rerun: skips existing `SEED-CUST-*` and `seed/job-*` keys without creating duplicates.
- Never executes `TRUNCATE`, `DROP`, or `DELETE`.

### Windows PowerShell Commands

```powershell
$env:DB_HOST = "localhost"
$env:DB_PORT = "3306"
$env:DB_NAME = "crm_import"
$env:DB_USER = "root"
$env:DB_PASSWORD = "<your-mysql-password>"

# Preview planned inserts without writing to MySQL
python scripts\seed_data.py --dry-run

# Execute repeatable 100k+ seed
python scripts\seed_data.py
```
