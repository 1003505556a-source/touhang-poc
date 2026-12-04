"use strict";

const $ = (id) => document.getElementById(id);
const state = { result: null, reviews: {}, tableId: null, selection: null, timer: null };

const dates = {
  "2023": "2023年末",
  "2024": "2024年末",
  "2025h1": "2025年6月末",
};

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text !== undefined) element.textContent = text;
  if (className) element.className = className;
  return element;
}

function button(text, className, pressed, action) {
  const element = node("button", text, className);
  element.type = "button";
  element.setAttribute("aria-pressed", String(pressed));
  element.addEventListener("click", action);
  return element;
}

function activeTable() {
  return state.result.tables.find((table) => table.id === state.tableId);
}

function fieldKey(row, period) {
  return row.id + "|" + period;
}

function formatted(value) {
  if (value == null) return "—";
  const [integer, fraction = ""] = value.split(".");
  return integer.replace(/\B(?=(\d{3})+(?!\d))/g, ",") + "." + fraction.padEnd(2, "0");
}

function toCents(value) {
  const sign = value.startsWith("-") ? -1n : 1n;
  const [integer, fraction = ""] = value.replace(/^-/, "").split(".");
  return sign * (BigInt(integer) * 100n + BigInt(fraction.padEnd(2, "0")));
}

function notice(message, isError = false) {
  const element = $("notice");
  element.textContent = message;
  element.dataset.error = String(isError);
  element.hidden = !message;
}

function saveReviews() {
  try {
    sessionStorage.setItem("prospectus-reviews:" + state.result.version, JSON.stringify(state.reviews));
  } catch {
    // The current tab can continue when browser storage is unavailable.
  }
}

function applyResult(result) {
  if (state.result?.version !== result.version) {
    state.result = result;
    state.tableId = result.tables[0].id;
    state.selection = null;
    try {
      state.reviews = JSON.parse(sessionStorage.getItem("prospectus-reviews:" + result.version) || "{}");
    } catch {
      state.reviews = {};
    }
  } else {
    state.result = result;
  }
  $("waiting").hidden = true;
  $("workspace").hidden = false;
  $("extract").textContent = "重新提取";
  $("extract").disabled = false;
  if (!state.selection) selectDefault();
  draw();
}

function selectDefault() {
  const table = activeTable();
  const rows = table.rows;
  const period = "2025h1";
  const row = rows.find((item) => item.values[period].value !== null) || rows[0];
  state.selection = { row, period, page: state.reviews[fieldKey(row, period)]?.page ?? row.values[period].page };
}

function draw() {
  const totals = state.result.tables.flatMap((table) => table.rows).flatMap((row) => Object.values(row.values));
  const approved = Object.keys(state.reviews).length;
  $("candidate-count").textContent = totals.filter((value) => value.value !== null).length;
  $("approved-count").textContent = approved;
  $("pending-count").textContent = totals.length - approved;
  $("export").disabled = approved === 0;

  const table = activeTable();
  const nav = state.result.tables.map((item) => {
    const control = button(undefined, "nav-item", item.id === table.id, () => {
      state.tableId = item.id;
      selectDefault();
      notice("");
      draw();
      $("tables").querySelector('[aria-pressed="true"]')?.focus();
    });
    control.append(node("small", item.id), node("span", item.title));
    return control;
  });
  $("tables").replaceChildren(...nav);
  $("table-title").textContent = table.title;
  $("table-number").textContent = "表 " + table.id + " · 重点科目";
  const head = node("thead");
  const rowHead = node("tr");
  rowHead.append(node("th", "科目"));
  for (const period of state.result.periods) {
    const title = ["6-4", "6-7"].includes(table.id) ? dates[period.id] : period.label;
    rowHead.append(node("th", title));
  }
  head.append(rowHead);
  const body = node("tbody");
  for (const row of table.rows) {
    const tr = node("tr");
    const label = node("th", row.label);
    label.scope = "row";
    tr.append(label);
    for (const period of state.result.periods) {
      const name = period.id;
      const key = fieldKey(row, name);
      const source = row.values[name];
      const review = state.reviews[key];
      const selected = state.selection?.row.id === row.id && state.selection?.period === name;
      const status = review !== undefined ? "已复核" : source.value !== null ? "待核对" : "待录入";
      const amount = formatted(review?.value ?? source.value);
      const control = button(amount, "value", selected, () => {
        state.selection = { row, period: name, page: review?.page ?? source.page };
        notice("");
        draw();
        $("financial-table").querySelector('[aria-pressed="true"]')?.focus();
      });
      control.append(node("span", status));
      control.setAttribute("aria-label", row.label + " " + period.label + " " + amount + " " + status);
      if (review !== undefined) control.classList.add("approved");
      else if (source.value === null) control.classList.add("missing");
      const td = node("td");
      td.append(control);
      tr.append(td);
    }
    body.append(tr);
  }
  $("financial-table").replaceChildren(head, body);
  drawEquations(table);
  drawEvidence();
}

function drawEquations(table) {
  const panel = $("equations");
  const checks = {
    "6-4": ["资产总计", "负债合计", "所有者权益合计"],
    "6-7": ["资产总计", "负债合计", "所有者权益合计"],
    "6-6": ["期末现金及现金等价物余额", "期初现金及现金等价物余额", "现金及现金等价物净增加额"],
    "6-9": ["期末现金及现金等价物余额", "期初现金及现金等价物余额", "现金及现金等价物净增加额"],
  };
  const check = checks[table.id];
  panel.hidden = !check;
  if (!check) return;
  const rows = check.map((label) => table.rows.find((row) => row.label === label));
  const title = ["6-4", "6-7"].includes(table.id)
    ? "勾稽检查 · 资产 = 负债 + 权益"
    : "勾稽检查 · 期末现金 = 期初现金 + 净增加额";
  const lines = node("div", undefined, "equation-lines");
  for (const period of state.result.periods) {
    const values = rows.map((row) => row && state.reviews[fieldKey(row, period.id)]?.value);
    let status = "待复核";
    let cls = "pending";
    if (values.every((value) => value !== undefined)) {
      const [total, ...addends] = values.map(toCents);
      const difference = total - addends.reduce((a, b) => a + b, 0n);
      status = difference === 0n ? "一致" : "有差异";
      cls = difference === 0n ? "pass" : "fail";
    }
    const item = node("span", period.label + " · " + status);
    item.dataset.check = cls;
    lines.append(item);
  }
  panel.replaceChildren(node("p", title), lines);
}

function focusEvidence() {
  const selected = state.selection;
  if (!selected) return;
  const candidate = selected.row.values[selected.period];
  const marker = $("marker");
  marker.hidden = selected.page !== candidate.page || candidate.y == null;
  if (marker.hidden) {
    $("viewer").scrollTop = 0;
    return;
  }
  marker.style.top = (candidate.y * 100 - 0.95) + "%";
  $("viewer").scrollTop = $("source-image").clientHeight * candidate.y - $("viewer").clientHeight / 2;
}

function drawEvidence() {
  const selected = state.selection;
  $("selection").hidden = !selected;
  if (!selected) return;
  const { row, period, page } = selected;
  const source = state.result.periods.find((item) => item.id === period);
  const table = activeTable();
  const candidate = row.values[period];
  const pages = table.pages[period];
  const pageUrl = "/api/page/" + period + "/" + page;
  $("evidence-title").textContent = row.label;
  $("source-file").textContent = source.file;
  $("page-label").textContent = "PDF 第 " + page + " 页";
  $("prev").disabled = page === pages[0];
  $("next").disabled = page === pages.at(-1);
  $("open-page").href = pageUrl;
  const image = $("source-image");
  image.alt = table.title + "，PDF 第 " + page + " 页";
  if (image.getAttribute("src") === pageUrl && image.complete) focusEvidence();
  else {
    $("marker").hidden = true;
    image.onload = focusEvidence;
    image.src = pageUrl;
  }
  $("ocr-note").textContent = candidate.line
    ? "OCR 科目 " + candidate.line + " · 候选 " + formatted(candidate.value)
    : "未定位到可靠候选。请查看原报表后手工录入。";
  const review = state.reviews[fieldKey(row, period)];
  $("amount").value = review?.value ?? candidate.value ?? "";
  $("undo").hidden = review === undefined;
  $("form-error").hidden = true;
}

function changePage(direction) {
  const selected = state.selection;
  if (!selected) return;
  const pages = activeTable().pages[selected.period];
  const page = pages[pages.indexOf(selected.page) + direction];
  if (page !== undefined) {
    selected.page = page;
    drawEvidence();
  }
}

function checkInvalid(message) {
  $("form-error").textContent = message;
  $("form-error").hidden = false;
}

async function responseError(response) {
  try {
    return (await response.json()).message || "请求失败";
  } catch {
    return "请求失败（HTTP " + response.status + "）";
  }
}

function showWaiting(status) {
  $("workspace").hidden = true;
  $("waiting").hidden = false;
  $("export").disabled = true;
  const running = status.state === "running";
  $("extract").disabled = running;
  $("extract").textContent = running ? "正在提取…" : "提取主报表";
  $("waiting-title").textContent = running ? "正在识别主报表" : "准备提取主报表";
  $("waiting-text").textContent = running
    ? "已处理 " + status.done + " / " + status.total + " 页。首次提取可能需要几分钟。"
    : "从项目目录读取 2023、2024 年度报告及 2025 年半年报。";
  $("progress").hidden = !running;
  if (running) {
    $("progress").max = status.total;
    $("progress").value = status.done;
  }
}

async function loadState() {
  try {
    const response = await fetch("/api/state");
    if (!response.ok) throw new Error(await responseError(response));
    const status = await response.json();
    if (status.state === "ready") {
      applyResult(status.result);
      return;
    }
    showWaiting(status);
    if (status.state === "running") {
      clearTimeout(state.timer);
      state.timer = setTimeout(loadState, 1800);
    } else if (status.state === "error") {
      notice(status.message, true);
    }
  } catch (error) {
    showWaiting({ state: "error" });
    notice(error.message, true);
  }
}

$("extract").addEventListener("click", async () => {
  $("extract").disabled = true;
  notice("");
  try {
    const response = await fetch("/api/extract", { method: "POST" });
    if (!response.ok) throw new Error(await responseError(response));
    showWaiting(await response.json());
    await loadState();
  } catch (error) {
    $("extract").disabled = false;
    notice(error.message, true);
  }
});

$("review-form").addEventListener("submit", (event) => {
  event.preventDefault();
  const selected = state.selection;
  if (!selected) return;
  const value = $("amount").value.trim().replace(/−/g, "-");
  if (!/^-?(?:\d{1,15}|\d{1,3}(?:,\d{3}){1,4})(?:\.\d{1,2})?$/.test(value)) {
    checkInvalid("请输入有效的原文金额，最多两位小数。");
    return;
  }
  state.reviews[fieldKey(selected.row, selected.period)] = { value: value.replaceAll(",", ""), page: selected.page };
  saveReviews();
  draw();
  notice("金额已确认，可继续复核其他科目或导出 Word。");
});

$("undo").addEventListener("click", () => {
  delete state.reviews[fieldKey(state.selection.row, state.selection.period)];
  saveReviews();
  draw();
  notice("已撤销本项确认。");
  $("amount").focus();
});

$("prev").addEventListener("click", () => changePage(-1));
$("next").addEventListener("click", () => changePage(1));

$("export").addEventListener("click", async () => {
  $("export").disabled = true;
  notice("");
  try {
    const response = await fetch("/api/export", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ version: state.result.version, reviews: state.reviews }),
    });
    if (!response.ok) throw new Error(await responseError(response));
    const url = URL.createObjectURL(await response.blob());
    const download = node("a");
    download.href = url;
    download.download = "宁海城投募集说明书-第六章复核稿.docx";
    download.click();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
    notice("Word 复核稿已生成。");
  } catch (error) {
    notice(error.message, true);
  } finally {
    $("export").disabled = Object.keys(state.reviews).length === 0;
  }
});

loadState();

