#!/usr/bin/env python3
"""Validate a normalized bond evidence manifest before drafting final disclosure."""

from __future__ import annotations

import argparse
import json
from collections import Counter, defaultdict
from pathlib import Path


REQUIRED_TOP_LEVEL = {"as_of_date", "scope_entities", "records", "evidence_confirmations"}
REQUIRED_RECORD_FIELDS = {
    "issuer_name",
    "issuer_relation",
    "security_code",
    "security_short_name",
    "instrument_type",
    "market",
    "currency",
    "issue_size_original",
    "interest_start_date",
    "original_term",
    "balance_as_of",
    "balance_basis",
    "as_of_date",
    "repayment_status",
    "source_file",
    "locator",
    "reviewer_status",
}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    data = json.loads(args.manifest.read_text(encoding="utf-8"))
    issues: list[dict] = []

    for field in sorted(REQUIRED_TOP_LEVEL - set(data)):
        issues.append({"severity": "BLOCKER", "field": field, "issue": "missing_top_level_field"})

    as_of = data.get("as_of_date")
    records = data.get("records") or []
    seen = Counter()
    totals: dict[str, float] = defaultdict(float)
    for index, record in enumerate(records):
        key = record.get("security_code") or f"row-{index + 1}"
        seen[key] += 1
        for field in sorted(REQUIRED_RECORD_FIELDS):
            if record.get(field) in (None, ""):
                issues.append({"severity": "BLOCKER", "record": key, "field": field, "issue": "missing_required_record_field"})
        if as_of and record.get("as_of_date") and record["as_of_date"] != as_of:
            issues.append({"severity": "BLOCKER", "record": key, "field": "as_of_date", "issue": "record_as_of_mismatch"})
        if record.get("balance_basis") not in (None, "FACE_VALUE"):
            issues.append({"severity": "BLOCKER", "record": key, "field": "balance_basis", "issue": "disclosure_balance_not_face_value"})
        balance = record.get("balance_as_of")
        if isinstance(balance, (int, float)) and balance > 0 and record.get("currency"):
            totals[record["currency"]] += float(balance)
        if balance == 0 and record.get("repayment_status") == "REPAID_ON_TIME" and not record.get("actual_repayment_date"):
            issues.append({"severity": "BLOCKER", "record": key, "field": "actual_repayment_date", "issue": "on_time_status_without_actual_date"})

    for key, count in seen.items():
        if count > 1:
            issues.append({"severity": "BLOCKER", "record": key, "issue": "duplicate_record_key", "count": count})

    confirmations = data.get("evidence_confirmations") or {}
    for field in ("scope_complete", "offshore_checked", "repayment_status_checked", "no_delay_or_default_checked", "perpetual_checked"):
        if confirmations.get(field) is not True:
            issues.append({"severity": "BLOCKER", "field": field, "issue": "confirmation_missing_or_false"})

    blockers = sum(1 for issue in issues if issue["severity"] == "BLOCKER")
    result = {
        "status": "PASS" if blockers == 0 else "BLOCKED_MISSING_EVIDENCE",
        "blocker_count": blockers,
        "record_count": len(records),
        "outstanding_totals_by_currency": {key: round(value, 10) for key, value in sorted(totals.items())},
        "issues": issues,
    }
    rendered = json.dumps(result, ensure_ascii=False, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered)
    raise SystemExit(0 if blockers == 0 else 2)


if __name__ == "__main__":
    main()
