#!/usr/bin/env python3
"""OCR selected PDF pages and emit page-delimited UTF-8 text.

Requires PyMuPDF and rapidocr_onnxruntime. Page ranges are 1-based, e.g. 1-5,9,12.
"""

from __future__ import annotations

import argparse
from pathlib import Path

import pymupdf as fitz
import numpy as np
from rapidocr_onnxruntime import RapidOCR


def parse_pages(spec: str, page_count: int) -> list[int]:
    if spec.lower() == "all":
        return list(range(page_count))
    selected: set[int] = set()
    for part in spec.split(","):
        part = part.strip()
        if "-" in part:
            left, right = part.split("-", 1)
            selected.update(range(int(left) - 1, int(right)))
        else:
            selected.add(int(part) - 1)
    invalid = [page + 1 for page in selected if page < 0 or page >= page_count]
    if invalid:
        raise ValueError(f"Page numbers out of range: {invalid}")
    return sorted(selected)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("pdf", type=Path)
    parser.add_argument("--pages", default="all")
    parser.add_argument("--dpi", type=int, default=180)
    parser.add_argument("--clip", type=float, nargs=4, metavar=("LEFT", "TOP", "RIGHT", "BOTTOM"),
                        help="Crop to fractions of the page, measured from the top left.")
    parser.add_argument("--positions", action="store_true", help="Include crop-relative pixel box and confidence.")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if not 72 <= args.dpi <= 400:
        parser.error("--dpi must be between 72 and 400")
    if args.clip:
        left, top, right, bottom = args.clip
        if not (0 <= left < right <= 1 and 0 <= top < bottom <= 1):
            parser.error("--clip must describe a nonempty rectangle inside the page")

    document = fitz.open(args.pdf)
    pages = parse_pages(args.pages, document.page_count)
    engine = RapidOCR()
    blocks: list[str] = []
    scale = args.dpi / 72
    matrix = fitz.Matrix(scale, scale)
    for page_index in pages:
        page = document.load_page(page_index)
        clip = None if not args.clip else fitz.Rect(
            left * page.rect.width, top * page.rect.height,
            right * page.rect.width, bottom * page.rect.height,
        )
        pix = page.get_pixmap(matrix=matrix, clip=clip, alpha=False)
        image = np.frombuffer(pix.samples, dtype=np.uint8).reshape(pix.height, pix.width, pix.n)
        result, _ = engine(image)
        lines = []
        for box, text, confidence in result or []:
            if args.positions:
                xs, ys = zip(*box)
                bounds = (min(xs), min(ys), max(xs), max(ys))
                lines.append(f"{','.join(str(round(value)) for value in bounds)}\t{confidence:.3f}\t{text}")
            else:
                lines.append(text)
        blocks.append(f"===== PAGE {page_index + 1} =====\n" + "\n".join(lines))
    rendered = "\n\n".join(blocks) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered, end="")


if __name__ == "__main__":
    main()
