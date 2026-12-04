"""Extract candidate amounts from the six statements in the fixed local POC sample."""

import csv
import hashlib
import io
import json
import re
import subprocess
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from difflib import SequenceMatcher
from pathlib import Path

from PIL import Image


WORK = Path("/cache")
ISSUER = "宁海县城投集团有限公司"
TEMPLATE = Path("/templates") / f"{ISSUER}2022年度第二期债务融资工具定向募集说明书.docx"
PERIODS = {
    "2023": ("2023 年度", f"{ISSUER}2023年度经审计的合并及母公司财务报告.pdf"),
    "2024": ("2024 年度", f"{ISSUER}2024年度经审计的合并及母公司财务报告.pdf"),
    "2025h1": ("2025 年上半年", f"{ISSUER}2025年半年度合并及母公司财务报表.pdf"),
}

BALANCE = {
    "货币资金": ("货币资金",),
    "应收账款": ("应收账款",),
    "存货": ("存货",),
    "资产总计": ("资产总计", "资产合计"),
    "负债合计": ("负债合计", "负债总计"),
    "所有者权益合计": ("所有者权益合计", "所有者权益或股东权益合计"),
}
INCOME = {
    "营业收入": ("营业收入", "营业总收入"),
    "营业成本": ("营业成本",),
    "营业利润": ("营业利润",),
    "利润总额": ("利润总额",),
    "净利润": ("净利润",),
}
CASH = {
    "经营活动产生的现金流量净额": ("经营活动产生的现金流量净额",),
    "投资活动产生的现金流量净额": ("投资活动产生的现金流量净额",),
    "筹资活动产生的现金流量净额": ("筹资活动产生的现金流量净额",),
    "现金及现金等价物净增加额": ("现金及现金等价物净增加额",),
    "期初现金及现金等价物余额": ("期初现金及现金等价物余额",),
    "期末现金及现金等价物余额": ("期末现金及现金等价物余额",),
}

TABLES = (
    ("6-4", "合并资产负债表", BALANCE, (5, 6), (1, 2)),
    ("6-5", "合并利润表", INCOME, (7,), (3,)),
    ("6-6", "合并现金流量表", CASH, (8,), (4,)),
    ("6-7", "母公司资产负债表", BALANCE, (11, 12), (7, 8)),
    ("6-8", "母公司利润表", INCOME, (13,), (9,)),
    ("6-9", "母公司现金流量表", CASH, (14,), (10,)),
)

AMOUNT = re.compile(r"(?:-?(?:\d{1,3}(?:,\d{3})+|\d+)|\((?:\d{1,3}(?:,\d{3})+|\d+))\.\d{2}\)?\Z")
AMOUNT_CHUNK = re.compile(r"[\d,.()−—-]+[|}\]]?\Z")
HAN = re.compile(r"[\u3400-\u9fff]+")


@dataclass
class Word:
    text: str
    left: int
    top: int
    width: int
    height: int

    @property
    def right(self):
        return self.left + self.width

    @property
    def center(self):
        return self.top + self.height / 2


def source(period):
    return Path("/sources") / PERIODS[period][1]


def pages_for(table, period):
    return table[4] if period == "2025h1" else table[3]


def page_version():
    signature = hashlib.sha256(b"pdftoppm-2600-tesseract-chi_sim+eng-psm11")
    for period in PERIODS:
        stat = source(period).stat()
        signature.update(f"{stat.st_size}:{stat.st_mtime_ns}".encode())
    return signature.hexdigest()[:20]


def version(page_revision):
    return hashlib.sha256(Path(__file__).read_bytes() + page_revision.encode()).hexdigest()[:20]


def read_page(revision, period, page):
    directory = WORK / revision
    directory.mkdir(exist_ok=True)
    image_file = directory / f"{period}-{page}.png"
    text_file = image_file.with_suffix(".tsv")
    if not image_file.exists():
        temp = directory / f"{period}-{page}.render"
        subprocess.run(["pdftoppm", "-f", str(page), "-l", str(page), "-singlefile",
                        "-scale-to", "2600", "-png", str(source(period)), str(temp)],
                       check=True, capture_output=True, timeout=35)
        Path(f"{temp}.png").replace(image_file)
    if not text_file.exists():
        result = subprocess.run(["tesseract", str(image_file), "stdout", "-l", "chi_sim+eng",
                                 "--psm", "11", "tsv"], check=True, capture_output=True,
                                timeout=75)
        temp_text = text_file.with_suffix(".tmp")
        temp_text.write_bytes(result.stdout)
        temp_text.replace(text_file)
    with Image.open(image_file) as raster:
        width, height = raster.size
    return width, height, text_file.read_text(encoding="utf-8")


def money(text):
    token = text.strip(" |]}、;").replace("−", "-").replace("—", "-")
    if not AMOUNT.fullmatch(token) or (token.startswith("(") != token.endswith(")")):
        return None
    if token.startswith("("):
        token = "-" + token[1:-1]
    return token.replace(",", "")


def assemble_amounts(words, width):
    lines = []
    for word in sorted((word for word in words if word.left > width * 0.47
                        and AMOUNT_CHUNK.fullmatch(word.text)), key=lambda item: item.center):
        if not lines or abs(lines[-1][0].center - word.center) > width * 0.009:
            lines.append([word])
        else:
            lines[-1].append(word)
    for line in lines:
        groups = []
        for word in sorted(line, key=lambda item: item.left):
            if not groups or word.left - groups[-1][-1].right > width * 0.016:
                groups.append([word])
            else:
                groups[-1].append(word)
        for group in groups:
            raw = "".join(word.text for word in group)
            value = money(raw)
            if value is None:
                continue
            left, right = group[0].left, group[-1].right
            tallest = max(group, key=lambda item: item.height)
            yield Word(raw, left, tallest.top, right - left, tallest.height), value


def read_words(tsv, dx=0, dy=0):
    return [Word(row["text"], dx + int(row["left"]), dy + int(row["top"]), int(row["width"]),
                 int(row["height"]))
            for row in csv.DictReader(io.StringIO(tsv), delimiter="\t")
            if row["level"] == "5" and row.get("text")]


def label_rows(amounts, label_zone, height):
    rows = []
    for word, value in amounts:
        fragments = sorted((part for part in label_zone
                            if abs(part.center - word.center) < word.height * 0.77
                            and part.height < word.height * 2.6), key=lambda part: part.left)
        label = "".join("".join(HAN.findall(part.text)) for part in fragments)
        if label:
            rows.append((label, value, round(word.center / height, 4)))
    return rows


def crop_words(image_file, name, region, language, extra=()):
    path = image_file.with_suffix(f".{name}.tsv")
    if not path.exists():
        with Image.open(image_file) as image, io.BytesIO() as png:
            image.crop(region).save(png, format="PNG")
            result = subprocess.run(["tesseract", "stdin", "stdout", "-l", language,
                                     "--psm", "6", *extra, "tsv"], input=png.getvalue(),
                                    check=True, capture_output=True, timeout=45)
        temp = path.with_suffix(".tmp")
        temp.write_bytes(result.stdout)
        temp.replace(path)
    return read_words(path.read_text(encoding="utf-8"), region[0], region[1])


def annual_rows(image_file, words, width, height):
    # Annual scans split thousands separators across OCR tokens. Read the current-period
    # amount column again as a narrow numeric region, anchored by its repeated cents endings.
    bucket_width = width * 0.016
    endings = Counter(round(word.right / bucket_width) for word in words
                      if width * 0.64 < word.right < width * 0.80
                      and re.fullmatch(r"\d{2}[)|}]?", word.text))
    if not endings or endings.most_common(1)[0][1] < 4:
        return []
    edge = endings.most_common(1)[0][0] * bucket_width
    y = int(height * 0.16)
    bottom = int(height * 0.88)
    amounts = crop_words(image_file, "annual-values",
                         (int(edge - width * 0.159), y, int(edge + width * 0.025), bottom),
                         "eng", ("-c", "tessedit_char_whitelist=0123456789.,-()"))
    amounts = [(word, value) for word, value in assemble_amounts(amounts, width)
               if abs(word.right - edge) < width * 0.025]
    labels = crop_words(image_file, "annual-labels", (int(width * 0.07), y, int(width * 0.405), bottom),
                        "chi_sim+eng")
    original = [word for word in words if word.left < width * 0.405 and HAN.search(word.text)]
    return label_rows(amounts, labels, height) + label_rows(amounts, original, height)


def find_amounts(width, height, tsv, annual_image=None):
    words = read_words(tsv)
    fallback = annual_rows(annual_image, words, width, height) if annual_image else []
    numbers = list(assemble_amounts(words, width))
    # Statement amounts are right-aligned. Find both value columns before admitting a candidate.
    bins = Counter(round(word.right / (width * 0.025)) for word, _ in numbers)
    columns = []
    for bucket, count in bins.most_common():
        if count >= 3 and all(abs(bucket - selected) >= 4 for selected in columns):
            columns.append(bucket)
        if len(columns) == 2:
            break
    if len(columns) != 2:
        return fallback
    edge = min(columns) * width * 0.025
    label_zone = [word for word in words if word.left < width * 0.45 and HAN.search(word.text)]
    current = [(word, value) for word, value in numbers if abs(word.right - edge) < width * 0.023]
    return label_rows(current, label_zone, height) + fallback


def match(label, alias):
    label = label.lstrip("一二三四五六七八九十")
    if label == alias:
        return 1
    if alias in label and (label.startswith("其中") or label.startswith("减") or label.startswith("加")):
        if label.removeprefix("其中").removeprefix("减").removeprefix("加") == alias:
            return 0.96
    # Long source labels may add a sign convention in parentheses, such as “亏损以…填列”.
    if label.startswith(alias) and label[len(alias):].startswith(("亏损", "净亏损")):
        return 0.95
    if len(alias) <= 5 or not label.startswith(alias[:2]):
        return 0
    return SequenceMatcher(None, label, alias, autojunk=False).ratio()


def extract(revision, page_revision, progress):
    tasks = [(period, page) for period in PERIODS for table in TABLES
             for page in pages_for(table, period)]
    def parse(task):
        period, page = task
        annual_image = WORK / page_revision / f"{period}-{page}.png" if period != "2025h1" else None
        return task, find_amounts(*read_page(page_revision, period, page), annual_image)

    by_page = {}
    with ThreadPoolExecutor(max_workers=2) as executor:
        for task, rows in executor.map(parse, tasks):
            by_page[task] = rows
            progress(len(by_page), len(tasks))

    tables = []
    for table in TABLES:
        number, title, fields, *_ = table
        rows = []
        for index, (field, aliases) in enumerate(fields.items()):
            values = {}
            for period in PERIODS:
                pages = pages_for(table, period)
                candidates = [(max(match(label, alias) for alias in aliases), label, value, y, page)
                              for page in pages for label, value, y in by_page[period, page]]
                acceptable = sorted((item for item in candidates if item[0] >= 0.84), reverse=True)
                best = acceptable[0] if acceptable else None
                if best and any(item[0] == best[0] and item[2] != best[2] for item in acceptable[1:]):
                    best = None
                values[period] = {"value": best[2], "page": best[4], "line": best[1], "y": best[3]} if best else {
                    "value": None, "page": pages[-1] if field in {"负债合计", "所有者权益合计"} else pages[0],
                    "line": None, "y": None
                }
            rows.append({"id": f"{number}:{index}", "label": field, "values": values})
        tables.append({"id": number, "title": title, "rows": rows,
                       "pages": {period: pages_for(table, period) for period in PERIODS}})
    result = {"version": revision, "tables": tables, "periods": [
        {"id": key, "label": label, "file": filename} for key, (label, filename) in PERIODS.items()
    ]}
    path = WORK / revision / "result.json"
    path.parent.mkdir(exist_ok=True)
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(result, ensure_ascii=False), encoding="utf-8")
    temp.replace(path)
    return result
