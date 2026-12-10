// ローカルDBの登録情報を画面に表示する。
let systems = [];
let items = [];
let dataError = "";
let checklistDirty = false;
let previousHash = location.hash;
let restoringHash = false;
let calendarMode = "week";
let calendarCursor = new Date().toLocaleDateString("sv-SE");
const sampleToday = new Date().toLocaleDateString("sv-SE").replaceAll("-", "/");
const checklistNames = ["動作検証", "リリース準備", "リリース判定", "リリース"];
const note = '<p class="sample-note">登録情報とAPI取得結果はローカルPostgreSQLに保存されます。ライフサイクル情報の取得元と日時は構成要素詳細で確認できます。</p>';
const checkCodes = ["OPERATIONAL_TEST", "RELEASE_PREPARATION", "RELEASE_DECISION", "RELEASE"];
const workStates = { TENTATIVE: "仮", CONFIRMED: "確定", POSTPONED: "延期", CANCELLED: "中止", COMPLETED: "完了" };
const downtimeStates = { UNCONFIRMED: "未確認", YES: "あり", NO: "なし" };
const alertHelp = "未計画は有効な作業予定がない状態です。期限前の警告は、システムごとに設定した期間から表示します。";

function escapeHTML(value) {
  return String(value ?? "").replace(/[&<>"']/g, character => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[character]);
}
function toUiComponent(component) {
  const deadlineValue = component.manualDeadline ? component.manualDeadline.replaceAll("-", "/") : null;
  const plan = component.plan;
  const plans = (plan?.workItems || []).map(work => ({ ...work, dates: `${work.startDate.replaceAll("-", "/")}～${work.endDate.replaceAll("-", "/")}`,
    start: work.startDate.replaceAll("-", "/"), end: work.endDate.replaceAll("-", "/"), state: workStates[work.status], stop: downtimeStates[work.downtimeStatus] }));
  return { id: String(component.id), systemId: String(component.systemId), systemName: component.systemName,
    name: component.name, version: component.installedVersion, product: component.productSlug, cycle: component.releaseCycle,
    deadline: deadlineValue, manualDeadline: component.manualDeadline, source: component.manualSource, checkedAt: component.manualCheckedAt,
    deadlineBasis: deadlineValue ? "手入力" : null, lifecycle: null, lifecycleError: null,
    status: plan?.status || "未計画", plan, plans, checklist: plan?.checklist,
    memo: component.memo || "", dependencies: component.dependencies || [] };
}
function toUiSystem(system) {
  return { id: String(system.id), name: system.name, alertMonths: system.alertLeadMonths,
    dependencies: system.dependencies || [], components: system.components.map(toUiComponent),
    dependencySchedules: (system.dependencySchedules || []).map(work => ({ ...work, id: String(work.workId),
      name: work.workName, systemId: String(work.systemId), componentId: String(work.componentId),
      start: work.startDate.replaceAll("-", "/"), end: work.endDate.replaceAll("-", "/") })) };
}
async function loadSystems(overrides = new Map()) {
  try {
    const response = await fetch("/api/systems");
    if (!response.ok) throw new Error("システム情報を読み込めませんでした。");
    systems = (await response.json()).map(toUiSystem);
    const slugs = [...new Set(systems.flatMap(system => system.components.map(component => component.product)).filter(Boolean))];
    const details = await Promise.all(slugs.map(async slug => {
      try { return [slug, overrides.get(slug) || await apiRequest(`/api/lifecycle/products/${encodeURIComponent(slug)}`)]; }
      catch (error) { return [slug, { error: error.message }]; }
    }));
    const bySlug = new Map(details);
    for (const system of systems) for (const component of system.components) {
      if (!component.product) continue;
      const detail = bySlug.get(component.product);
      if (detail?.error) { component.lifecycleError = detail.error; continue; }
      const cycle = detail?.cycles?.find(candidate => candidate.name === component.cycle);
      component.lifecycle = { label: detail.label, sourceUrl: detail.sourceUrl, fetchedAt: detail.fetchedAt,
        eol: cycle?.eol || null, supportEnd: cycle?.supportEnd || null, state: detail.state,
        failureReason: detail.failureReason, checkedAt: detail.checkedAt };
      if (cycle?.eol || cycle?.supportEnd) {
        component.deadline = (cycle.eol || cycle.supportEnd).replaceAll("-", "/");
        component.deadlineBasis = cycle.eol ? "EOL日" : "サポート終了日";
      }
    }
    items = systems.flatMap(system => system.components.map(component => ({ ...component, system })));
    dataError = "";
  } catch (error) {
    systems = [];
    items = [];
    dataError = `${error.message} PostgreSQLへの接続とアプリの起動状態を確認してください。`;
  }
}

function status(value) {
  const styles = { "未計画": "unplanned", "計画中": "planning", "対応中": "active", "完了": "done" };
  return `<span class="status status-${styles[value]}">${value}</span>`;
}
function statusGuidance(value) {
  const guidance = {
    "未計画": "有効な作業予定がありません（予定なし・延期・中止のみ）。対応方針を決め、作業予定を追加してください。",
    "計画中": "仮の作業予定がありますが、確定予定はありません。内容を確認し、実施できる予定を確定してください。",
    "対応中": "確定した作業予定があります。作業を進め、完了したら状態を「完了」にして実績日を入力してください。",
    "完了": "有効な作業予定がすべて完了しています。状況を確認し、追加対応が必要なら新しい作業予定を登録してください。"
  };
  return guidance[value] || "";
}
function deadline(item) { return item.deadline || '<span class="muted">期限未設定</span>'; }
function itemLink(item, label = "詳細を見る") { return `<a href="#component/${item.id}">${label}</a>`; }
function helpTip(id, label, text) {
  return `<details class="help-tip"><summary aria-label="${label}の説明" aria-describedby="${id}">?</summary><span id="${id}" class="help-bubble" role="tooltip">${text}</span></details>`;
}
function table(headings, rows) {
  return `<div class="table-wrap"><table><thead><tr>${headings.map(h => `<th scope="col">${h}</th>`).join("")}</tr></thead><tbody>${rows.map(cells => `<tr>${cells.map(cell => `<td>${cell}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
}
function unplannedAlert(item) {
  if (!item.deadline || item.status !== "未計画") return null;
  if (item.deadline < sampleToday) return "overdue";
  const [year, month, day] = item.deadline.split("/").map(Number);
  const first = new Date(year, month - 1 - item.system.alertMonths, 1);
  const lastDay = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
  const warningStart = `${first.getFullYear()}/${String(first.getMonth() + 1).padStart(2, "0")}/${String(Math.min(day, lastDay)).padStart(2, "0")}`;
  return sampleToday >= warningStart ? "warning" : null;
}
function dashboard() {
  const overdue = items.filter(i => unplannedAlert(i) === "overdue");
  const warning = items.filter(i => unplannedAlert(i) === "warning");
  const active = items.filter(i => i.status === "対応中");
  const attention = [...overdue, ...warning];
  const upcoming = items.filter(i => i.deadline && i.deadline >= sampleToday && i.status !== "完了").sort((a, b) => a.deadline.localeCompare(b.deadline)).slice(0, 3);
  return { title: "ダッシュボード", description: "期限と対応状況を確認する入口です。", crumbs: [], content: `${note}
    ${dataError ? `<p class="error-message" role="alert">${escapeHTML(dataError)}</p>` : ""}<div class="card-grid"><a class="panel summary-card" href="#dashboard-attention"><h2>期限超過・未計画</h2><p class="metric danger-text">${overdue.length}件</p></a><a class="panel summary-card" href="#dashboard-attention"><h2>警告期間内・未計画</h2><p class="metric warning-text">${warning.length}件</p></a><a class="panel summary-card" href="#systems"><h2>対応中</h2><p class="metric">${active.length}件</p></a></div>
    <p class="guidance-note">${alertHelp}</p>
    <section class="panel" id="dashboard-attention"><div class="section-heading"><h2>要対応の項目</h2><a href="#annual">年度別対応を見る →</a></div>${table(["システム", "構成要素", "対応期限", "状況", ""], attention.map(i => [`<a href="#system/${i.system.id}">${escapeHTML(i.system.name)}</a>`, escapeHTML(i.name), deadline(i), `${i.deadline < sampleToday ? '<span class="status status-overdue">期限超過</span> ' : ""}${status(i.status)}`, itemLink(i)]))}</section>
    <section class="panel"><div class="section-heading"><h2>直近の対応期限</h2><a href="#annual">年度別対応を見る →</a></div>${table(["期限", "システム", "構成要素", "次の作業予定", "状況"], upcoming.map(i => [i.deadline, escapeHTML(i.system.name), itemLink(i, escapeHTML(i.name)), i.plans[0]?.dates || "未設定", status(i.status)]))}</section>` };
}
function systemList() {
  return { title: "システム一覧", description: "登録済みシステムを探し、詳細を確認します。", crumbs: [], content: `${note}<section class="panel"><div class="section-heading"><h2>登録済みシステム</h2><a class="button-link" href="#system-form/new">システム登録</a></div>${dataError ? `<p class="error-message" role="alert">${escapeHTML(dataError)}</p>` : ""}<label class="search-label" for="system-search">システム名で検索</label><input id="system-search" type="search" placeholder="システム名を入力" autocomplete="off"><p id="search-count" class="muted" aria-live="polite"></p><div id="system-results"></div></section>` };
}
function renderSystemResults(query = "") {
  if (!document.getElementById("system-results")) return;
  const results = systems.filter(system => system.name.includes(query.trim()));
  document.getElementById("search-count").textContent = `${results.length}件のシステム`;
  document.getElementById("system-results").innerHTML = results.length ? table(["システム名", "構成要素数", "未計画アラート", "警告開始期間", ""], results.map(system => [
    `<a href="#system/${system.id}">${escapeHTML(system.name)}</a>`, `${system.components.length}件`, `${system.components.filter(i => unplannedAlert({ ...i, system })).length}件`, `${system.alertMonths}か月前`, `<a href="#system/${system.id}">詳細を見る</a>`
  ])) : '<div class="empty-state"><p>該当するシステムはありません。</p><a href="#system-form/new">システムを登録する</a></div>';
}
function systemDetail(system) {
  const rows = system.components.map(i => [itemLink(i, escapeHTML(i.name)), escapeHTML(i.version || "未設定"), escapeHTML(i.cycle || "未設定"), deadline(i), i.plans.length + "件", status(i.status), itemLink(i)]);
  const cycleHelp = "導入済み18.7なら、18系列のバージョン情報を参照します。";
  const active = work => !["POSTPONED", "CANCELLED"].includes(work.status);
  const workItems = system.components.flatMap(component => component.plans.filter(active).map(work => ({
    ...work, componentId: component.id, componentName: component.name, systemId: system.id, systemName: system.name
  })));
  const dependencyItems = (system.dependencySchedules || []).filter(active);
  const notices = [];
  const distance = (first, second) => Math.round((new Date(second + "T00:00:00") - new Date(first + "T00:00:00")) / 86400000);
  const addPairNotice = (first, second) => {
    if (first.id === second.id) return;
    const overlapStart = first.startDate > second.startDate ? first.startDate : second.startDate;
    const overlapEnd = first.endDate < second.endDate ? first.endDate : second.endDate;
    if (overlapStart <= overlapEnd) {
      notices.push('<li class="schedule-attention schedule-attention-strong"><strong>同日作業があります</strong>：' +
        escapeHTML(first.systemName) + '／' + escapeHTML(first.componentName) + '「' + escapeHTML(first.name) + '」と' +
        escapeHTML(second.systemName) + '／' + escapeHTML(second.componentName) + '「' + escapeHTML(second.name) +
        '」の予定が' + overlapStart.replaceAll("-", "/") + '～' + overlapEnd.replaceAll("-", "/") +
        'に重なっています。まとめて実施するか、日程を分けるか確認できます。</li>');
      return;
    }
    if (first.componentId === second.componentId) return;
    const earlier = first.endDate < second.startDate ? first : second;
    const later = earlier === first ? second : first;
    const gap = distance(earlier.endDate, later.startDate);
    if (gap <= 7) notices.push('<li class="schedule-attention schedule-attention-near"><strong>予定日が近接しています（' +
      gap + '日間隔）</strong>：' + escapeHTML(earlier.systemName) + '／' + escapeHTML(earlier.componentName) +
      '「' + escapeHTML(earlier.name) + '」の終了後、' + escapeHTML(later.systemName) + '／' +
      escapeHTML(later.componentName) + '「' + escapeHTML(later.name) +
      '」が始まります。人員や作業の進め方を確認できます。</li>');
  };
  for (let first = 0; first < workItems.length; first++)
    for (let second = first + 1; second < workItems.length; second++) addPairNotice(workItems[first], workItems[second]);
  for (const stop of dependencyItems.filter(work => work.downtimeStatus === "YES")) {
    notices.push('<li class="schedule-attention schedule-attention-info"><strong>依存先に停止予定があります</strong>：' +
      escapeHTML(stop.systemName) + '／' + escapeHTML(stop.componentName) + '「' + escapeHTML(stop.workName) +
      '」（' + stop.start + '～' + stop.end + '）。関連する作業予定を確認できます。</li>');
    for (const work of workItems) if (work.startDate <= stop.endDate && stop.startDate <= work.endDate) {
      const start = work.startDate > stop.startDate ? work.startDate : stop.startDate;
      const end = work.endDate < stop.endDate ? work.endDate : stop.endDate;
      notices.push('<li class="schedule-attention schedule-attention-strong"><strong>依存先の停止期間と重なる予定があります</strong>：' +
        escapeHTML(work.componentName) + '「' + escapeHTML(work.name) + '」と' + escapeHTML(stop.systemName) +
        '／' + escapeHTML(stop.componentName) + '「' + escapeHTML(stop.workName) + '」が' +
        start.replaceAll("-", "/") + '～' + end.replaceAll("-", "/") +
        'に重なっています。作業のまとめ方や分け方を確認できます。</li>');
    }
  }
  for (const work of workItems) for (const dependency of dependencyItems) addPairNotice(work, dependency);
  const noticesPanel = notices.length ? '<ul class="schedule-attention-list">' + notices.join("") + '</ul>' :
    '<p class="muted">確認が必要な日程の重なりや近接はありません。</p>';

  const cursor = new Date(calendarCursor + "T00:00:00");
  const dayCount = calendarMode === "week" ? 7 : 1;
  const calendarEnd = new Date(cursor);
  calendarEnd.setDate(cursor.getDate() + dayCount - 1);
  const dayLabels = Array.from({ length: dayCount }, (_, index) => {
    const date = new Date(cursor);
    date.setDate(cursor.getDate() + index);
    return date;
  });
  const dateLabel = date => date.getFullYear() + "/" + String(date.getMonth() + 1).padStart(2, "0") +
    "/" + String(date.getDate()).padStart(2, "0");
  const startIso = dateLabel(cursor).replaceAll("/", "-");
  const endIso = dateLabel(calendarEnd).replaceAll("/", "-");
  const calendarRows = system.components.flatMap(component => {
    const plans = component.plans.filter(work => work.startDate <= endIso && startIso <= work.endDate);
    const deadlineDate = component.deadline ? component.deadline.replaceAll("/", "-") : null;
    if (!plans.length && !(deadlineDate >= startIso && deadlineDate <= endIso)) return [];
    const cells = dayLabels.map(date => {
      const iso = dateLabel(date).replaceAll("/", "-");
      const marker = deadlineDate === iso ? '<span class="calendar-deadline" aria-label="対応期限">◆ 対応期限</span>' : "";
      const bars = plans.filter(work => work.startDate <= iso && iso <= work.endDate).map(work => {
        const style = { TENTATIVE: "tentative", CONFIRMED: "confirmed", POSTPONED: "postponed", CANCELLED: "cancelled", COMPLETED: "completed" }[work.status] || "confirmed";
        const stop = { YES: "停止あり", NO: "停止なし", UNCONFIRMED: "停止未確認" }[work.downtimeStatus] || "停止未確認";
        return '<span class="calendar-work ' + style + '" title="' + escapeHTML(work.name) + "：" +
          work.startDate + "～" + work.endDate + "・" + workStates[work.status] + "・" + stop + '">' +
          escapeHTML(work.name) + "（" + workStates[work.status] + "・" + stop + "）</span>";
      }).join("");
      return "<td>" + marker + bars + "</td>";
    }).join("");
    return ['<tr><th scope="row"><a href="#component/' + component.id + '">' + escapeHTML(component.name) +
      "</a></th>" + cells + "</tr>"];
  });
  const calendar = calendarRows.length ?
    '<div class="calendar-grid-wrap"><table class="calendar-grid"><thead><tr><th scope="col">構成要素</th>' +
    dayLabels.map(date => "<th scope=\"col\">" + dateLabel(date) + "（" + "日月火水木金土"[date.getDay()] +
      "）</th>").join("") + "</tr></thead><tbody>" + calendarRows.join("") + "</tbody></table></div>" :
    '<p class="empty-state">表示期間内の作業予定・対応期限はありません。</p>';

  return { title: system.name, description: "未計画警告：期限の" + system.alertMonths + "か月前から ・ 構成要素 " + system.components.length + "件",
    crumbs: [{ text: "システム一覧", href: "#systems" }], content: note + '<p class="guidance-note">' + alertHelp + '</p>' +
    '<section class="panel"><div class="section-heading"><div><h2>' + escapeHTML(system.name) + '</h2><p class="muted">未計画警告：期限の' +
    system.alertMonths + 'か月前から</p></div><div class="action-group"><a class="button-link" href="#system-form/' + system.id +
    '">編集</a><a class="button-link" href="#component-form/new/' + system.id + '">構成要素を追加</a>' +
    '<button class="button-link danger-button" type="button" data-delete-system="' + system.id + '" data-name="' + escapeHTML(system.name) +
    '">削除</button></div></div><p class="delete-message" role="alert" aria-live="polite"></p>' +
    (dataError ? '<p class="error-message" role="alert">' + escapeHTML(dataError) + '</p>' : '') +
    (rows.length ? table(["構成要素", "導入済み", '対象バージョン系列 ' + helpTip("cycle-table-help", "対象バージョン系列", cycleHelp),
      "対応期限", "予定数", "状況", ""], rows) :
      '<p class="empty-state">構成要素はまだありません。<a href="#component-form/new/' + system.id + '">構成要素を追加する</a></p>') +
    '</section><section class="panel"><div class="section-heading"><div><h2>作業予定カレンダー</h2><p class="muted">表示期間：' +
    dateLabel(cursor) + '～' + dateLabel(calendarEnd) + '。予定の重なりや近接は、作業の進め方を検討するための情報です。</p></div>' +
    '<div class="action-group"><button type="button" class="button-link" data-calendar-mode="day" aria-pressed="' +
    (calendarMode === "day") + '">日表示</button><button type="button" class="button-link" data-calendar-mode="week" aria-pressed="' +
    (calendarMode === "week") + '">週表示</button></div></div><div class="calendar-controls">' +
    '<button type="button" class="button-link" data-calendar-shift="-1" aria-label="前の期間">‹</button>' +
    '<button type="button" class="button-link" data-calendar-today="true">今日</button>' +
    '<button type="button" class="button-link" data-calendar-shift="1" aria-label="次の期間">›</button></div>' +
    calendar + '<p class="annual-legend">凡例：◆ 対応期限　仮予定　× 延期・中止　✓ 完了　停止予定</p></section>' +
    '<section class="panel"><h2>日程の確認ポイント</h2><p class="muted">同日作業や依存先の停止期間との重複は目立つ表示、7日以内の近接は控えめに案内します。予定をまとめるか分けるかは、状況に応じて担当者が判断します。</p>' +
    noticesPanel + '</section><section class="panel"><h2>システム間依存（このシステムが依存する先）</h2>' +
    (system.dependencies.length ? '<ul>' + system.dependencies.map(dep => '<li><a href="#system/' + dep.id + '">' + escapeHTML(dep.name) +
      '</a> <button type="button" data-remove-system-dependency="' + system.id + '" data-depends-on="' + dep.id + '">解除</button></li>').join("") +
      '</ul>' : '<p class="muted">依存先は登録されていません。</p>') +
    '<form class="dependency-form" data-kind="system" data-id="' + system.id + '"><label for="system-depends-on">依存先システム</label>' +
    '<select id="system-depends-on" name="dependsOnId" required><option value="">選択してください</option>' +
    systems.filter(candidate => candidate.id !== system.id).map(candidate => '<option value="' + candidate.id + '">' +
      escapeHTML(candidate.name) + '</option>').join("") + '</select><button class="button-link" type="submit">依存先を追加</button>' +
    '<p class="form-message muted" aria-live="polite"></p></form></section>' };
}function lifecycleNotice(item) {
  if (!item.product) return '<p class="muted">バージョン情報の参照対象は未選択です。手入力期限を利用できます。</p>';
  if (item.lifecycleError) return `<p class="error-message">最新のバージョン情報の取得に失敗：${escapeHTML(item.lifecycleError.replace(/[。.!]+$/, ""))}。${item.manualDeadline ? "表示中の期限は手入力値です。" : "対応期限は未設定です。"}</p>`;
  const lifecycle = item.lifecycle;
  const labels = { LIVE: "外部のバージョン情報DB（endoflife.date）から取得", CACHED: "24時間以内の保存データ", STALE: "古い保存データ（最新ではありません）", FIXED: "固定代替データ（最新ではありません）" };
  const reason = lifecycle.failureReason ? ` 最新のバージョン情報の取得に失敗：${escapeHTML(lifecycle.failureReason)}` : "";
  return `<p class="${lifecycle.state === "STALE" || lifecycle.state === "FIXED" ? "error-message" : "muted"}">${labels[lifecycle.state] || "取得状態未確認"}。${reason}${lifecycle.state === "FIXED" ? ` 確認日：${escapeHTML(lifecycle.checkedAt)}` : ""}</p>`;
}
function componentDetail(item) {
  const plans = item.plans.length ? table(["作業名", "予定期間", "状態", "停止予定", "実績", "操作"], item.plans.map(p => [escapeHTML(p.name), p.dates, p.state, p.stop, p.completedAt || "未完了", `<a href="#work-form/${item.id}/${p.id}">編集</a> <button type="button" data-delete-work="${p.id}">削除</button>`])) : '<p class="empty-state">作業予定はありません。</p>';
  const checklist = item.plan ? `<section class="panel"><h2>対応計画チェックリスト</h2><p class="muted">下記の項目にあたる作業予定が確定したらチェックすること</p><form id="checklist-form" data-component-id="${item.id}">${item.checklist.map((check, index) => `<label class="check-row"><input type="checkbox" name="${check.code}" ${check.completed ? "checked" : ""}> ${checklistNames[index]}</label>`).join("")}<p class="form-message" aria-live="polite"></p><button class="button-link" type="submit">チェックリストを保存</button></form></section>` : "";
  const cycleHelp = "ライフサイクル情報を確認する製品系列です。例：導入済み18.7の参照先は18系列です。";
  return { title: item.name, description: `所属：${escapeHTML(item.system.name)}`, crumbs: [{ text: "システム一覧", href: "#systems" }, { text: escapeHTML(item.system.name), href: `#system/${item.system.id}` }], content: `${note}<div class="section-heading"><h2>${escapeHTML(item.name)}</h2><div class="action-group"><a class="button-link" href="#component-form/${item.id}">編集</a><button class="button-link danger-button" type="button" data-delete-component="${item.id}" data-system-id="${item.system.id}" data-name="${escapeHTML(item.name)}">削除</button></div></div><p class="delete-message" role="alert" aria-live="polite"></p>
    <div class="detail-grid"><section class="panel"><div class="section-heading"><h2>バージョン情報</h2>${item.product ? `<button class="button-link" type="button" data-refresh-lifecycle="${escapeHTML(item.product)}">最新のバージョン情報を取得</button>` : ""}</div>${lifecycleNotice(item)}<p class="lifecycle-message" role="alert" aria-live="polite"></p><dl class="facts"><dt>参照対象</dt><dd>${escapeHTML(item.lifecycle?.label || item.product || "未設定")}${item.product ? `（${escapeHTML(item.product)}）` : ""}</dd><dt>情報取得元</dt><dd>${item.lifecycle ? `<a href="${escapeHTML(item.lifecycle.sourceUrl)}" target="_blank" rel="noopener noreferrer">endoflife.date</a>` : "未取得"}</dd><dt>情報取得日時</dt><dd>${escapeHTML(item.lifecycle?.fetchedAt || "未取得")}</dd><dt>導入済みバージョン</dt><dd>${escapeHTML(item.version || "未設定")}</dd><dt>対象バージョン系列 ${helpTip(`component-cycle-help-${item.id}`, "対象バージョン系列", cycleHelp)}</dt><dd>${escapeHTML(item.cycle || "未設定")}</dd><dt>EOL日</dt><dd>${escapeHTML(item.lifecycle ? item.lifecycle.eol || "未設定" : "未取得")}</dd><dt>サポート終了日</dt><dd>${escapeHTML(item.lifecycle ? item.lifecycle.supportEnd || "未設定" : "未取得")}</dd><dt>対応期限</dt><dd>${deadline(item)}</dd><dt>期限の根拠</dt><dd>${escapeHTML(item.deadlineBasis || "未設定")}${item.deadlineBasis === "手入力" ? `：${escapeHTML(item.source || "情報源未設定")}` : ""}</dd><dt>手入力の確認日</dt><dd>${escapeHTML(item.checkedAt || "未設定")}</dd></dl></section><section class="panel"><h2>対応状況</h2><p>${status(item.status)}</p><p class="muted">${statusGuidance(item.status)}</p><p class="muted">延期・中止の予定は集計対象外です。期限だけで完了にはなりません。</p></section></div>
    <section class="panel"><div class="section-heading"><h2>作業予定</h2>${item.plan ? `<div class="action-group"><a class="button-link" href="#work-form/${item.id}/new">作業予定を追加</a><button class="button-link danger-button" type="button" data-delete-plan="${item.id}">計画を削除</button></div>` : `<button class="button-link primary-button" type="button" data-create-plan="${item.id}">対応計画を作成</button>`}</div><p class="plan-message" role="alert" aria-live="polite"></p>${plans}</section>${checklist}
    <section class="panel"><h2>構成要素メモ</h2><p>${escapeHTML(item.memo || "メモは未登録です。")}</p><a class="button-link" href="#component-form/${item.id}">メモを編集</a></section>
    <section class="panel"><h2>構成要素間依存（この構成要素が依存する先）</h2>
      ${item.dependencies.length ? `<ul>${item.dependencies.map(dep => `<li><a href="#component/${dep.id}">${escapeHTML(dep.name)}</a> <button type="button" data-remove-component-dependency="${item.id}" data-depends-on="${dep.id}">解除</button></li>`).join("")}</ul>` : '<p class="muted">依存先は登録されていません。</p>'}
      <form class="dependency-form" data-kind="component" data-id="${item.id}"><label for="component-depends-on">同じシステム内の依存先</label><select id="component-depends-on" name="dependsOnId" required><option value="">選択してください</option>${item.system.components.filter(candidate => candidate.id !== item.id).map(candidate => `<option value="${candidate.id}">${escapeHTML(candidate.name)}</option>`).join("")}</select><button class="button-link" type="submit">依存先を追加</button><p class="form-message muted" aria-live="polite"></p></form></section>` };
}
function patchImpactPage() {
  const selectedSystemId = systems[0]?.id || "";
  const componentOptions = (systems.find(system => system.id === selectedSystemId)?.components || [])
    .map(component => `<option value="${component.id}">${escapeHTML(component.name)}</option>`).join("");
  const systemOptions = systems.map(system => `<option value="${system.id}" ${system.id === selectedSystemId ? "selected" : ""}>${escapeHTML(system.name)}</option>`).join("");
  return { title: "パッチ影響確認", description: "パッチ対象から依存元をたどり、影響先と既存予定を確認します。",
    crumbs: [], content: `${note}<section class="panel"><h2>パッチ対象</h2><p class="muted">影響確認は判断材料です。更新順序や計画変更は担当者が判断してください。</p>
      <div class="patch-impact-selectors"><label for="patch-impact-system">システム<select id="patch-impact-system">${systemOptions || '<option value="">システムがありません</option>'}</select></label>
      <label for="patch-impact-component">構成要素<select id="patch-impact-component"><option value="">選択してください</option>${componentOptions}</select></label></div>
      <button class="button-link primary-button" type="button" data-run-patch-impact ${systems.length ? "" : "disabled"}>影響を確認</button>
      <p class="patch-impact-message muted" role="status" aria-live="polite"></p></section><div id="patch-impact-result"></div>` };
}
function renderPatchImpact(result) {
  const systems = result.systems.length ? table(["影響を受けるシステム", "影響経路"], result.systems.map(system => [
    `<a href="#system/${system.systemId}">${escapeHTML(system.systemName)}</a>`, escapeHTML(system.path || `${system.distance}段階`)
  ])) : '<p class="empty-state">影響を受けるシステムはありません。</p>';
  const components = result.components.length ? table(["影響を受ける構成要素", "所属システム", "影響経路"], result.components.map(component => [
    `<a href="#component/${component.componentId}">${escapeHTML(component.componentName)}</a>`, escapeHTML(component.systemName), escapeHTML(component.path || `${component.distance}段階`)
  ])) : '<p class="empty-state">影響を受ける構成要素はありません。</p>';
  const workItems = result.workItems.length ? table(["システム", "構成要素", "作業", "予定期間", "状態", "停止予定"], result.workItems.map(work => [
    escapeHTML(work.systemName), escapeHTML(work.componentName), escapeHTML(work.workName),
    `${escapeHTML(work.startDate)}～${escapeHTML(work.endDate)}`, escapeHTML(workStates[work.status] || work.status),
    escapeHTML(downtimeStates[work.downtimeStatus] || work.downtimeStatus)
  ])) : '<p class="empty-state">影響先に登録済みの作業予定はありません。</p>';
  return `<p class="muted">パッチ対象：${escapeHTML(result.targetComponentName)}。更新順序や計画変更は自動決定されません。</p><h3>影響先システム</h3>${systems}<h3>影響先構成要素</h3>${components}<h3>影響先の既存予定</h3>${workItems}`;
}
function workForm(item, workId) {
  const work = item.plans.find(plan => String(plan.id) === workId);
  if (workId !== "new" && !work) return null;
  const selected = (value, actual) => value === actual ? "selected" : "";
  return { title: work ? "作業予定を編集" : "作業予定を追加", description: `${escapeHTML(item.name)}の作業予定を保存します。`,
    crumbs: [{ text: escapeHTML(item.name), href: `#component/${item.id}` }], content: `${note}<section class="panel form-panel"><form id="work-form" data-component-id="${item.id}" data-work-id="${work?.id || ""}">
      <label for="work-name">作業名</label><input id="work-name" name="name" required maxlength="200" value="${escapeHTML(work?.name || "")}">
      <label for="work-start">開始日</label><input id="work-start" name="startDate" type="date" required value="${work?.startDate || ""}">
      <label for="work-end">終了日</label><input id="work-end" name="endDate" type="date" required value="${work?.endDate || ""}">
      <label for="work-status">状態</label><select id="work-status" name="status">${Object.entries(workStates).map(([code, label]) => `<option value="${code}" ${selected(code, work?.status || "TENTATIVE")}>${label}</option>`).join("")}</select>
      <label for="work-downtime">停止予定</label><select id="work-downtime" name="downtimeStatus">${Object.entries(downtimeStates).map(([code, label]) => `<option value="${code}" ${selected(code, work?.downtimeStatus || "UNCONFIRMED")}>${label}</option>`).join("")}</select>
      <label for="work-completed">実績日（完了の場合のみ）</label><input id="work-completed" name="completedAt" type="date" value="${work?.completedAt || ""}">
      <p class="form-message" role="alert" aria-live="polite"></p><div class="action-group"><a class="button-link" href="#component/${item.id}">戻る</a><button class="button-link primary-button" type="submit">保存</button></div>
    </form></section>` };
}
function systemForm(system) {
  const editing = Boolean(system);
  return { title: editing ? "システム編集" : "システム登録", description: "システム情報はローカルPostgreSQLに保存されます。", crumbs: [{ text: "システム一覧", href: "#systems" }],
    content: `${note}<section class="panel form-panel"><form id="system-form" data-id="${editing ? system.id : ""}">
      <label for="system-name">システム名 <span aria-hidden="true">*</span></label><input id="system-name" name="name" required maxlength="200" value="${editing ? escapeHTML(system.name) : ""}" autocomplete="off">
      <label for="alert-months">未計画アラートの開始時期</label><div class="inline-field"><span>対応期限の</span><input id="alert-months" name="alertLeadMonths" type="number" min="0" step="1" value="${editing ? system.alertMonths : 12}" required><span>か月前から通知する</span></div>
      <p class="form-message muted" aria-live="polite"></p><div class="action-group"><a class="button-link" href="${editing ? `#system/${system.id}` : "#systems"}">キャンセル</a><button class="button-link primary-button" type="submit">${editing ? "保存" : "登録"}</button></div>
    </form></section>` };
}
function componentForm(system, component = null) {
  const editing = Boolean(component);
  const value = key => escapeHTML(component?.[key] || "");
  return { title: editing ? "構成要素編集" : "構成要素登録", description: `${escapeHTML(system.name)}に所属する構成要素の情報を保存します。`, crumbs: [{ text: "システム一覧", href: "#systems" }, { text: escapeHTML(system.name), href: `#system/${system.id}` }],
    content: `${note}<section class="panel form-panel"><form id="component-form" data-id="${editing ? component.id : ""}" data-system-id="${system.id}">
      <label>所属システム</label><p class="readonly-value">${escapeHTML(system.name)}</p>
      <label for="component-name">構成要素名 <span aria-hidden="true">*</span></label><input id="component-name" name="name" required maxlength="200" value="${value("name")}" autocomplete="off">
      <label for="component-memo">構成要素メモ（2,000文字以内）</label><textarea id="component-memo" name="memo" maxlength="2000" rows="5">${value("memo")}</textarea><p class="muted"><span id="memo-count">${(component?.memo || "").length}</span> / 2,000文字</p>
      <fieldset><legend>ライフサイクル情報（任意）</legend>
        <label for="product-search">バージョン情報の参照対象を検索</label><div class="inline-field"><input id="product-search" type="search" placeholder="例：PostgreSQL、Amazon Linux" autocomplete="off"><button class="button-link" id="search-product" type="button">検索</button></div>
        <p id="product-search-message" class="form-message" aria-live="polite"></p><div id="product-search-results"></div>
        <label for="product-slug">選択した参照対象の識別子</label><div class="inline-field"><input id="product-slug" name="productSlug" readonly value="${value("product")}"><button class="button-link" id="clear-product" type="button">選択を解除</button></div>
        <label for="installed-version">導入済みバージョン</label><input id="installed-version" name="installedVersion" maxlength="100" value="${value("version")}">
        <label for="release-cycle">対象バージョン系列</label><select id="release-cycle" name="releaseCycle"><option value="${value("cycle")}">${value("cycle") || "参照対象を選択してください"}</option></select>
        <label for="manual-deadline">手入力の対応期限</label><input id="manual-deadline" name="manualDeadline" type="date" value="${component?.manualDeadline || ""}">
        <label for="manual-source">情報源</label><input id="manual-source" name="manualSource" maxlength="500" value="${value("source")}">
        <label for="manual-checked-at">確認日</label><input id="manual-checked-at" name="manualCheckedAt" type="date" value="${component?.checkedAt || ""}">
      </fieldset>
      <p class="form-message muted" aria-live="polite"></p><div class="action-group"><a class="button-link" href="${editing ? `#component/${component.id}` : `#system/${system.id}`}">キャンセル</a><button class="button-link primary-button" type="submit">${editing ? "保存" : "登録"}</button></div>
    </form></section>` };
}
async function apiRequest(url, options = {}) {
  const headers = { "Content-Type": "application/json", ...options.headers };
  if (options.method && !["GET", "HEAD", "OPTIONS"].includes(options.method.toUpperCase())) {
    const csrfResponse = await fetch("/api/csrf");
    if (!csrfResponse.ok) throw new Error("安全確認トークンを取得できませんでした。ページを再読み込みしてください。");
    headers["X-XSRF-TOKEN"] = (await csrfResponse.json()).token;
  }
  const response = await fetch(url, { ...options, headers });
  const payload = response.status === 204 ? null : await response.json().catch(() => null);
  if (!response.ok) throw new Error(payload?.message || payload?.detail || (options.method ? "保存に失敗しました。入力内容を確認してください。" : "情報を取得できませんでした。"));
  return payload;
}
function attachFormHandlers() {
  document.querySelectorAll("[data-refresh-lifecycle]").forEach(button => button.addEventListener("click", async () => {
    const slug = button.dataset.refreshLifecycle;
    const message = document.querySelector(".lifecycle-message");
    button.disabled = true;
    message.textContent = "最新のバージョン情報を取得しています…";
    try {
      const detail = await apiRequest(`/api/lifecycle/products/${encodeURIComponent(slug)}/refresh`, { method: "POST" });
      await loadSystems(new Map([[slug, detail]]));
      render();
    } catch (error) { message.textContent = error.message; button.disabled = false; }
  }));
  document.querySelectorAll("[data-create-plan]").forEach(button => button.addEventListener("click", async () => {
    try { await apiRequest(`/api/components/${button.dataset.createPlan}/plan`, { method: "POST" }); await loadSystems(); render(); }
    catch (error) { document.querySelector(".plan-message").textContent = error.message; }
  }));
  document.querySelectorAll("[data-delete-plan]").forEach(button => button.addEventListener("click", async () => {
    if (!confirm("対応計画とチェックリストを削除します。元に戻せません。よろしいですか？")) return;
    try { await apiRequest(`/api/components/${button.dataset.deletePlan}/plan`, { method: "DELETE" }); await loadSystems(); render(); }
    catch (error) { document.querySelector(".plan-message").textContent = error.message; }
  }));
  document.querySelectorAll("[data-delete-work]").forEach(button => button.addEventListener("click", async () => {
    if (!confirm("この作業予定を削除します。元に戻せません。よろしいですか？")) return;
    try { await apiRequest(`/api/work-items/${button.dataset.deleteWork}`, { method: "DELETE" }); await loadSystems(); render(); }
    catch (error) { document.querySelector(".plan-message").textContent = error.message; }
  }));
  const checklistForm = document.getElementById("checklist-form");
  if (checklistForm) {
    checklistForm.addEventListener("change", () => { checklistDirty = true; });
    checklistForm.addEventListener("submit", async event => {
      event.preventDefault();
      const body = Object.fromEntries(checkCodes.map(code => [code, checklistForm.elements[code].checked]));
      try { await apiRequest(`/api/components/${checklistForm.dataset.componentId}/plan/checklist`, { method: "PUT", body: JSON.stringify(body) }); checklistDirty = false; await loadSystems(); render(); }
      catch (error) { checklistForm.querySelector(".form-message").textContent = error.message; }
    });
  }
  const workFormElement = document.getElementById("work-form");
  if (workFormElement) workFormElement.addEventListener("submit", async event => {
    event.preventDefault();
    const data = new FormData(workFormElement);
    const body = Object.fromEntries(["name", "startDate", "endDate", "status", "downtimeStatus", "completedAt"].map(key => [key, data.get(key) || null]));
    try {
      const id = workFormElement.dataset.workId;
      await apiRequest(id ? `/api/work-items/${id}` : `/api/components/${workFormElement.dataset.componentId}/plan/work-items`, { method: id ? "PUT" : "POST", body: JSON.stringify(body) });
      await loadSystems(); location.hash = `#component/${workFormElement.dataset.componentId}`;
    } catch (error) { workFormElement.querySelector(".form-message").textContent = error.message; }
  });
  document.querySelectorAll("[data-delete-system]").forEach(button => button.addEventListener("click", async () => {
    const { deleteSystem: id, name } = button.dataset;
    if (!window.confirm(`システム「${name}」を削除します。削除すると元に戻せません。よろしいですか？`)) return;
    button.disabled = true;
    const message = document.querySelector(".delete-message");
    try {
      await apiRequest(`/api/systems/${id}`, { method: "DELETE" });
      await loadSystems();
      location.hash = "#systems";
    } catch (error) {
      message.textContent = error.message;
      message.className = "delete-message error-message";
      button.disabled = false;
    }
  }));
  document.querySelectorAll("[data-delete-component]").forEach(button => button.addEventListener("click", async () => {
    const { deleteComponent: id, systemId, name } = button.dataset;
    if (!window.confirm(`構成要素「${name}」を削除します。削除すると元に戻せません。よろしいですか？`)) return;
    button.disabled = true;
    const message = document.querySelector(".delete-message");
    try {
      await apiRequest(`/api/components/${id}`, { method: "DELETE" });
      await loadSystems();
      location.hash = `#system/${systemId}`;
    } catch (error) {
      message.textContent = error.message;
      message.className = "delete-message error-message";
      button.disabled = false;
    }
  }));
  const systemFormElement = document.getElementById("system-form");
  if (systemFormElement) systemFormElement.addEventListener("submit", async event => {
    event.preventDefault();
    const form = event.currentTarget;
    const message = form.querySelector(".form-message");
    const button = form.querySelector("button[type=submit]");
    button.disabled = true;
    message.textContent = "保存しています…";
    const formData = new FormData(form);
    const body = { name: formData.get("name"), alertLeadMonths: Number(formData.get("alertLeadMonths")) };
    try {
      const id = form.dataset.id;
      const saved = await apiRequest(id ? `/api/systems/${id}` : "/api/systems", { method: id ? "PUT" : "POST", body: JSON.stringify(body) });
      await loadSystems();
      location.hash = `#system/${saved.id}`;
    } catch (error) {
      message.textContent = error.message;
      button.disabled = false;
      message.className = "form-message error-message";
    }
  });
  const componentFormElement = document.getElementById("component-form");
  const productSearch = document.getElementById("product-search");
  if (productSearch) {
    const slugInput = document.getElementById("product-slug");
    const cycleSelect = document.getElementById("release-cycle");
    const message = document.getElementById("product-search-message");
    const results = document.getElementById("product-search-results");
    const showCycles = async (slug, selectedCycle = "") => {
      message.textContent = "系列を読み込んでいます…";
      try {
        const detail = await apiRequest(`/api/lifecycle/products/${encodeURIComponent(slug)}`);
        slugInput.value = detail.slug;
        cycleSelect.innerHTML = `<option value="">系列を選択してください</option>${detail.cycles.map(cycle => `<option value="${escapeHTML(cycle.name)}" ${cycle.name === selectedCycle ? "selected" : ""}>${escapeHTML(cycle.name)}（EOL ${escapeHTML(cycle.eol || "未設定")}／サポート終了 ${escapeHTML(cycle.supportEnd || "未設定")}）</option>`).join("")}`;
        const state = { LIVE: "外部のバージョン情報DBから取得", CACHED: "保存データ", STALE: "古い保存データ", FIXED: "固定代替データ" }[detail.state] || "取得状態未確認";
        message.textContent = `${detail.label}の系列を選択してください。${state}・取得元：endoflife.date${detail.checkedAt ? `・確認日：${detail.checkedAt}` : ""}`;
      } catch (error) { message.textContent = error.message; }
    };
    document.getElementById("search-product").addEventListener("click", async () => {
      const query = productSearch.value.trim();
      if (query.length < 2) { message.textContent = "2文字以上で検索してください。"; return; }
      message.textContent = "バージョン情報の参照対象を検索しています…";
      try {
        const matches = await apiRequest(`/api/lifecycle/products?q=${encodeURIComponent(query)}`);
        results.innerHTML = matches.length ? matches.map(product => `<button class="button-link product-result" type="button" data-product-slug="${escapeHTML(product.slug)}">${escapeHTML(product.label)}（${escapeHTML(product.slug)}）</button>`).join("") : '<p class="muted">該当する参照対象はありません。必要なら手入力期限を使ってください。</p>';
        message.textContent = `${matches.length}件表示`;
      } catch (error) { message.textContent = error.message; }
    });
    results.addEventListener("click", event => { const button = event.target.closest("[data-product-slug]"); if (button) showCycles(button.dataset.productSlug); });
    document.getElementById("clear-product").addEventListener("click", () => {
      slugInput.value = ""; cycleSelect.innerHTML = '<option value="">参照対象を選択してください</option>';
      message.textContent = "バージョン情報の参照対象の選択を解除しました。";
    });
    if (slugInput.value) showCycles(slugInput.value, cycleSelect.value);
  }
  if (componentFormElement) componentFormElement.addEventListener("submit", async event => {
    event.preventDefault();
    const form = event.currentTarget;
    const message = form.querySelector(".form-message");
    const button = form.querySelector("button[type=submit]");
    button.disabled = true;
    message.textContent = "保存しています…";
    const formData = new FormData(form);
    const body = Object.fromEntries(["name", "productSlug", "releaseCycle", "installedVersion", "manualDeadline", "manualSource", "manualCheckedAt", "memo"].map(key => [key, formData.get(key) || null]));
    try {
      const id = form.dataset.id;
      const saved = await apiRequest(id ? `/api/components/${id}` : `/api/systems/${form.dataset.systemId}/components`, { method: id ? "PUT" : "POST", body: JSON.stringify(body) });
      await loadSystems();
      location.hash = `#component/${saved.id}`;
    } catch (error) {
      message.textContent = error.message;
      button.disabled = false;
      message.className = "form-message error-message";
    }
  });
  document.querySelectorAll(".dependency-form").forEach(form => form.addEventListener("submit", async event => {
    event.preventDefault();
    const message = form.querySelector(".form-message");
    const kind = form.dataset.kind;
    const payload = { dependsOnId: Number(new FormData(form).get("dependsOnId")) };
    try {
      await apiRequest(`/api/${kind === "system" ? "systems" : "components"}/${form.dataset.id}/dependencies`, { method: "POST", body: JSON.stringify(payload) });
      await loadSystems();
      location.hash = kind === "system" ? `#system/${form.dataset.id}` : `#component/${form.dataset.id}`;
      render();
    } catch (error) { message.textContent = error.message; message.className = "form-message error-message"; }
  }));
  document.querySelectorAll("[data-remove-system-dependency], [data-remove-component-dependency]").forEach(button => button.addEventListener("click", async () => {
    const system = button.dataset.removeSystemDependency;
    const component = button.dataset.removeComponentDependency;
    const kind = system ? "systems" : "components";
    const id = system || component;
    try {
      await apiRequest(`/api/${kind}/${id}/dependencies/${button.dataset.dependsOn}`, { method: "DELETE" });
      await loadSystems();
      render();
    } catch (error) { const message = document.querySelector(".delete-message"); if (message) { message.textContent = error.message; message.className = "delete-message error-message"; } }
  }));
  const memo = document.getElementById("component-memo");
  if (memo) memo.addEventListener("input", () => { document.getElementById("memo-count").textContent = memo.value.length; });
}
const annualFilters = { system: "all", status: "all" };
function currentFiscalYear() {
  const today = new Date();
  return today.getFullYear() - (today.getMonth() < 3 ? 1 : 0);
}
function fiscalMonth(year, index) {
  return { year: index < 9 ? year : year + 1, month: index < 9 ? index + 4 : index - 8 };
}
function hasAnnualDeadline(item, start, end) {
  return item.deadline && item.deadline >= start && item.deadline <= end;
}
function hasAnnualWork(item, start, end) {
  return item.plans.some(plan => !["延期", "中止"].includes(plan.state) && plan.start <= end && plan.end >= start);
}
function annualCalendarRows(item, year) {
  const makeCells = (plan) => Array.from({ length: 12 }, (_, index) => {
    const part = fiscalMonth(year, index);
    const month = `${part.year}/${String(part.month).padStart(2, "0")}`;
    if (!plan) return item.deadline?.startsWith(month) ? '<span class="annual-deadline" title="対応期限">◆</span>' : "";
    const first = `${month}/01`;
    const last = `${month}/${String(new Date(part.year, part.month, 0).getDate()).padStart(2, "0")}`;
    if (plan.start <= last && plan.end >= first) {
      const style = plan.state === "仮" ? "tentative" : plan.state === "完了" ? "completed" : "confirmed";
      const mark = plan.state === "仮" ? "┄" : plan.state === "完了" ? "✓" : "━";
      return `<span class="annual-plan ${style}" title="${escapeHTML(plan.name)}：${escapeHTML(plan.dates)}・${escapeHTML(plan.state)}・停止予定${escapeHTML(plan.stop)}">${mark}${plan.stop === "あり" ? " ■" : ""}</span>`;
    }
    return "";
  });
  const label = `${item.system.name}／${item.name}`;
  const rows = [[itemLink(item, escapeHTML(label)), ...makeCells(null)]];
  for (const plan of item.plans) {
    if (!["延期", "中止"].includes(plan.state) && plan.start <= `${year + 1}/03/31` && plan.end >= `${year}/04/01`) rows.push([`<span class="annual-row-note">${escapeHTML(plan.name)}</span>`, ...makeCells(plan)]);
  }
  return rows;
}
function annualPage(yearValue, modeValue) {
  const current = currentFiscalYear();
  const parsed = Number(yearValue);
  const year = Number.isInteger(parsed) && parsed >= 2000 && parsed <= 2100 ? parsed : current;
  const mode = modeValue === "list" ? "list" : "schedule";
  const start = `${year}/04/01`, end = `${year + 1}/03/31`;
  const inYear = items.filter(item => hasAnnualDeadline(item, start, end) || hasAnnualWork(item, start, end));
  const selected = inYear.filter(item =>
    (annualFilters.system === "all" || item.system.id === annualFilters.system) &&
    (annualFilters.status === "all" || item.status === annualFilters.status));
  const systemOptions = systems.map(system => `<option value="${system.id}" ${annualFilters.system === system.id ? "selected" : ""}>${escapeHTML(system.name)}</option>`).join("");
  const statusOptions = ["未計画", "計画中", "対応中", "完了"].map(value => `<option value="${value}" ${annualFilters.status === value ? "selected" : ""}>${value}</option>`).join("");
  const months = Array.from({ length: 12 }, (_, index) => `${fiscalMonth(year, index).month}月`);
  const schedule = selected.length ? table(["システム／構成要素", ...months], selected.flatMap(item => annualCalendarRows(item, year))) : '<p class="empty-state">選択した年度・条件に該当する構成要素はありません。年度や絞り込みを変更してください。</p>';
  const list = selected.length ? table(["システム", "構成要素", "対応期限", "作業予定", "状況", ""], selected.map(item => [
    `<a href="#system/${item.system.id}">${escapeHTML(item.system.name)}</a>`, escapeHTML(item.name), deadline(item),
    item.plans.length ? item.plans.map(plan => `${escapeHTML(plan.name)}（${escapeHTML(plan.dates)}・${escapeHTML(plan.state)}）`).join("<br>") : "未設定",
    status(item.status), itemLink(item)
  ])) : '<p class="empty-state">選択した年度・条件に該当する構成要素はありません。年度や絞り込みを変更してください。</p>';
  return { title: "年度別対応一覧", description: `対象期間：${start} ～ ${end}`, crumbs: [], content: `${note}
    <section class="panel annual-schedule"><div class="annual-heading"><a class="button-link" href="#annual/${year - 1}/${mode}">‹ 前年度</a><h2>${year}年度</h2><a class="button-link" href="#annual/${year + 1}/${mode}">次年度 ›</a></div>
    <div class="annual-controls"><div class="view-tabs"><a href="#annual/${year}/schedule" ${mode === "schedule" ? 'aria-current="page"' : ""}>月間スケジュール</a><a href="#annual/${year}/list" ${mode === "list" ? 'aria-current="page"' : ""}>一覧</a></div>
    <label>システム <select id="annual-system"><option value="all">すべてのシステム</option>${systemOptions}</select></label>
    <label>状況 <select id="annual-status"><option value="all">すべての状況</option>${statusOptions}</select></label></div>
    <p class="muted">対応期限または有効な作業予定がこの年度にある構成要素：${selected.length}件。過年度の期限超過は、対象年度に作業予定がなければダッシュボードで確認します。</p>
    ${mode === "schedule" ? `<p class="static-label">月間スケジュールは実際の対応期限と作業予定を月単位で表示します。日単位の位置や期間内の日付までは示しません。</p>${schedule}<p class="annual-legend">凡例：<span class="annual-deadline">◆</span> 対応期限　<span class="annual-plan confirmed">━</span> 確定作業　<span class="annual-plan tentative">┄</span> 仮予定　<span class="annual-plan completed">✓</span> 完了作業　■ 停止予定あり</p>` : list}
    </section>` };
}
function resolveView() {
  const [route, id, mode] = location.hash.slice(1).split("/");
  if (route === "systems") return systemList();
  if (route === "patch-impact") return patchImpactPage();
  if (route === "annual") return annualPage(id, mode);
  if (route === "system") { const system = systems.find(s => s.id === id); if (system) return systemDetail(system); }
  if (route === "component") { const item = items.find(i => i.id === id); if (item) return componentDetail(item); }
  if (route === "work-form") { const item = items.find(i => i.id === id); if (item) return workForm(item, mode) || { title: "対象が見つかりません", description: "", crumbs: [], content: "" }; }
  if (route === "system-form") {
    const system = systems.find(s => s.id === id);
    if (id === "new") return systemForm(null);
    if (system) return systemForm(system);
  }
  if (route === "component-form") {
    if (id === "new") {
      const system = systems.find(s => s.id === mode);
      if (system) return componentForm(system);
    } else {
      const item = items.find(i => i.id === id);
      if (item) return componentForm(item.system, item);
    }
  }
  if (route === "system" || route === "component" || route === "system-form" || route === "component-form" || route === "work-form")
    return { title: "対象が見つかりません", description: "一覧に戻って内容を確認してください。", crumbs: [], content: '<section class="panel"><p class="empty-state">指定されたデータは存在しないか、読み込みに失敗しました。</p><a class="button-link" href="#systems">システム一覧へ戻る</a></section>' };
  return dashboard();
}
function render() {
  const view = resolveView();
  document.title = `${view.title} | 対応計画支援`;
  document.getElementById("page-title").textContent = view.title;
  document.getElementById("page-description").textContent = view.description;
  document.getElementById("breadcrumb-current").textContent = view.title;
  document.getElementById("breadcrumb-links").innerHTML = view.crumbs.map(part => `<a href="${part.href}">${escapeHTML(part.text)}</a><span aria-hidden="true">/</span>`).join("");
  document.getElementById("view-content").innerHTML = view.content;
  const route = location.hash.slice(1).split("/")[0];
  const selected = ["system", "component", "system-form", "component-form", "work-form"].includes(route) ? "systems" : route === "dashboard-attention" ? "dashboard" : route || "dashboard";
  document.querySelectorAll("[data-view]").forEach(link => { if (link.dataset.view === selected) link.setAttribute("aria-current", "page"); else link.removeAttribute("aria-current"); });
  if (route === "systems") { renderSystemResults(); document.getElementById("system-search").addEventListener("input", event => renderSystemResults(event.target.value)); }
  if (["system", "component", "system-form", "component-form", "work-form"].includes(route)) attachFormHandlers();
  if (route === "patch-impact") {
    const systemSelect = document.getElementById("patch-impact-system");
    const componentSelect = document.getElementById("patch-impact-component");
    systemSelect.addEventListener("change", () => {
      const selectedSystem = systems.find(system => system.id === systemSelect.value);
      componentSelect.innerHTML = (selectedSystem?.components || []).map(component =>
        `<option value="${component.id}">${escapeHTML(component.name)}</option>`).join("");
    });
    document.querySelector("[data-run-patch-impact]").addEventListener("click", async event => {
    const button = event.currentTarget;
    const message = document.querySelector(".patch-impact-message");
    if (!componentSelect.value) { message.textContent = "パッチ対象の構成要素を選択してください。"; return; }
    button.disabled = true;
    message.textContent = "依存関係と既存予定を確認しています…";
    try {
      const result = await apiRequest(`/api/components/${componentSelect.value}/patch-impact`);
      document.getElementById("patch-impact-result").innerHTML = renderPatchImpact(result);
      message.textContent = "影響確認が完了しました。";
    } catch (error) {
      message.textContent = error.message;
    } finally {
      button.disabled = false;
    }
    });
  }
  if (route === "system") {
    document.querySelectorAll("[data-calendar-mode]").forEach(button => button.addEventListener("click", () => { calendarMode = button.dataset.calendarMode; render(); }));
    document.querySelectorAll("[data-calendar-shift]").forEach(button => button.addEventListener("click", () => {
      const next = new Date(calendarCursor + "T00:00:00");
      next.setDate(next.getDate() + Number(button.dataset.calendarShift) * (calendarMode === "week" ? 7 : 1));
      calendarCursor = next.toLocaleDateString("sv-SE");
      render();
    }));
    document.querySelector("[data-calendar-today]").addEventListener("click", () => { calendarCursor = new Date().toLocaleDateString("sv-SE"); render(); });
  }
  if (route === "annual") {
    document.getElementById("annual-system").addEventListener("change", event => { annualFilters.system = event.target.value; render(); });
    document.getElementById("annual-status").addEventListener("change", event => { annualFilters.status = event.target.value; render(); });
  }
  if (location.hash === "#dashboard-attention") document.getElementById("dashboard-attention")?.scrollIntoView();
}
addEventListener("hashchange", () => {
  if (restoringHash) { restoringHash = false; return; }
  if (checklistDirty && !confirm("チェックリストが未保存です。移動しますか？")) {
    restoringHash = true;
    location.hash = previousHash;
    return;
  }
  checklistDirty = false;
  previousHash = location.hash;
  render();
});
addEventListener("beforeunload", event => { if (checklistDirty) { event.preventDefault(); event.returnValue = ""; } });
loadSystems().then(render);
