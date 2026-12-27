#!/usr/bin/env python3
"""
Generate deterministic bulk CSV test files for CRM import performance testing.

Usage:
    python scripts/generate_test_csvs.py --out-dir ./test-csvs
    python scripts/generate_test_csvs.py --sizes 1000 50000 100000 200000 --invalid-rate 0.02
"""

from __future__ import annotations

import argparse
import csv
from pathlib import Path

CSV_HEADERS = ["Customer ID", "Name", "Email", "Phone", "Country"]
DEFAULT_SIZES = [1000, 50000, 100000, 200000]
COUNTRY_CODES = ["US", "IN", "AU", "GB", "CA", "DE", "SG", "JP"]


def build_row(index: int, prefix: str, invalid_every: int) -> list[str]:
    """Build a single deterministic CSV row, injecting periodic invalid rows."""
    customer_id = f"{prefix}-{index:06d}"
    name = f"Customer {index:06d}"
    email = f"customer.{index:06d}@example.com"
    phone = f"91{90000000 + (index % 9999999):08d}"
    country = COUNTRY_CODES[index % len(COUNTRY_CODES)]

    if invalid_every > 0 and index % invalid_every == 0:
        defect_type = (index // invalid_every) % 5
        if defect_type == 0:
            email = f"invalid-email-{index}"
        elif defect_type == 1:
            phone = "12345"  # Below 7-digit minimum
        elif defect_type == 2:
            country = "ZZ"  # Invalid ISO 3166-1 alpha-2 code
        elif defect_type == 3:
            name = ""  # Missing required full_name
        else:
            # Duplicate previous valid Customer ID
            prev = max(1, index - 1)
            customer_id = f"{prefix}-{prev:06d}"

    return [customer_id, name, email, phone, country]


def generate_csv(
    output_path: Path,
    row_count: int,
    invalid_rate: float,
    prefix: str,
) -> tuple[int, int]:
    """Stream rows directly to disk using constant memory."""
    invalid_every = int(round(1.0 / invalid_rate)) if invalid_rate > 0 else 0
    invalid_count = 0

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow(CSV_HEADERS)

        for idx in range(1, row_count + 1):
            row = build_row(idx, prefix, invalid_every)
            if invalid_every > 0 and idx % invalid_every == 0:
                invalid_count += 1
            writer.writerow(row)

    return row_count, invalid_count


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate deterministic CRM bulk import CSV test files."
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path("test-csvs"),
        help="Directory to write generated CSV files (default: ./test-csvs)",
    )
    parser.add_argument(
        "--sizes",
        type=int,
        nargs="+",
        default=DEFAULT_SIZES,
        help="Row counts to generate (default: 1000 50000 100000 200000)",
    )
    parser.add_argument(
        "--invalid-rate",
        type=float,
        default=0.02,
        help="Fraction of invalid rows between 0.0 and 0.5 (default: 0.02)",
    )
    parser.add_argument(
        "--prefix",
        type=str,
        default="CUST",
        help="Deterministic Customer ID prefix (default: CUST)",
    )
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    if not (0.0 <= args.invalid_rate <= 0.5):
        raise ValueError("--invalid-rate must be between 0.0 and 0.5")

    for size in args.sizes:
        if size <= 0:
            raise ValueError(f"Row size must be positive, got {size}")
        target = args.out_dir / f"customers_{size}.csv"
        total, invalid = generate_csv(
            output_path=target,
            row_count=size,
            invalid_rate=args.invalid_rate,
            prefix=f"{args.prefix}-{size}",
        )
        size_mb = target.stat().st_size / (1024 * 1024)
        print(
            f"Generated {target} | rows={total:,} | invalid={invalid:,} | size={size_mb:.2f} MB"
        )


if __name__ == "__main__":
    main()
