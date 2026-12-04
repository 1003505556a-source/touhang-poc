#!/usr/bin/env python3
"""Audit Chapter 6 text/DOCX for structural and stale-template defects."""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

from docx import Document


DEFAULT_HEADINGS = [
    "发行人财务报告及审计意见",
    "发行人历史财务数据",
    "发行人财务情况分析",
    "发行人有息债务情况",
    "关联交易情况",
    "或有事项",
    "资产受限情况",
]


def read_text(path: Path) -> str:
    if path.suffix.lower() != ".docx":
        return path.read_text(encoding="utf-8")
    document = Document(path)
    parts = [paragraph.text for paragraph in document.paragraphs]
    for table in document.tables:
        for row in table.rows:
            parts.append("\t".join(cell.text for cell in row.cells))
    return "\n".join(parts)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("draft", type=Path)
    parser.add_argument("--forbidden-years", default="", help="Comma-separated stale template years")
    parser.add_argument("--required-heading", action="append", default=[])
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    text = read_text(args.draft)
    errors: list[str] = []
    warnings: list[str] = []

    placeholders = re.findall(r"TODO|TBD|20XX|XX年|待补|待确认|\[填写|【填写|<[^>]+>", text, re.I)
    if placeholders:
        errors.append(f"placeholders found: {sorted(set(placeholders))}")

    headings = args.required_heading or DEFAULT_HEADINGS
    for heading in headings:
        if heading not in text:
            errors.append(f"missing required heading: {heading}")

    for year in [item.strip() for item in args.forbidden_years.split(",") if item.strip()]:
        count = len(re.findall(rf"(?<!\d){re.escape(year)}(?!\d)", text))
        if count:
            errors.append(f"forbidden stale year {year} appears {count} times")

    numbers = [int(item) for item in re.findall(r"表\s*6\s*[-－]\s*(\d+)", text)]
    unique = []
    for number in numbers:
        if number not in unique:
            unique.append(number)
    if unique:
        expected = list(range(unique[0], unique[-1] + 1))
        if unique != expected:
            errors.append(f"non-contiguous or out-of-order table numbers: {unique}")
        duplicates = {number for number in numbers if numbers.count(number) > 1}
        if duplicates:
            warnings.append(f"table numbers referenced multiple times (may be valid cross-references): {sorted(duplicates)}")
    else:
        warnings.append("no Table 6-x labels found")

    result = {"status": "PASS" if not errors else "FAIL", "errors": errors, "warnings": warnings}
    rendered = json.dumps(result, ensure_ascii=False, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    print(rendered)
    if errors:
        sys.exit(1)


if __name__ == "__main__":
    main()
