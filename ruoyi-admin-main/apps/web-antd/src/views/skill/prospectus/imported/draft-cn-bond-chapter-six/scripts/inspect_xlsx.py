#!/usr/bin/env python3
"""Read-only inventory of XLSX structure, formulas, and duplicate row candidates."""

from __future__ import annotations

import argparse
import json
from collections import Counter
from pathlib import Path

import openpyxl


def normalize_row(values: tuple) -> tuple[str, ...]:
    return tuple("" if value is None else str(value).strip() for value in values)


def inspect(path: Path, preview_rows: int) -> dict:
    workbook = openpyxl.load_workbook(path, read_only=True, data_only=False)
    sheets = []
    for worksheet in workbook.worksheets:
        preview = []
        formulas = 0
        broken_formula_cells = []
        signatures: Counter[tuple[str, ...]] = Counter()
        nonempty_rows = 0
        for row_index, row in enumerate(worksheet.iter_rows(), start=1):
            values = tuple(cell.value for cell in row)
            signature = normalize_row(values)
            if any(signature):
                nonempty_rows += 1
                signatures[signature] += 1
                if len(preview) < preview_rows:
                    preview.append({"row": row_index, "values": list(values)})
            for cell in row:
                value = cell.value
                if isinstance(value, str) and value.startswith("="):
                    formulas += 1
                    if "#REF!" in value:
                        broken_formula_cells.append(cell.coordinate)
        duplicate_groups = [
            {"count": count, "values": list(signature)}
            for signature, count in signatures.items()
            if count > 1 and any(signature)
        ]
        sheets.append(
            {
                "name": worksheet.title,
                "max_row": worksheet.max_row,
                "max_column": worksheet.max_column,
                "nonempty_rows": nonempty_rows,
                "formula_count": formulas,
                "broken_formula_cells": broken_formula_cells,
                "duplicate_row_groups": duplicate_groups[:50],
                "preview": preview,
            }
        )
    return {"file": str(path.resolve()), "sheets": sheets}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("xlsx", type=Path, nargs="+")
    parser.add_argument("--preview-rows", type=int, default=8)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    payload = [inspect(path, args.preview_rows) for path in args.xlsx if not path.name.startswith("~$")]
    rendered = json.dumps(payload, ensure_ascii=False, indent=2, default=str)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered)


if __name__ == "__main__":
    main()

