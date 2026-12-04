#!/usr/bin/env python3
"""Validate a Chapter 6 evidence manifest before drafting."""

from __future__ import annotations

import argparse
import json
import sys
from datetime import date
from pathlib import Path


FACT_REQUIRED = (
    "fact_id",
    "section",
    "field",
    "value_raw",
    "value_output",
    "unit_raw",
    "unit_output",
    "period",
    "scope",
    "audit_status",
    "source_file",
    "locator",
    "extraction_method",
    "confidence",
)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    payload = json.loads(args.manifest.read_text(encoding="utf-8"))
    errors: list[str] = []
    warnings: list[str] = []

    for key in ("product_type", "as_of_date", "periods", "facts"):
        if key not in payload:
            errors.append(f"missing top-level field: {key}")
    try:
        date.fromisoformat(payload.get("as_of_date", ""))
    except ValueError:
        errors.append("as_of_date must be ISO YYYY-MM-DD")

    periods = set(payload.get("periods", []))
    seen: set[str] = set()
    for index, fact in enumerate(payload.get("facts", []), start=1):
        label = fact.get("fact_id", f"facts[{index}]")
        for field in FACT_REQUIRED:
            if fact.get(field) in (None, ""):
                errors.append(f"{label}: missing {field}")
        if label in seen:
            errors.append(f"duplicate fact_id: {label}")
        seen.add(label)
        if periods and fact.get("period") not in periods:
            warnings.append(f"{label}: period {fact.get('period')!r} not declared in periods")
        confidence = fact.get("confidence")
        if isinstance(confidence, (int, float)) and confidence < 0.9:
            if fact.get("reviewer_status") != "verified":
                errors.append(f"{label}: confidence below 0.90 without reviewer verification")
        if fact.get("extraction_method") == "ocr" and fact.get("reviewer_status") != "verified":
            warnings.append(f"{label}: OCR fact not marked verified")
        if fact.get("formula") and not fact.get("input_fact_ids"):
            errors.append(f"{label}: derived fact has formula but no input_fact_ids")
        if fact.get("input_fact_ids"):
            missing = [item for item in fact["input_fact_ids"] if item not in seen and item not in {f.get('fact_id') for f in payload.get('facts', [])}]
            if missing:
                errors.append(f"{label}: unknown input_fact_ids {missing}")

    result = {
        "status": "PASS" if not errors else "FAIL",
        "fact_count": len(payload.get("facts", [])),
        "errors": errors,
        "warnings": warnings,
    }
    rendered = json.dumps(result, ensure_ascii=False, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    print(rendered)
    if errors:
        sys.exit(1)


if __name__ == "__main__":
    main()

