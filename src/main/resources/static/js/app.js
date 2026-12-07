// 初回提出用の固定仮データ。画面に示す期限と件数は実際のAPI・DBとは連動しない。
const systems = [
  { id: "sales", name: "販売管理", alertMonths: 12, dependency: "identity", components: [
    { id: "sales-os", name: "Amazon Linux", version: "2023", product: "amazon-linux", cycle: "2023", deadline: "2029/06/30", source: "EOL日", status: "未計画", plans: [], memo: "更新計画はこれから検討する。" },
    { id: "sales-db", name: "PostgreSQL", version: "18.7", product: "postgresql", cycle: "18", deadline: "2030/11/14", source: "EOL日", status: "対応中", plans: [{ name: "更新手順の確認", dates: "2027/01/19～01/20", start: "2027/01/19", end: "2027/01/20", state: "確定", stop: "未確認" }], checklist: [true, true, false, false], memo: "次期更新時の互換性を事前検証する。" },
    { id: "sales-batch", name: "販売管理バッチ", version: "1.4", deadline: "2027/03/31", source: "手入力", status: "計画中", plans: [{ name: "バッチ改修", dates: "2027/02/10～02/12", start: "2027/02/10", end: "2027/02/12", state: "仮", stop: "なし" }, { name: "切替確認", dates: "2027/03/15", start: "2027/03/15", end: "2027/03/15", state: "仮", stop: "未確認" }], memo: "夜間処理の停止可能時間を確認する。" }
  ] },
  { id: "portal", name: "顧客ポータル", alertMonths: 6, dependency: "identity", components: [
    { id: "portal-gateway", name: "APIゲートウェイ", version: "2.3", deadline: "2026/11/30", source: "手入力", status: "未計画", plans: [], memo: "期限超過の表示例。" },
    { id: "portal-web", name: "Webサーバー", version: "1.0", deadline: "2027/04/30", source: "手入力", status: "未計画", plans: [], memo: "警告期間内の表示例。" },
    { id: "portal-cache", name: "キャッシュ設定", version: "未確認", deadline: null, status: "未計画", plans: [], memo: "ライフサイクル情報は未設定。" }
  ] },
  { id: "identity", name: "社内認証基盤", alertMonths: 12, dependency: null, components: [
    { id: "identity-core", name: "認証モジュール", version: "3.2", deadline: "2027/08/31", source: "手入力", status: "完了", plans: [{ name: "更新作業", dates: "2026/10/05", start: "2026/10/05", end: "2026/10/05", state: "完了", stop: "あり" }], checklist: [true, true, true, true], memo: "更新作業は完了済み。" }
  ] }
];
const items = systems.flatMap(system => system.components.map(component => ({ ...component, system })));
const sampleToday = "2026/12/07";
const checklistNames = ["動作検証", "リリース準備", "リリース判定", "リリース"];
const note = '<p class="sample-note">画面確認用の仮データです。期限・取得日・件数は実際のAPIやDBと連動していません。</p>';
const alertHelp = "未計画は作業予定が登録されていない状態です。期限前の警告は、システムごとに設定した期間から表示します。";

function status(value) {
  const styles = { "未計画": "unplanned", "計画中": "planning", "対応中": "active", "完了": "done" };
  return `<span class="status status-${styles[value]}">${value}</span>`;
}
function deadline(item) { return item.deadline || '<span class="muted">期限未設定</span>'; }
function itemLink(item, label = "詳細を見る") { return `<a href="#component/${item.id}">${label}</a>`; }
function helpTip(id, label, text) {
  return `<details class="help-tip"><summary aria-label="${label}の説明" aria-describedby="${id}">?</summary><span id="${id}" class="help-bubble" role="tooltip">${text}</span></details>`;
}
function table(headings, rows) {
  return `<div class="table-wrap"><table><thead><tr>${headings.map(h => `<th scope="col">${h}</th>`).join("")}</tr></thead><tbody>${rows.map(cells => `<tr>${cells.map(cell => `<td>${cell}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
}
function dashboard() {
  const overdue = items.filter(i => i.deadline && i.deadline < sampleToday && i.status === "未計画");
  const warning = items.filter(i => {
    if (!i.deadline || i.deadline < sampleToday || i.status !== "未計画") return false;
    const threshold = new Date(`${sampleToday.replaceAll("/", "-")}T00:00:00`);
    threshold.setMonth(threshold.getMonth() + i.system.alertMonths);
    return i.deadline <= `${threshold.getFullYear()}/${String(threshold.getMonth() + 1).padStart(2, "0")}/${String(threshold.getDate()).padStart(2, "0")}`;
  });
  const active = items.filter(i => i.status === "対応中");
  const attention = [...overdue, ...warning];
  const upcoming = items.filter(i => i.deadline && i.deadline >= sampleToday && i.status !== "完了").sort((a, b) => a.deadline.localeCompare(b.deadline)).slice(0, 3);
  return { title: "ダッシュボード", description: "期限と対応状況を確認する入口です。", crumbs: [], content: `${note}
    <div class="card-grid"><a class="panel summary-card" href="#dashboard-attention"><h2>期限超過・未計画</h2><p class="metric danger-text">${overdue.length}件</p></a><a class="panel summary-card" href="#dashboard-attention"><h2>警告期間内・未計画</h2><p class="metric warning-text">${warning.length}件</p></a><a class="panel summary-card" href="#systems"><h2>対応中</h2><p class="metric">${active.length}件</p></a></div>
    <p class="guidance-note">${alertHelp}</p>
    <section class="panel" id="dashboard-attention"><div class="section-heading"><h2>要対応の項目</h2><a href="#annual">年度別対応を見る →</a></div>${table(["システム", "構成要素", "対応期限", "状況", ""], attention.map(i => [`<a href="#system/${i.system.id}">${i.system.name}</a>`, i.name, deadline(i), `${i.deadline < sampleToday ? '<span class="status status-overdue">期限超過</span> ' : ""}${status(i.status)}`, itemLink(i)]))}</section>
    <section class="panel"><div class="section-heading"><h2>直近の対応期限</h2><a href="#annual">年度別対応を見る →</a></div>${table(["期限", "システム", "構成要素", "次の作業予定", "状況"], upcoming.map(i => [i.deadline, i.system.name, itemLink(i, i.name), i.plans[0]?.dates || "未設定", status(i.status)]))}</section>` };
}
function systemList() {
  return { title: "システム一覧", description: "登録済みシステムを探し、詳細を確認します。", crumbs: [], content: `${note}<section class="panel"><div class="section-heading"><h2>登録済みシステム</h2><span class="muted">登録操作は最終版で実装</span></div><label class="search-label" for="system-search">システム名で検索</label><input id="system-search" type="search" placeholder="システム名を入力" autocomplete="off"><p id="search-count" class="muted" aria-live="polite"></p><div id="system-results"></div></section>` };
}
function renderSystemResults(query = "") {
  const results = systems.filter(system => system.name.includes(query.trim()));
  document.getElementById("search-count").textContent = `${results.length}件のシステム`;
  document.getElementById("system-results").innerHTML = results.length ? table(["システム名", "構成要素数", "未計画", "警告開始期間", ""], results.map(system => [
    `<a href="#system/${system.id}">${system.name}</a>`, `${system.components.length}件`, `${system.components.filter(i => i.deadline && i.status === "未計画").length}件`, `${system.alertMonths}か月前`, `<a href="#system/${system.id}">詳細を見る</a>`
  ])) : '<p class="empty-state">該当するシステムはありません。検索語を変えてください。</p>';
}
function systemDetail(system) {
  const rows = system.components.map(i => [itemLink(i, i.name), i.version || "未設定", i.cycle || "未設定", deadline(i), `${i.plans.length}件`, status(i.status), itemLink(i)]);
  const cycleHelp = "ライフサイクル情報を確認する製品系列です。例：導入済み18.7の参照先は18系列です。";
  const dependency = systems.find(s => s.id === system.dependency);
  const planned = system.components.filter(i => i.plans.length);
  const calendar = planned.length ? `<div class="calendar-preview"><span>構成要素</span><span>月</span><span>火</span><span>水</span><span>木</span><span>金</span>${planned.map(i => `<strong>${i.name}</strong><span class="calendar-bar ${i.plans[0].state === "仮" ? "tentative" : ""}">${i.plans[0].name}</span><span></span><span></span><span></span><span></span>`).join("")}</div>` : '<p class="empty-state">作業予定はありません。</p>';
  return { title: system.name, description: `未計画警告：期限の${system.alertMonths}か月前から ・ 構成要素 ${system.components.length}件`, crumbs: [{ text: "システム一覧", href: "#systems" }], content: `${note}<p class="guidance-note">${alertHelp}</p>
    <section class="panel"><div class="section-heading"><h2>構成要素一覧</h2><span class="muted">登録操作は最終版で実装</span></div>${table(["構成要素", "導入済み", `対象バージョン系列 ${helpTip("cycle-table-help", "対象バージョン系列", cycleHelp)}`, "対応期限", "予定数", "状況", ""], rows)}</section>
    <section class="panel"><div class="section-heading"><h2>作業予定カレンダー</h2><span class="static-label">完成イメージ・操作不可</span></div><p class="muted">曜日と横棒の位置はレイアウト例です。日／週表示と実際の日付配置は後続工程で実装します。</p>${calendar}</section>
    <section class="panel"><h2>システム間依存（このシステムが依存する先）</h2>${dependency ? `<a href="#system/${dependency.id}">${dependency.name} →</a>` : '<p class="muted">登録なし</p>'}</section>` };
}
function componentDetail(item) {
  const plans = item.plans.length ? table(["作業名", "予定期間", "状態", "停止予定", "実績"], item.plans.map(p => [p.name, p.dates, p.state, p.stop, p.state === "完了" ? "完了入力済み" : "未完了"])) : '<p class="empty-state">作業予定はありません。</p>';
  const checklist = item.checklist ? `<section class="panel"><h2>対応計画チェックリスト</h2><ul class="checklist">${item.checklist.map((done, index) => `<li><span class="status status-${done ? "done" : "unplanned"}">${done ? "完了" : "未着手"}</span> ${checklistNames[index]}</li>`).join("")}</ul><p class="muted">状態変更と保存は最終版で実装します。</p></section>` : "";
  const cycleHelp = "ライフサイクル情報を確認する製品系列です。例：導入済み18.7の参照先は18系列です。";
  return { title: item.name, description: `所属：${item.system.name}`, crumbs: [{ text: "システム一覧", href: "#systems" }, { text: item.system.name, href: `#system/${item.system.id}` }], content: `${note}
    <div class="detail-grid"><section class="panel"><h2>ライフサイクル情報</h2><dl class="facts"><dt>導入済みバージョン</dt><dd>${item.version || "未設定"}</dd><dt>API製品</dt><dd>${item.product || "未設定"}</dd><dt>対象バージョン系列<small class="field-help">${cycleHelp}</small></dt><dd>${item.cycle || "未設定"}</dd><dt>対応期限</dt><dd>${deadline(item)}</dd><dt>期限の根拠</dt><dd>${item.source || "未設定"}</dd><dt>情報取得日</dt><dd>仮データのため該当なし</dd></dl></section><section class="panel"><h2>対応状況</h2><p>${status(item.status)}</p><p class="muted">最終版では作業予定と担当者の完了入力から判定します。</p></section></div>
    <section class="panel"><div class="section-heading"><h2>作業予定</h2><span class="muted">追加・完了入力は最終版で実装</span></div>${plans}</section>${checklist}
    <section class="panel"><div class="section-heading"><h2>構成要素メモ</h2><span class="static-label">表示イメージ・編集不可</span></div><p>${item.memo}</p></section><section class="panel"><h2>構成要素間依存</h2><p class="muted">依存関係の表示は後続工程で追加します。</p></section>` };
}
const annualFilters = { system: "all", status: "all" };
function currentFiscalYear() {
  const today = new Date();
  return today.getFullYear() - (today.getMonth() < 3 ? 1 : 0);
}
function fiscalMonth(year, index) {
  return { year: index < 9 ? year : year + 1, month: index < 9 ? index + 4 : index - 8 };
}
function annualCalendarRows(item, year) {
  const makeCells = (plan) => Array.from({ length: 12 }, (_, index) => {
    const part = fiscalMonth(year, index);
    const month = `${part.year}/${String(part.month).padStart(2, "0")}`;
    if (!plan) return item.deadline.startsWith(month) ? '<span class="annual-deadline" title="対応期限">◆</span>' : "";
    const first = `${month}/01`;
    const last = `${month}/${String(new Date(part.year, part.month, 0).getDate()).padStart(2, "0")}`;
    if (plan.start <= last && plan.end >= first) return `<span class="annual-plan ${plan.state === "仮" ? "tentative" : "confirmed"}" title="${plan.name}：${plan.dates}・停止予定${plan.stop}">${plan.state === "仮" ? "┄" : "━"}${plan.stop === "あり" ? " ■" : ""}</span>`;
    return "";
  });
  const label = `${item.system.name}／${item.name}`;
  const rows = [[itemLink(item, label), ...makeCells(null)]];
  for (const plan of item.plans) {
    if (plan.start <= `${year + 1}/03/31` && plan.end >= `${year}/04/01`) rows.push([`<span class="annual-row-note">${plan.name}</span>`, ...makeCells(plan)]);
  }
  return rows;
}
function annualPage(yearValue, modeValue) {
  const current = currentFiscalYear();
  const parsed = Number(yearValue);
  const year = Number.isInteger(parsed) && parsed >= 2000 && parsed <= 2100 ? parsed : current;
  const mode = modeValue === "list" ? "list" : "schedule";
  const start = `${year}/04/01`, end = `${year + 1}/03/31`;
  const inYear = items.filter(item => item.deadline && item.deadline >= start && item.deadline <= end);
  const selected = inYear.filter(item =>
    (annualFilters.system === "all" || item.system.id === annualFilters.system) &&
    (annualFilters.status === "all" || item.status === annualFilters.status));
  const systemOptions = systems.map(system => `<option value="${system.id}" ${annualFilters.system === system.id ? "selected" : ""}>${system.name}</option>`).join("");
  const statusOptions = ["未計画", "計画中", "対応中", "完了"].map(value => `<option value="${value}" ${annualFilters.status === value ? "selected" : ""}>${value}</option>`).join("");
  const months = Array.from({ length: 12 }, (_, index) => `${fiscalMonth(year, index).month}月`);
  const schedule = selected.length ? table(["システム／構成要素", ...months], selected.flatMap(item => annualCalendarRows(item, year))) : '<p class="empty-state">選択した年度・条件に該当する構成要素はありません。年度や絞り込みを変更してください。</p>';
  const list = selected.length ? table(["システム", "構成要素", "対応期限", "作業予定", "状況", ""], selected.map(item => [
    `<a href="#system/${item.system.id}">${item.system.name}</a>`, item.name, item.deadline,
    item.plans.length ? item.plans.map(plan => `${plan.name}（${plan.dates}・${plan.state}）`).join("<br>") : "未設定",
    status(item.status), itemLink(item)
  ])) : '<p class="empty-state">選択した年度・条件に該当する構成要素はありません。年度や絞り込みを変更してください。</p>';
  return { title: "年度別対応一覧", description: `対象期間：${start} ～ ${end}`, crumbs: [], content: `${note}
    <section class="panel annual-schedule"><div class="annual-heading"><a class="button-link" href="#annual/${year - 1}/${mode}">‹ 前年度</a><h2>${year}年度</h2><a class="button-link" href="#annual/${year + 1}/${mode}">次年度 ›</a></div>
    <div class="annual-controls"><div class="view-tabs"><a href="#annual/${year}/schedule" ${mode === "schedule" ? 'aria-current="page"' : ""}>月間スケジュール</a><a href="#annual/${year}/list" ${mode === "list" ? 'aria-current="page"' : ""}>一覧</a></div>
    <label>システム <select id="annual-system"><option value="all">すべてのシステム</option>${systemOptions}</select></label>
    <label>状況 <select id="annual-status"><option value="all">すべての状況</option>${statusOptions}</select></label></div>
    <p class="muted">対応期限がこの年度内にある構成要素：${selected.length}件。過年度の期限超過はダッシュボードで確認します。</p>
    ${mode === "schedule" ? `<p class="static-label">月間スケジュールの完成イメージ。日付・予定期間に応じた実データ表示は最終版で実装します。</p>${schedule}<p class="annual-legend">凡例：<span class="annual-deadline">◆</span> 対応期限　<span class="annual-plan confirmed">━</span> 確定作業　<span class="annual-plan tentative">┄</span> 仮予定　■ 停止予定あり</p>` : list}
    </section>` };
}
function resolveView() {
  const [route, id, mode] = location.hash.slice(1).split("/");
  if (route === "systems") return systemList();
  if (route === "annual") return annualPage(id, mode);
  if (route === "system") { const system = systems.find(s => s.id === id); if (system) return systemDetail(system); }
  if (route === "component") { const item = items.find(i => i.id === id); if (item) return componentDetail(item); }
  return dashboard();
}
function render() {
  const view = resolveView();
  document.title = `${view.title} | 対応計画支援`;
  document.getElementById("page-title").textContent = view.title;
  document.getElementById("page-description").textContent = view.description;
  document.getElementById("breadcrumb-current").textContent = view.title;
  document.getElementById("breadcrumb-links").innerHTML = view.crumbs.map(part => `<a href="${part.href}">${part.text}</a><span aria-hidden="true">/</span>`).join("");
  document.getElementById("view-content").innerHTML = view.content;
  const route = location.hash.slice(1).split("/")[0];
  const selected = route === "system" || route === "component" ? "systems" : route === "dashboard-attention" ? "dashboard" : route || "dashboard";
  document.querySelectorAll("[data-view]").forEach(link => { if (link.dataset.view === selected) link.setAttribute("aria-current", "page"); else link.removeAttribute("aria-current"); });
  if (route === "systems") { renderSystemResults(); document.getElementById("system-search").addEventListener("input", event => renderSystemResults(event.target.value)); }
  if (route === "annual") {
    document.getElementById("annual-system").addEventListener("change", event => { annualFilters.system = event.target.value; render(); });
    document.getElementById("annual-status").addEventListener("change", event => { annualFilters.status = event.target.value; render(); });
  }
  if (location.hash === "#dashboard-attention") document.getElementById("dashboard-attention")?.scrollIntoView();
}
addEventListener("hashchange", render);
render();
