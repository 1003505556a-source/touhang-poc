#!/usr/bin/env python3
"""Read a simple bond XLSX export, normalize rows, summarize balances, and flag gaps."""

from __future__ import annotations

import argparse
import json
import re
from collections import Counter, defaultdict
from datetime import date, datetime
from pathlib import Path

import openpyxl


ALIASES = {
    "security_code": ["证券代码", "债券代码", "代码", "ISIN"],
    "security_short_name": ["证券简称", "债券简称", "简称"],
    "instrument_type": ["证券类别", "债券类型", "品种", "工具类型"],
    "balance_as_of": ["当前余额(亿元)", "当前余额（亿元）", "债券余额(亿元)", "债券余额（亿元）", "当前余额"],
    "interest_start_date": ["起息日期", "起息日"],
    "legal_maturity_date": ["到期日期", "到期日"],
    "coupon_at_issue": ["票面利率(发行时)%", "票面利率（发行时）%", "发行时票面利率", "票面利率（%）"],
    "original_term": ["发行期限", "债券期限", "期限"],
    "remaining_term": ["剩余期限"],
}


def normalize_header(value: object) -> str:
    return re.sub(r"\s+", "", str(value or ""))


def parse_date(value: object) -> date | None:
    if value in (None, "", "--", "-"):
        return None
    if isinstance(value, datetime):
        return value.date()
    if isinstance(value, date):
        return value
    text = str(value).strip().replace("/", "-")
    try:
        return datetime.fromisoformat(text).date()
    except ValueError:
        return None


def parse_number(value: object) -> float | None:
    if value in (None, "", "--", "-"):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    try:
        return float(str(value).replace(",", "").strip())
    except ValueError:
        return None


def infer_as_of(path: Path, supplied: str | None) -> date | None:
    if supplied:
        return datetime.strptime(supplied, "%Y-%m-%d").date()
    match = re.search(r"(20\d{2})[-_.](\d{1,2})[-_.](\d{1,2})", path.stem)
    return date(*map(int, match.groups())) if match else None


def find_columns(headers: list[object]) -> dict[str, int]:
    normalized = {normalize_header(value): index for index, value in enumerate(headers)}
    found: dict[str, int] = {}
    for field, aliases in ALIASES.items():
        for alias in aliases:
            if normalize_header(alias) in normalized:
                found[field] = normalized[normalize_header(alias)]
                break
    return found


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("xlsx", type=Path)
    parser.add_argument("--sheet")
    parser.add_argument("--as-of", help="YYYY-MM-DD; otherwise infer from filename")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()

    workbook = openpyxl.load_workbook(args.xlsx, read_only=True, data_only=False)
    sheet = workbook[args.sheet] if args.sheet else workbook.active
    rows = list(sheet.iter_rows(values_only=True))
    if not rows:
        raise ValueError("Workbook sheet is empty")
    columns = find_columns(list(rows[0]))
    required = {"security_code", "security_short_name", "balance_as_of"}
    missing_headers = sorted(required - set(columns))
    if missing_headers:
        raise ValueError(f"Missing required columns: {missing_headers}")

    as_of = infer_as_of(args.xlsx, args.as_of)
    records: list[dict] = []
    source_note = None
    warnings: list[dict] = []

    for row_number, row in enumerate(rows[1:], start=2):
        first = str(row[0] or "").strip()
        if first.startswith("数据来源"):
            source_note = first
            continue
        code = row[columns["security_code"]]
        name = row[columns["security_short_name"]]
        if not code and not name:
            continue
        record = {"row": row_number, "source_file": str(args.xlsx.resolve()), "source_sheet": sheet.title}
        for field, index in columns.items():
            record[field] = row[index] if index < len(row) else None
        record["balance_as_of"] = parse_number(record.get("balance_as_of"))
        for field in ("interest_start_date", "legal_maturity_date"):
            parsed = parse_date(record.get(field))
            record[field] = parsed.isoformat() if parsed else None
        record["as_of_date"] = as_of.isoformat() if as_of else None
        record["is_outstanding_candidate"] = bool(record["balance_as_of"] is not None and record["balance_as_of"] > 0)
        records.append(record)

        if record["is_outstanding_candidate"] and as_of and record.get("legal_maturity_date"):
            if date.fromisoformat(record["legal_maturity_date"]) < as_of:
                warnings.append({"row": row_number, "code": code, "warning": "positive_balance_after_legal_maturity"})
        if as_of and record.get("interest_start_date") and date.fromisoformat(record["interest_start_date"]) > as_of:
            warnings.append({"row": row_number, "code": code, "warning": "issue_after_as_of_date"})
        if record["balance_as_of"] == 0:
            warnings.append({"row": row_number, "code": code, "warning": "zero_balance_does_not_prove_on_time_repayment"})

    code_counts = Counter(str(r.get("security_code") or "") for r in records)
    for code, count in code_counts.items():
        if code and count > 1:
            warnings.append({"code": code, "warning": "duplicate_security_code", "count": count})

    totals: dict[str, float] = defaultdict(float)
    outstanding_count = 0
    for record in records:
        if record["is_outstanding_candidate"]:
            outstanding_count += 1
            totals[str(record.get("instrument_type") or "UNCLASSIFIED")] += record["balance_as_of"] or 0.0

    payload = {
        "source": str(args.xlsx.resolve()),
        "sheet": sheet.title,
        "source_note": source_note,
        "as_of_date": as_of.isoformat() if as_of else None,
        "record_count": len(records),
        "outstanding_candidate_count": outstanding_count,
        "outstanding_candidate_total_source_unit": round(sum(totals.values()), 10),
        "totals_by_instrument_type_source_unit": {key: round(value, 10) for key, value in sorted(totals.items())},
        "coverage_limitations": [
            "Issuer/consolidation-scope coverage is not proven by a single workbook.",
            "Domestic-market exports do not prove absence of offshore bonds.",
            "Zero balance does not prove on-time repayment.",
            "Coupon-at-issue does not prove the current coupon after option exercise or reset.",
        ],
        "warnings": warnings,
        "records": records,
    }
    rendered = json.dumps(payload, ensure_ascii=False, indent=2, default=str)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered)


if __name__ == "__main__":
    main()
