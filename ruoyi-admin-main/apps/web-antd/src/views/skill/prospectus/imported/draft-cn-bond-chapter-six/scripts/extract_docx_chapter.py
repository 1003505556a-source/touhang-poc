#!/usr/bin/env python3
"""Extract an ordered DOCX chapter (paragraphs and tables) as UTF-8 JSON."""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

from docx import Document
from docx.table import Table
from docx.text.paragraph import Paragraph


def clean(text: str) -> str:
    return re.sub(r"[\t\u00a0 ]+", " ", text.replace("\r", "")).strip()


def extract(path: Path, start: str, end: str | None) -> dict:
    document = Document(path)
    start_re = re.compile(start)
    end_re = re.compile(end) if end else None
    active = False
    elements: list[dict] = []

    for item in document.iter_inner_content():
        if isinstance(item, Paragraph):
            text = clean(item.text)
            if not active and start_re.search(text):
                active = True
            elif active and end_re and end_re.search(text):
                break
            if active:
                elements.append(
                    {
                        "type": "paragraph",
                        "text": text,
                        "style": item.style.name if item.style else None,
                    }
                )
        elif isinstance(item, Table) and active:
            rows = []
            for row in item.rows:
                rows.append([clean(cell.text).replace("\n", " / ") for cell in row.cells])
            elements.append(
                {
                    "type": "table",
                    "rows": rows,
                    "row_count": len(item.rows),
                    "column_count": len(item.columns),
                }
            )

    if not active:
        raise ValueError(f"Start pattern not found: {start}")
    return {"source": str(path.resolve()), "start": start, "end": end, "elements": elements}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("docx", type=Path)
    parser.add_argument("--start", required=True, help="Regular expression for the first heading")
    parser.add_argument("--end", help="Regular expression for the next chapter heading")
    parser.add_argument("--output", type=Path, help="Write JSON here; print to stdout otherwise")
    args = parser.parse_args()
    payload = extract(args.docx, args.start, args.end)
    rendered = json.dumps(payload, ensure_ascii=False, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered)


if __name__ == "__main__":
    main()
