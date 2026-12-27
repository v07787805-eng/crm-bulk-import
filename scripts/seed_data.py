#!/usr/bin/env python3
"""
Repeatable, non-destructive seed script for CRM Bulk CSV Import Platform.

Populates a dedicated seed tenant with:
- 100,000 customer records (default)
- 100,000 terminal import_job records (COMPLETED / FAILED) (default)
- Controlled sample import_error rows for testing error drill-down & CSV export

Safety guarantees:
- Uses a dedicated seed tenant ('Seed Performance Tenant'), never touching existing tenants.
- Never inserts QUEUED/PROCESSING jobs or import_outbox rows (does not trigger workers).
- Never runs TRUNCATE, DROP, or DELETE.
- Reads database credentials strictly from environment variables.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timedelta
import json
import os
import sys
import uuid

try:
    import pymysql
except ImportError as exc:  # pragma: no cover
    print(
        "Missing dependency 'pymysql'. Install with: python -m pip install pymysql",
        file=sys.stderr,
    )
    raise SystemExit(1) from exc

try:
    import bcrypt
except ImportError:  # pragma: no cover
    bcrypt = None  # type: ignore[assignment]

SEED_TENANT_NAME = "Seed Performance Tenant"
SEED_USER_EMAIL = "seed-ops@importflow.local"
SEED_USER_NAME = "Seed Operations User"
SEED_MAPPING_NAME = "Seed CRM Customer Mapping"
SEED_MAPPING_RULES = json.dumps(
    {
        "external_ref": "Customer ID",
        "full_name": "Name",
        "email": "Email",
        "phone": "Phone",
        "country_code": "Country",
    }
)
SEED_MAPPING_FAMILY_ID = str(
    uuid.uuid5(uuid.NAMESPACE_DNS, "crm-import-api.seed.mapping")
)

SEED_LOCK_NAME = "crm_import_seed_lock"
SEED_LOCK_TIMEOUT_SECONDS = 10

COUNTRY_CODES = ["US", "IN", "AU", "GB", "CA", "DE", "SG", "JP"]
FAILURE_REASONS = [
    "Missing CSV column: Email",
    "S3 object not found for storage key",
    "CSV file encoding is not valid UTF-8",
    "Worker lease expired after 5 retry attempts",
]


def get_db_config() -> dict[str, object]:
    password = os.environ.get("DB_PASSWORD")
    if password is None:
        raise ValueError("DB_PASSWORD environment variable is required.")

    return {
        "host": os.environ.get("DB_HOST", "localhost"),
        "port": int(os.environ.get("DB_PORT", "3306")),
        "database": os.environ.get("DB_NAME", "crm_import"),
        "user": os.environ.get("DB_USER", "root"),
        "password": password,
        "charset": "utf8mb4",
        "autocommit": False,
    }


def build_seed_password_hash() -> str | None:
    raw_password = os.environ.get("SEED_USER_PASSWORD")
    if raw_password is None or raw_password == "":
        print(
            "[INFO] SEED_USER_PASSWORD is not set; skipping seed user password setup."
        )
        return None

    password_bytes = raw_password.encode("utf-8")
    if len(password_bytes) < 8 or len(password_bytes) > 72:
        raise ValueError(
            "SEED_USER_PASSWORD must be between 8 and 72 UTF-8 bytes."
        )

    if bcrypt is None:
        raise RuntimeError(
            "Missing dependency 'bcrypt' required when SEED_USER_PASSWORD is set. "
            "Install with: python -m pip install bcrypt"
        )

    salt = bcrypt.gensalt(rounds=12, prefix=b"2a")
    return bcrypt.hashpw(password_bytes, salt).decode("utf-8")


def acquire_seed_lock(cursor: pymysql.cursors.Cursor) -> None:
    cursor.execute(
        "SELECT GET_LOCK(%s, %s)",
        (SEED_LOCK_NAME, SEED_LOCK_TIMEOUT_SECONDS),
    )
    row = cursor.fetchone()
    if not row or row[0] != 1:
        raise RuntimeError(
            "Could not acquire MySQL advisory lock 'crm_import_seed_lock'; "
            "another seed process may be running."
        )


def release_seed_lock(cursor: pymysql.cursors.Cursor) -> None:
    cursor.execute("SELECT RELEASE_LOCK(%s)", (SEED_LOCK_NAME,))
    cursor.fetchone()


def execute_batch_with_rollback(
    conn: pymysql.connections.Connection,
    cursor: pymysql.cursors.Cursor,
    sql: str,
    rows: list[tuple[object, ...]],
    label: str,
    batch_number: int,
) -> int:
    try:
        cursor.executemany(sql, rows)
        conn.commit()
        return cursor.rowcount
    except Exception as exc:
        conn.rollback()
        print(
            f"[ERROR] {label} batch #{batch_number} ({len(rows)} rows) failed "
            f"and was rolled back: {exc}",
            file=sys.stderr,
        )
        raise


def fetch_counts(cursor: pymysql.cursors.Cursor) -> dict[str, int]:
    counts: dict[str, int] = {}
    for table in ("tenant", "app_user", "column_mapping", "customer", "import_job", "import_error"):
        cursor.execute(f"SELECT COUNT(*) FROM {table}")
        row = cursor.fetchone()
        counts[table] = int(row[0]) if row else 0
    return counts


def ensure_seed_prerequisites(
    cursor: pymysql.cursors.Cursor,
    dry_run: bool,
    password_hash: str | None,
) -> tuple[int | None, int | None, int | None]:
    cursor.execute(
        "SELECT id FROM tenant WHERE name = %s ORDER BY id ASC LIMIT 1",
        (SEED_TENANT_NAME,),
    )
    row = cursor.fetchone()
    if row:
        tenant_id = int(row[0])
    elif dry_run:
        return None, None, None
    else:
        cursor.execute("INSERT INTO tenant (name) VALUES (%s)", (SEED_TENANT_NAME,))
        tenant_id = int(cursor.lastrowid)

    cursor.execute(
        """
        SELECT id, password_hash FROM app_user
        WHERE tenant_id = %s AND email = %s
        LIMIT 1
        """,
        (tenant_id, SEED_USER_EMAIL),
    )
    row = cursor.fetchone()
    if row:
        user_id = int(row[0])
        existing_hash = row[1]
        if existing_hash is None and password_hash is not None:
            if dry_run:
                print(
                    f"[DRY-RUN] Would set password_hash for seed user "
                    f"(tenant_id={tenant_id}, email={SEED_USER_EMAIL})."
                )
            else:
                cursor.execute(
                    """
                    UPDATE app_user
                    SET password_hash = %s
                    WHERE id = %s AND tenant_id = %s AND email = %s AND password_hash IS NULL
                    """,
                    (password_hash, user_id, tenant_id, SEED_USER_EMAIL),
                )
                print(
                    f"[INFO] Updated NULL password_hash for seed user "
                    f"(tenant_id={tenant_id}, email={SEED_USER_EMAIL})."
                )
    elif dry_run:
        return tenant_id, None, None
    else:
        cursor.execute(
            """
            INSERT INTO app_user (tenant_id, name, email, role, password_hash)
            VALUES (%s, %s, %s, 'USER', %s)
            """,
            (tenant_id, SEED_USER_NAME, SEED_USER_EMAIL, password_hash),
        )
        user_id = int(cursor.lastrowid)

    cursor.execute(
        """
        SELECT id FROM column_mapping
        WHERE tenant_id = %s AND name = %s AND version = 1
        LIMIT 1
        """,
        (tenant_id, SEED_MAPPING_NAME),
    )
    row = cursor.fetchone()
    if row:
        mapping_id = int(row[0])
    elif dry_run:
        return tenant_id, user_id, None
    else:
        cursor.execute(
            """
            INSERT INTO column_mapping (
                tenant_id, created_by, name, version,
                mapping_rules, mapping_family_id, is_deleted
            )
            VALUES (%s, %s, %s, 1, %s, %s, FALSE)
            """,
            (
                tenant_id,
                user_id,
                SEED_MAPPING_NAME,
                SEED_MAPPING_RULES,
                SEED_MAPPING_FAMILY_ID,
            ),
        )
        mapping_id = int(cursor.lastrowid)

    return tenant_id, user_id, mapping_id


def seed_customers(
    conn: pymysql.connections.Connection,
    cursor: pymysql.cursors.Cursor,
    tenant_id: int | None,
    target_count: int,
    batch_size: int,
    dry_run: bool,
) -> int:
    if target_count <= 0:
        return 0

    existing_refs: set[str] = set()
    if tenant_id is not None:
        cursor.execute(
            """
            SELECT external_ref FROM customer
            WHERE tenant_id = %s AND external_ref LIKE 'SEED-CUST-%%'
            """,
            (tenant_id,),
        )
        existing_refs = {str(r[0]) for r in cursor.fetchall()}

    missing_indices = [
        idx
        for idx in range(1, target_count + 1)
        if f"SEED-CUST-{idx:06d}" not in existing_refs
    ]

    if dry_run or tenant_id is None:
        return len(missing_indices)

    sql = """
        INSERT IGNORE INTO customer (
            tenant_id, external_ref, full_name, email, phone, country_code
        )
        VALUES (%s, %s, %s, %s, %s, %s)
    """

    inserted = 0
    for batch_number, start in enumerate(
        range(0, len(missing_indices), batch_size), start=1
    ):
        chunk = missing_indices[start : start + batch_size]
        rows = [
            (
                tenant_id,
                f"SEED-CUST-{idx:06d}",
                f"Seed Customer {idx:06d}",
                f"seed.customer.{idx:06d}@importflow.local",
                f"91{90000000 + (idx % 9999999):08d}",
                COUNTRY_CODES[idx % len(COUNTRY_CODES)],
            )
            for idx in chunk
        ]
        inserted += execute_batch_with_rollback(
            conn, cursor, sql, rows, "customer", batch_number
        )

    return inserted


def seed_import_jobs(
    conn: pymysql.connections.Connection,
    cursor: pymysql.cursors.Cursor,
    tenant_id: int | None,
    user_id: int | None,
    mapping_id: int | None,
    target_count: int,
    batch_size: int,
    dry_run: bool,
) -> int:
    if target_count <= 0:
        return 0

    existing_keys: set[str] = set()
    if tenant_id is not None:
        cursor.execute(
            """
            SELECT storage_key FROM import_job
            WHERE tenant_id = %s AND storage_key LIKE 'seed/job-%%'
            """,
            (tenant_id,),
        )
        existing_keys = {str(r[0]) for r in cursor.fetchall()}

    missing_indices = [
        idx
        for idx in range(1, target_count + 1)
        if f"seed/job-{idx:06d}.csv" not in existing_keys
    ]

    if dry_run or tenant_id is None or user_id is None or mapping_id is None:
        return len(missing_indices)

    sql = """
        INSERT INTO import_job (
            tenant_id, created_by, mapping_id, mapping_snapshot,
            original_file_name, storage_key, file_size_bytes, file_sha256,
            status, dry_run,
            total_records, processed_records, created_records, failed_records,
            worker_id, lease_token, lease_until, attempt_count,
            failure_reason, next_attempt_at,
            created_at, started_at, completed_at
        )
        VALUES (
            %s, %s, %s, %s,
            %s, %s, %s, NULL,
            %s, %s,
            %s, %s, %s, %s,
            NULL, NULL, NULL, %s,
            %s, NULL,
            %s, %s, %s
        )
    """

    base_time = datetime.now().replace(microsecond=0) - timedelta(days=90)
    inserted = 0

    for batch_number, start in enumerate(
        range(0, len(missing_indices), batch_size), start=1
    ):
        chunk = missing_indices[start : start + batch_size]
        rows = []
        for idx in chunk:
            is_failed = idx % 7 == 0  # ~14.3% FAILED, ~85.7% COMPLETED
            is_dry_run = idx % 10 == 0
            total_records = 100 + (idx % 900)
            failed_records = (
                total_records
                if is_failed
                else (idx % 5 if idx % 4 == 0 else 0)
            )
            processed_records = 0 if is_failed else total_records
            created_records = (
                0
                if (is_failed or is_dry_run)
                else max(0, processed_records - failed_records)
            )
            status = "FAILED" if is_failed else "COMPLETED"
            attempt_count = 5 if is_failed else 1
            failure_reason = (
                FAILURE_REASONS[idx % len(FAILURE_REASONS)] if is_failed else None
            )

            created_at = base_time + timedelta(seconds=idx * 75)
            started_at = created_at + timedelta(seconds=3)
            completed_at = started_at + timedelta(seconds=4 + (idx % 20))

            rows.append(
                (
                    tenant_id,
                    user_id,
                    mapping_id,
                    SEED_MAPPING_RULES,
                    f"seed-customers-{idx:06d}.csv",
                    f"seed/job-{idx:06d}.csv",
                    1024 + (idx % 50000),
                    status,
                    is_dry_run,
                    total_records,
                    processed_records,
                    created_records,
                    failed_records,
                    attempt_count,
                    failure_reason,
                    created_at,
                    started_at,
                    completed_at,
                )
            )

        inserted += execute_batch_with_rollback(
            conn, cursor, sql, rows, "import_job", batch_number
        )

    return inserted


def seed_sample_errors(
    conn: pymysql.connections.Connection,
    cursor: pymysql.cursors.Cursor,
    tenant_id: int | None,
    sample_jobs: int,
    errors_per_job: int,
    batch_size: int,
    dry_run: bool,
) -> int:
    if sample_jobs <= 0 or errors_per_job <= 0 or tenant_id is None:
        return sample_jobs * errors_per_job if dry_run else 0

    cursor.execute(
        """
        SELECT j.id FROM import_job j
        WHERE j.tenant_id = %s
          AND j.storage_key LIKE 'seed/job-%%'
          AND (j.status = 'FAILED' OR j.failed_records > 0)
        ORDER BY j.id ASC
        LIMIT %s
        """,
        (tenant_id, sample_jobs),
    )
    job_ids = [int(r[0]) for r in cursor.fetchall()]
    if not job_ids:
        return 0

    placeholders = ", ".join(["%s"] * len(job_ids))
    cursor.execute(
        f"SELECT DISTINCT job_id FROM import_error WHERE job_id IN ({placeholders})",
        job_ids,
    )
    jobs_with_errors = {int(r[0]) for r in cursor.fetchall()}
    target_job_ids = [jid for jid in job_ids if jid not in jobs_with_errors]

    if dry_run:
        return len(target_job_ids) * errors_per_job

    sql = """
        INSERT INTO import_error (
            job_id, record_number, column_name, rejected_value, error_message
        )
        VALUES (%s, %s, %s, %s, %s)
    """

    sample_templates = [
        ("email", "bad-email", "Invalid email address"),
        ("phone", "123", "Phone must contain 7 to 15 digits"),
        ("country_code", "ZZ", "Invalid two-letter ISO country code"),
        ("full_name", "", "full_name is required"),
        ("external_ref", "DUP-001", "Duplicate external reference in CSV"),
    ]

    rows = []
    for jid in target_job_ids:
        for rec in range(1, errors_per_job + 1):
            col, val, msg = sample_templates[rec % len(sample_templates)]
            rows.append((jid, rec * 3, col, val, msg))

    inserted = 0
    for batch_number, start in enumerate(
        range(0, len(rows), batch_size), start=1
    ):
        chunk = rows[start : start + batch_size]
        inserted += execute_batch_with_rollback(
            conn, cursor, sql, chunk, "import_error", batch_number
        )
    return inserted


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Repeatable 100k+ seed script for CRM Bulk CSV Import Platform."
    )
    parser.add_argument(
        "--jobs",
        type=int,
        default=100000,
        help="Target number of seed import_job records (default: 100000)",
    )
    parser.add_argument(
        "--customers",
        type=int,
        default=100000,
        help="Target number of seed customer records (default: 100000)",
    )
    parser.add_argument(
        "--error-jobs",
        type=int,
        default=40,
        help="Number of seed jobs to populate with sample import_error rows (default: 40)",
    )
    parser.add_argument(
        "--errors-per-job",
        type=int,
        default=25,
        help="Number of import_error rows per sampled job (default: 25)",
    )
    parser.add_argument(
        "--batch-size",
        type=int,
        default=5000,
        help="Batch size per SQL executemany transaction (default: 5000)",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Preview planned inserts without modifying the database",
    )
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    config = get_db_config()
    seed_password_hash = build_seed_password_hash()

    conn = pymysql.connect(**config)
    lock_acquired = False
    try:
        with conn.cursor() as cursor:
            if not args.dry_run:
                acquire_seed_lock(cursor)
                lock_acquired = True

            before_counts = fetch_counts(cursor)
            print("Before counts:", before_counts)

            tenant_id, user_id, mapping_id = ensure_seed_prerequisites(
                cursor, dry_run=args.dry_run, password_hash=seed_password_hash
            )
            if not args.dry_run:
                conn.commit()

            planned_or_inserted_customers = seed_customers(
                conn,
                cursor,
                tenant_id,
                args.customers,
                args.batch_size,
                args.dry_run,
            )
            planned_or_inserted_jobs = seed_import_jobs(
                conn,
                cursor,
                tenant_id,
                user_id,
                mapping_id,
                args.jobs,
                args.batch_size,
                args.dry_run,
            )
            planned_or_inserted_errors = seed_sample_errors(
                conn,
                cursor,
                tenant_id,
                args.error_jobs,
                args.errors_per_job,
                args.batch_size,
                args.dry_run,
            )

            after_counts = fetch_counts(cursor)

            if args.dry_run:
                conn.rollback()
                print(
                    f"[DRY-RUN] Planned inserts -> "
                    f"customers: {planned_or_inserted_customers:,}, "
                    f"import_jobs: {planned_or_inserted_jobs:,}, "
                    f"import_errors: {planned_or_inserted_errors:,}"
                )
            else:
                print(
                    f"Inserted -> "
                    f"seed_tenant_id: {tenant_id}, "
                    f"customers: {planned_or_inserted_customers:,}, "
                    f"import_jobs: {planned_or_inserted_jobs:,}, "
                    f"import_errors: {planned_or_inserted_errors:,}"
                )

            print("After counts:", after_counts)
    finally:
        if lock_acquired:
            try:
                with conn.cursor() as lock_cursor:
                    release_seed_lock(lock_cursor)
            except Exception as lock_exc:
                print(
                    f"[WARN] Failed to release MySQL advisory lock: {lock_exc}",
                    file=sys.stderr,
                )
        conn.close()


if __name__ == "__main__":
    main()
