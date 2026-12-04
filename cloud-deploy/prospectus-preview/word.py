"""Build a review draft using the supplied Word table styles and selected table anchors."""

import copy
import io
import re
import zipfile
from decimal import Decimal
from xml.etree import ElementTree as ET

from extract import TEMPLATE


W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
ET.register_namespace("w", W)
NS = {"w": W}
DOCX_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
DECIMAL = re.compile(r"-?\d{1,15}(?:\.\d{1,2})?\Z")


def element(name, **attrs):
    return ET.Element(f"{{{W}}}{name}", {f"{{{W}}}{key}": str(value) for key, value in attrs.items()})


def text_run(value):
    run = element("r")
    text = element("t")
    text.text = value
    run.append(text)
    return run


def paragraph(value, style=None):
    node = element("p")
    if style:
        props = element("pPr")
        props.append(element("pStyle", val=style))
        props.append(element("keepNext"))
        node.append(props)
    node.append(text_run(value))
    return node


def get_template_tables(document):
    by_number = {}
    anchor = None
    for child in document.find("w:body", NS):
        if child.tag == element("p").tag:
            text = "".join(t.text or "" for t in child.findall(".//w:t", NS))
            match = re.match(r"^表\s*(6-[4-9])\s*[：:]", text)
            if match:
                anchor = match.group(1)
        elif child.tag == element("tbl").tag and anchor:
            by_number[anchor] = child
            anchor = None
    if len(by_number) != 6:
        raise ValueError("输出模板中未找到全部六张主报表。")
    return by_number


def make_table(sample, values):
    node = copy.deepcopy(sample)
    grid = node.find("w:tblGrid", NS)
    widths = (2800, 2160, 2160, 2160)
    grid.clear()
    for size in widths:
        grid.append(element("gridCol", w=size))

    sample_rows = node.findall("w:tr", NS)
    for row in sample_rows:
        node.remove(row)
    for index, values_row in enumerate(values):
        sample_row = sample_rows[0] if index == 0 else sample_rows[min(2, len(sample_rows) - 1)]
        row = element("tr")
        row_props = element("trPr")
        row_props.append(element("cantSplit"))
        if index == 0:
            row_props.append(element("tblHeader"))
        row.append(row_props)
        cells = sample_row.findall("w:tc", NS)
        for column, value in enumerate(values_row):
            source_cell = cells[min(column, len(cells) - 1)]
            cell = element("tc")
            original = source_cell.find("w:tcPr", NS)
            props = copy.deepcopy(original) if original is not None else element("tcPr")
            for name in ("tcW", "gridSpan", "vMerge", "hMerge", "cellIns", "cellDel"):
                old = props.find(f"w:{name}", NS)
                if old is not None:
                    props.remove(old)
            props.insert(0, element("tcW", w=widths[column], type="dxa"))
            cell.append(props)
            p = element("p")
            original_p = source_cell.find("w:p/w:pPr", NS)
            if original_p is not None:
                p.append(copy.deepcopy(original_p))
            run = text_run(value)
            original_r = source_cell.find("w:p/w:r/w:rPr", NS)
            if original_r is not None or (index and column):
                run_props = copy.deepcopy(original_r) if original_r is not None else element("rPr")
                if index and column:
                    for tag in ("sz", "szCs"):
                        inherited = run_props.find(f"w:{tag}", NS)
                        if inherited is not None:
                            run_props.remove(inherited)
                        run_props.append(element(tag, val=20))
                run.insert(0, run_props)
            p.append(run)
            cell.append(p)
            row.append(cell)
        node.append(row)
    return node


def render(result, reviews):
    if not isinstance(reviews, dict):
        raise ValueError("复核数据格式不正确。")
    valid = {f'{row["id"]}|{period["id"]}': table["pages"][period["id"]]
             for table in result["tables"] for row in table["rows"] for period in result["periods"]}
    if not reviews or not reviews.keys() <= valid.keys():
        raise ValueError("至少复核一个金额后再导出，或刷新后重试。")
    for key, entry in reviews.items():
        if not isinstance(entry, dict) or not isinstance(entry.get("value"), str) or not DECIMAL.fullmatch(entry["value"]):
            raise ValueError("复核金额须为最多两位小数的有效数字。")
        if type(entry.get("page")) is not int or entry["page"] not in valid[key]:
            raise ValueError("复核金额缺少有效的原文页码。")

    output = io.BytesIO()
    with TEMPLATE.open("rb") as file, zipfile.ZipFile(file) as original:
        source_doc = ET.fromstring(original.read("word/document.xml"))
        templates = get_template_tables(source_doc)
        document = element("document")
        body = element("body")
        document.append(body)
        body.append(paragraph("第六章 发行人主要财务状况", "Heading1"))
        body.append(paragraph("宁海县城投集团有限公司｜主报表重点科目复核稿"))
        body.append(paragraph(f"已复核金额 {len(reviews)} 项。其余字段显示为待复核。金额单位为人民币元。"))
        for table in result["tables"]:
            table_id = table["id"]
            body.append(paragraph(f"表{table_id}：{table['title']}（重点科目）", "Heading2"))
            header = ["项目"]
            for period in result["periods"]:
                if table_id in {"6-4", "6-7"}:
                    header.append({"2023": "2023年12月31日", "2024": "2024年12月31日",
                                   "2025h1": "2025年6月30日"}[period["id"]])
                else:
                    header.append(period["label"])
            grid = [header]
            confirmed = []
            for row in table["rows"]:
                amounts = [row["label"]]
                for period in result["periods"]:
                    reviewed = reviews.get(f'{row["id"]}|{period["id"]}')
                    amounts.append(f'{Decimal(reviewed["value"]):,.2f}' if reviewed else "待复核")
                    if reviewed:
                        confirmed.append(f'{period["label"]} {row["label"]} 第 {reviewed["page"]} 页')
                grid.append(amounts)
            body.append(make_table(templates[table_id], grid))
            body.append(paragraph("底稿页码　" + "　".join(
                f'{period["label"]} 第 {"/".join(map(str, table["pages"][period["id"]]))} 页'
                for period in result["periods"]
            )))
            if confirmed:
                body.append(paragraph("已复核定位　" + "　".join(confirmed)))
        layout = element("sectPr")
        layout.append(element("pgSz", w=11906, h=16838))
        layout.append(element("pgMar", top=1240, right=1200, bottom=1240, left=1200))
        body.append(layout)
        with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
 <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
 <Default Extension="xml" ContentType="application/xml"/>
 <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
 <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>""")
            archive.writestr("_rels/.rels", """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
 <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>""")
            archive.writestr("word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
 <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""")
            archive.writestr("word/styles.xml", original.read("word/styles.xml"))
            archive.writestr("word/document.xml", ET.tostring(document, encoding="utf-8", xml_declaration=True))
    return output.getvalue()
