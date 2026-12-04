from __future__ import annotations

import json
from pathlib import Path

from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_CELL_VERTICAL_ALIGNMENT, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor
from PIL import Image, ImageDraw, ImageFont
from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_LEFT
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import PageBreak, Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle


ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "test-data" / "industry-fund-smart-form"
OUT.mkdir(parents=True, exist_ok=True)

BLUE = "2E74B5"
INK = "243447"
MUTED = "667085"
LIGHT = "F2F4F7"


def set_cell_shading(cell, fill: str):
    tc_pr = cell._tc.get_or_add_tcPr()
    shd = tc_pr.find(qn("w:shd"))
    if shd is None:
        shd = OxmlElement("w:shd")
        tc_pr.append(shd)
    shd.set(qn("w:fill"), fill)


def set_cell_width(cell, dxa: int):
    tc_pr = cell._tc.get_or_add_tcPr()
    tc_w = tc_pr.find(qn("w:tcW"))
    if tc_w is None:
        tc_w = OxmlElement("w:tcW")
        tc_pr.append(tc_w)
    tc_w.set(qn("w:w"), str(dxa))
    tc_w.set(qn("w:type"), "dxa")


def set_font(run, size=11, bold=False, color=INK, name="Songti SC"):
    run.font.name = name
    run._element.get_or_add_rPr().rFonts.set(qn("w:eastAsia"), name)
    run._element.rPr.rFonts.set(qn("w:ascii"), "Calibri")
    run._element.rPr.rFonts.set(qn("w:hAnsi"), "Calibri")
    run.font.size = Pt(size)
    run.font.bold = bold
    run.font.color.rgb = RGBColor.from_string(color)


def setup_doc(doc: Document, running_label: str):
    section = doc.sections[0]
    section.page_width = Inches(8.5)
    section.page_height = Inches(11)
    section.top_margin = section.bottom_margin = Inches(1)
    section.left_margin = section.right_margin = Inches(1)
    section.header_distance = section.footer_distance = Inches(0.492)

    normal = doc.styles["Normal"]
    normal.font.name = "Songti SC"
    normal._element.rPr.rFonts.set(qn("w:eastAsia"), "Songti SC")
    normal.font.size = Pt(11)
    normal.paragraph_format.space_after = Pt(6)
    normal.paragraph_format.line_spacing = 1.10
    for style_name, size, before, after, color in [
        ("Heading 1", 16, 16, 8, BLUE),
        ("Heading 2", 13, 12, 6, BLUE),
        ("Heading 3", 12, 8, 4, "1F4D78"),
    ]:
        s = doc.styles[style_name]
        s.font.name = "Songti SC"
        s._element.rPr.rFonts.set(qn("w:eastAsia"), "Songti SC")
        s.font.size = Pt(size)
        s.font.bold = True
        s.font.color.rgb = RGBColor.from_string(color)
        s.paragraph_format.space_before = Pt(before)
        s.paragraph_format.space_after = Pt(after)

    hp = section.header.paragraphs[0]
    hp.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    set_font(hp.add_run(running_label), size=9, color=MUTED)
    fp = section.footer.paragraphs[0]
    fp.alignment = WD_ALIGN_PARAGRAPH.CENTER
    set_font(fp.add_run("智能填单测试材料｜仅用于系统自测"), size=9, color=MUTED)


def add_masthead(doc: Document, kicker: str, title: str, subtitle: str, meta: list[tuple[str, str]]):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(4)
    set_font(p.add_run(kicker), size=10, bold=True, color=BLUE)
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(4)
    set_font(p.add_run(title), size=23, bold=True, color="000000")
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(14)
    set_font(p.add_run(subtitle), size=13, color=MUTED)
    for label, value in meta:
        p = doc.add_paragraph()
        p.paragraph_format.space_after = Pt(2)
        set_font(p.add_run(f"{label}："), bold=True, color="000000")
        set_font(p.add_run(value), color="000000")
    rule = doc.add_paragraph()
    rule.paragraph_format.space_after = Pt(10)
    p_pr = rule._p.get_or_add_pPr()
    pbdr = OxmlElement("w:pBdr")
    bottom = OxmlElement("w:bottom")
    bottom.set(qn("w:val"), "single")
    bottom.set(qn("w:sz"), "12")
    bottom.set(qn("w:color"), BLUE)
    pbdr.append(bottom)
    p_pr.append(pbdr)


def add_kv_table(doc: Document, rows: list[tuple[str, str]], widths=(2700, 6660)):
    table = doc.add_table(rows=0, cols=2)
    table.alignment = WD_TABLE_ALIGNMENT.LEFT
    table.autofit = False
    table.style = "Table Grid"
    tbl_pr = table._tbl.tblPr
    tbl_w = tbl_pr.find(qn("w:tblW"))
    tbl_w.set(qn("w:w"), "9360")
    tbl_w.set(qn("w:type"), "dxa")
    for label, value in rows:
        cells = table.add_row().cells
        for idx, width in enumerate(widths):
            set_cell_width(cells[idx], width)
            cells[idx].vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
        set_cell_shading(cells[0], LIGHT)
        p = cells[0].paragraphs[0]
        p.paragraph_format.space_after = Pt(0)
        set_font(p.add_run(label), bold=True, color="1F3A5F")
        p = cells[1].paragraphs[0]
        p.paragraph_format.space_after = Pt(0)
        set_font(p.add_run(value), color="000000")
    doc.add_paragraph()


def add_bullets(doc: Document, items: list[str]):
    for item in items:
        p = doc.add_paragraph(style="List Bullet")
        p.paragraph_format.left_indent = Inches(0.5)
        p.paragraph_format.first_line_indent = Inches(-0.25)
        p.paragraph_format.space_after = Pt(8)
        p.paragraph_format.line_spacing = 1.167
        set_font(p.add_run(item), color="000000")


def build_company_docx():
    doc = Document()
    setup_doc(doc, "企业基础资料")
    add_masthead(
        doc,
        "项目材料 · 基础信息",
        "二道新能源科技股份有限公司",
        "企业基本情况及 C 轮融资项目说明",
        [("材料日期", "2026年6月10日"), ("项目名称", "二道新能源C轮产业化投资项目"), ("资料提供方", "企业融资部")],
    )
    doc.add_heading("一、企业基本信息", level=1)
    add_kv_table(doc, [
        ("被投企业", "二道新能源科技股份有限公司"),
        ("统一社会信用代码", "91330212MA2J7N8X5Q（测试数据）"),
        ("注册地址", "浙江省宁波市鄞州区启明路88号"),
        ("成立时间", "2018年5月18日"),
        ("法定代表人", "陈启明"),
        ("注册资本", "30,000万元人民币"),
        ("企业所属阶段", "成长期"),
        ("内部行业分类", "新能源与节能环保—动力电池系统"),
    ])
    doc.add_heading("二、业务与项目情况", level=1)
    add_kv_table(doc, [
        ("项目名称", "二道新能源C轮产业化投资项目"),
        ("投资轮次", "C轮"),
        ("项目状态", "已签署"),
        ("项目来源", "产业链合作伙伴推荐"),
        ("标的来源", "企业直接融资"),
        ("是否境外投资", "否"),
        ("是否招商项目", "是"),
        ("项目组长", "蔡景璋"),
        ("项目成员", "金旭东、李一一"),
        ("所属部门", "投资管理部"),
        ("风控经办人", "1111"),
    ])
    doc.add_heading("三、业务简述与投资亮点", level=1)
    add_bullets(doc, [
        "公司从事新能源汽车动力电池系统、储能电池管理系统及智能制造装备研发，2025年度实现营业收入12.6亿元。",
        "核心产品已进入三家整车厂量产供应体系，2026年在手订单金额约18亿元。",
        "企业拥有自主BMS算法和热管理专利组合，单位能耗较上一代产线下降17%。",
        "本轮资金主要用于宁波智能制造基地二期建设、研发投入及流动资金补充。",
    ])
    doc.add_heading("四、企业自报估值", level=1)
    p = doc.add_paragraph()
    set_font(p.add_run("企业融资材料口径："), bold=True)
    set_font(p.add_run("截至2026年5月31日，本轮投前估值为180,000万元人民币。该数据为企业初始报价，最终以正式投资协议为准。"))
    doc.add_heading("五、备注", level=1)
    p = doc.add_paragraph()
    set_font(p.add_run("本材料为智能填单测试样本，所有证照号码、联系人及财务数据均为虚构，不构成真实投资依据。"), color="9B1C1C")
    path = OUT / "01_企业基本情况及融资说明.docx"
    doc.save(path)
    return path


def build_valuation_docx():
    doc = Document()
    setup_doc(doc, "投后估值与持股说明")
    add_masthead(
        doc,
        "投后管理 · 估值更新",
        "投后估值与持股情况说明",
        "二道新能源C轮产业化投资项目",
        [("估值基准日", "2026年7月31日"), ("编制部门", "投资管理部"), ("币种", "人民币")],
    )
    doc.add_heading("一、投资及持股数据", level=1)
    add_kv_table(doc, [
        ("出资主体", "郑林卫全球投资母基金"),
        ("首次投资日期", "2026年6月30日"),
        ("协议认缴投资金额", "50,000万元"),
        ("累计投资款", "50,000万元"),
        ("累计回收金额", "0万元"),
        ("退出本金", "0万元"),
        ("剩余本金", "50,000万元"),
        ("最新估值", "280,000万元"),
        ("未实现公允价值", "51,800万元"),
        ("最新持股比例", "18.50%"),
    ])
    doc.add_heading("二、估值变动说明", level=1)
    add_bullets(doc, [
        "正式投资协议确定投前估值200,000万元、投后估值250,000万元，基金交割时持股20.00%。",
        "2026年7月，公司完成员工持股平台增资，基金持股比例被动稀释至18.50%。",
        "根据最近一轮董事会批准的估值测算，2026年7月31日最新估值为280,000万元。",
        "公司基础材料中的180,000万元为谈判初期报价，不作为最终协议估值依据。",
    ])
    doc.add_heading("三、出资情况备注", level=1)
    p = doc.add_paragraph()
    set_font(p.add_run("基金已于2026年6月30日一次性支付全部投资款。暂未发生分红、回购或退出。"))
    doc.add_heading("四、需人工复核事项", level=1)
    p = doc.add_paragraph()
    set_font(p.add_run("注册资本口径存在差异：企业基础材料记载30,000万元，投后财务台账暂记28,000万元。建议以工商登记或最新验资报告复核；该差异不影响本表投资金额与估值字段。"), color="9B1C1C")
    path = OUT / "03_投后估值与持股情况说明.docx"
    doc.save(path)
    return path


PDF_FONT = "ArialUnicode"
pdfmetrics.registerFont(TTFont(PDF_FONT, "/System/Library/Fonts/Supplemental/Arial Unicode.ttf"))
styles = getSampleStyleSheet()
PDF_TITLE = ParagraphStyle("CnTitle", parent=styles["Title"], fontName=PDF_FONT, fontSize=22, leading=30, alignment=TA_CENTER, textColor=colors.HexColor("#243447"), spaceAfter=14)
PDF_H1 = ParagraphStyle("CnH1", parent=styles["Heading1"], fontName=PDF_FONT, fontSize=15, leading=22, textColor=colors.HexColor("#2E74B5"), spaceBefore=10, spaceAfter=7)
PDF_BODY = ParagraphStyle("CnBody", parent=styles["BodyText"], fontName=PDF_FONT, fontSize=10.5, leading=17, alignment=TA_LEFT, spaceAfter=6)
PDF_SMALL = ParagraphStyle("CnSmall", parent=PDF_BODY, fontSize=9, leading=14, textColor=colors.HexColor("#667085"))


def pdf_header_footer(canvas, doc):
    canvas.saveState()
    canvas.setFont(PDF_FONT, 8.5)
    canvas.setFillColor(colors.HexColor("#667085"))
    canvas.drawString(22 * mm, A4[1] - 14 * mm, "产业基金智能填单测试材料")
    canvas.drawRightString(A4[0] - 22 * mm, 12 * mm, f"第 {doc.page} 页")
    canvas.restoreState()


def p(text, style=PDF_BODY):
    return Paragraph(text, style)


def build_agreement_pdf():
    path = OUT / "02_增资协议核心条款.pdf"
    doc = SimpleDocTemplate(str(path), pagesize=A4, rightMargin=22*mm, leftMargin=22*mm, topMargin=23*mm, bottomMargin=20*mm, title="增资协议核心条款")
    story = [p("增资协议核心条款摘录", PDF_TITLE), p("二道新能源科技股份有限公司 C 轮增资项目（测试样本）", PDF_SMALL), Spacer(1, 6*mm)]
    story += [p("一、协议主体", PDF_H1)]
    rows = [
        ["标的公司", "二道新能源科技股份有限公司"],
        ["投资方/出资主体", "郑林卫全球投资母基金"],
        ["协议签署日期", "2026年6月18日"],
        ["投资轮次", "C轮"],
        ["币种", "人民币（CNY）"],
    ]
    table = Table([[p(a), p(b)] for a,b in rows], colWidths=[45*mm, 105*mm], repeatRows=0)
    table.setStyle(TableStyle([("GRID",(0,0),(-1,-1),0.5,colors.HexColor("#C8D2DC")),("BACKGROUND",(0,0),(0,-1),colors.HexColor("#F2F4F7")),("VALIGN",(0,0),(-1,-1),"MIDDLE"),("LEFTPADDING",(0,0),(-1,-1),7),("RIGHTPADDING",(0,0),(-1,-1),7),("TOPPADDING",(0,0),(-1,-1),6),("BOTTOMPADDING",(0,0),(-1,-1),6)]))
    story += [table, p("二、交易条款", PDF_H1)]
    story += [p("1. 投资方以现金方式认缴新增注册资本及资本公积，协议认缴投资金额为人民币50,000万元。"), p("2. 各方确认，本轮投前估值为人民币200,000万元，投后估值为人民币250,000万元。"), p("3. 本次交割完成后，投资方持有标的公司20.00%的股权。"), p("4. 投资款应于全部交割先决条件满足后十个工作日内一次性支付。首次投资日以投资款实际到账日为准。")]
    story += [p("三、资金用途", PDF_H1), p("投资款的60%用于宁波智能制造基地二期建设，25%用于动力电池管理系统研发，15%用于补充流动资金。未经投资方书面同意，不得用于关联方借款或非主营业务投资。")]
    story += [p("四、特别约定", PDF_H1), p("公司应按季度向投资方提供经营数据及重大事项报告。若后续发生员工持股平台增资，各股东持股比例可按约定同比稀释。")]
    story += [Spacer(1, 8*mm), p("提示：本文件为系统测试材料，主体及金额仅用于智能填单验证。", PDF_SMALL)]
    doc.build(story, onFirstPage=pdf_header_footer, onLaterPages=pdf_header_footer)
    return path


def build_qualifications_pdf():
    path = OUT / "04_企业资质证明汇总.pdf"
    doc = SimpleDocTemplate(str(path), pagesize=A4, rightMargin=22*mm, leftMargin=22*mm, topMargin=23*mm, bottomMargin=20*mm, title="企业资质证明汇总")
    story = [p("企业资质证明汇总", PDF_TITLE), p("二道新能源科技股份有限公司｜核验基准日：2026年7月31日", PDF_SMALL), Spacer(1, 5*mm)]
    data = [[p("评选/资质"), p("结论"), p("证据摘要")],
        [p("初创科技型企业"), p("否"), p("企业已进入成长期，不符合本项目“初创期”口径。")],
        [p("专精特新企业"), p("是"), p("浙江省2026年度专精特新中小企业，编号ZJ-SRDI-2026-0188。")],
        [p("独角兽企业"), p("否"), p("未列入省级独角兽企业名单。")],
        [p("潜在独角兽企业"), p("是"), p("入选宁波市2026年度潜在独角兽培育库，编号NB-QUN-2026-036。")],
        [p("人才计划项目"), p("是"), p("核心团队入选宁波市甬江人才工程创新团队。")],
        [p("高新技术企业"), p("是"), p("证书编号GR202533000123，有效期2025-12-10至2028-12-09。")],
        [p("科技型中小企业"), p("是"), p("2026年度入库登记编号2026330212A001288。")],
        [p("瞪羚企业"), p("否"), p("未提供有效期内瞪羚企业认定材料。")],
        [p("A级纳税人"), p("是"), p("2025年度纳税信用等级为A级。")],
        [p("享受国家财税政策"), p("是"), p("高新技术企业所得税优惠税率15%，研发费用按政策加计扣除。")],
    ]
    table = Table(data, colWidths=[39*mm, 20*mm, 91*mm], repeatRows=1)
    table.setStyle(TableStyle([("GRID",(0,0),(-1,-1),0.45,colors.HexColor("#C8D2DC")),("BACKGROUND",(0,0),(-1,0),colors.HexColor("#E8EEF5")),("VALIGN",(0,0),(-1,-1),"TOP"),("LEFTPADDING",(0,0),(-1,-1),5),("RIGHTPADDING",(0,0),(-1,-1),5),("TOPPADDING",(0,0),(-1,-1),5),("BOTTOMPADDING",(0,0),(-1,-1),5)]))
    story += [table, Spacer(1,5*mm), p("核验说明：没有有效证明材料的资质按“否”处理；正式业务中建议由经办人复核证书原件及政府公示信息。", PDF_SMALL)]
    doc.build(story, onFirstPage=pdf_header_footer, onLaterPages=pdf_header_footer)
    return path


def font_for_scan(size: int):
    candidates = ["/System/Library/Fonts/PingFang.ttc", "/System/Library/Fonts/STHeiti Light.ttc", "/Library/Fonts/Arial Unicode.ttf"]
    for f in candidates:
        if Path(f).exists():
            return ImageFont.truetype(f, size=size)
    return ImageFont.load_default()


def build_scanned_pdf():
    img = Image.new("RGB", (1654, 2339), "#f7f4eb")
    d = ImageDraw.Draw(img)
    title = font_for_scan(58)
    h = font_for_scan(35)
    body = font_for_scan(30)
    small = font_for_scan(24)
    d.rectangle((100, 90, 1554, 2249), outline="#b7aa8d", width=4)
    d.text((827, 190), "高新技术企业证书（扫描件）", font=title, fill="#1e3150", anchor="mm")
    d.line((250, 285, 1404, 285), fill="#9a2f2f", width=4)
    items = [
        ("企业名称", "二道新能源科技股份有限公司"),
        ("证书编号", "GR202533000123"),
        ("发证日期", "2025年12月10日"),
        ("有效期", "三年（至2028年12月9日）"),
        ("认定类型", "高新技术企业"),
    ]
    y = 470
    for label, value in items:
        d.text((280, y), f"{label}：", font=h, fill="#333333")
        d.text((570, y), value, font=h, fill="#111111")
        y += 145
    d.text((827, 1390), "浙江省科学技术主管部门（测试章）", font=body, fill="#7d1b1b", anchor="mm")
    d.ellipse((610, 1460, 1044, 1894), outline="#b73131", width=10)
    d.ellipse((660, 1510, 994, 1844), outline="#b73131", width=5)
    d.text((827, 1677), "测试专用\n非真实证照", font=title, fill="#b73131", anchor="mm", align="center", spacing=14)
    d.text((827, 2110), "本页为栅格扫描样本，用于验证 PDF OCR / 多模态识别分支。", font=small, fill="#5e5e5e", anchor="mm")
    jpg = OUT / ".scan_page.jpg"
    img.save(jpg, quality=88, dpi=(150,150))
    pdf = OUT / "05_扫描件_高新技术企业证书.pdf"
    img.save(pdf, "PDF", resolution=150.0)
    jpg.unlink()
    return pdf


def build_expected_json():
    expected = {
        "说明": "核心业务字段期望值；只读审计字段不在测试范围。下拉字段同时给出展示值与已知码值。",
        "项目": "二道新能源C轮产业化投资项目",
        "expected": {
            "companyId": {"label": "二道新能源科技股份有限公司", "value": "1772977883998330882"},
            "fundId": {"label": "郑林卫全球投资母基金", "value": "2081994344650764289"},
            "investmentRound": {"label": "C", "value": "4"},
            "projectName": "二道新能源C轮产业化投资项目",
            "projectState": {"label": "已签署", "value": "5"},
            "creditCode": "91330212MA2J7N8X5Q",
            "isOverseaInvest": False,
            "isInvestProject": True,
            "projectLeader": {"label": "蔡景璋", "value": "1901542234471907329"},
            "memberList": ["金旭东", "李一一"],
            "departmentId": {"label": "投资管理部", "value": "1772958280685047811"},
            "riskControlId": {"label": "1111", "value": "2055171848514588673"},
            "regionCode": {"label": "浙江省 / 宁波市 / 鄞州区", "value": "330212"},
            "agreementDate": "2026-06-18",
            "agreementAmount": 50000,
            "preInvestmentValuation": 200000,
            "postInvestmentValuation": 250000,
            "latestInvestmentValuation": 280000,
            "ccy": {"label": "人民币", "value": "CNY"},
            "firstInvestmentDate": "2026-06-30",
            "totalInvestment": 50000,
            "totalRecovered": 0,
            "exitAmount": 0,
            "remainAmount": 50000,
            "fairValue": 51800,
            "latestRatio": 18.5,
            "isStartupTech": False,
            "isSpecializedRefined": True,
            "isUnicorn": False,
            "isPotentialUnicorn": True,
            "isTalentPlan": True,
            "isHighNewTech": True,
            "isBelongMinorEnterprise": True,
            "isGazelle": False,
            "isAlevelTaxpayer": True,
            "isEnjoyNationalFinancial": True
        },
        "conflictsToReview": [
            {"field": "preInvestmentValuation", "values": [180000, 200000], "expectedResolution": "采用正式投资协议200000万元，并保留基础材料180000万元作为冲突证据"},
            {"field": "registeredCapital", "values": [30000, 28000], "expectedResolution": "当前表单无该字段；若知识库扩展后识别，应提示人工复核"}
        ]
    }
    path = OUT / "预期识别结果.json"
    path.write_text(json.dumps(expected, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return path


def build_readme():
    text = """# 产业基金智能填单自测材料

本目录是一组虚构测试数据，仅用于验证文件上传、文档解析、OCR、多文件 RAG、字段证据、置信度与冲突处理。

## 推荐测试顺序

1. 先单独上传 `01_企业基本情况及融资说明.docx`，检查企业、项目和业务描述字段。
2. 再上传 `02_增资协议核心条款.pdf`，检查投资金额、协议日期、投前/投后估值和持股比例。
3. 上传 `03_投后估值与持股情况说明.docx`，检查最新估值、最新持股、累计投资和公允价值。
4. 上传 `04_企业资质证明汇总.pdf`，检查十个企业评选布尔字段。
5. 单独上传 `05_扫描件_高新技术企业证书.pdf`，验证扫描 PDF 是否进入 OCR 或多模态识别分支。
6. 最后一次性上传全部文件，检查跨文件合并、证据定位和冲突决策。

## 重点断言

- 投前估值应优先采用正式协议中的 `200,000万元`，而不是企业基础材料中的 `180,000万元`。
- 最新估值应为 `280,000万元`，最新持股比例应为 `18.50%`。
- 被投企业和出资主体应映射为系统下拉项，而不是仅回填纯文本。
- 对注册资本 `30,000万元 / 28,000万元` 的差异应给出人工复核提示；当前智能填单表单未包含注册资本字段。
- 扫描 PDF 本身不包含文本层，若能识别证书编号与有效期，说明 OCR/多模态路径生效。

完整期望值见 `预期识别结果.json`。
"""
    path = OUT / "README_测试说明.md"
    path.write_text(text, encoding="utf-8")
    return path


if __name__ == "__main__":
    outputs = [build_company_docx(), build_agreement_pdf(), build_valuation_docx(), build_qualifications_pdf(), build_scanned_pdf(), build_expected_json(), build_readme()]
    for item in outputs:
        print(item)
