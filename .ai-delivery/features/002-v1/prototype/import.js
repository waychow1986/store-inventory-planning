/* 参数导入页：上传 → 整体校验 → 影响预览 → 确认生效 */
renderChrome('import.html');
var ITEMS = buildItems();
var FILE = '参数调整_1220b.xlsx';

var RECENT = [
  ['2026-12-20 14:10', '参数调整_1220a.xlsx', '<span class="tag green">成功</span> 12 行 → v40', USERS.me],
  ['2026-12-20 13:52', '参数调整_1220a.xlsx', '<span class="tag gray">未确认，未生效</span>', USERS.me, '看完影响预览后没有确认就离开了页面，视为取消'],
  ['2026-12-19 16:48', '参数调整_1219.xlsx', '<span class="tag green">成功</span> 120 行 → v37', USERS.me],
  ['2026-12-19 16:41', '参数调整_1219.xlsx', '<span class="tag red">未生效</span> 3 行有错', USERS.me],
  ['2026-12-15 10:05', '新品参数.csv', '<span class="tag green">成功</span> 30 行 → v29', USERS.other]
];
function renderRecent() {
  $('recent').innerHTML = RECENT.map(function (r) { return '<tr><td>' + r[0] + '<div class="small muted">' + r[3] + '</div></td><td style="white-space:normal">' + r[1] + '</td><td style="white-space:normal">' + r[2] + (r[4] ? '<div class="small muted">' + r[4] + '</div>' : '') + '</td></tr>'; }).join('');
}
renderRecent();

/* ---------- 文件内容（写死）：128 行，2 行新建、103 行修改、23 行与现值相同 ---------- */
var ROWS = (function () {
  var rows = [], line = 2;
  ITEMS.forEach(function (it) {
    if (!it.hasParam) {
      if (it.key === 'S003-P017' || it.key === 'S005-P022') rows.push({ line: line++, it: it, np: [7, 7, 12], kind: 'new' });
      return;
    }
    var r = rnd(+it.key.slice(1, 4) + 40, +it.key.slice(-3) + 3);
    if (r < 0.355) rows.push({ line: line++, it: it, np: [Math.min(60, it.safety + 2), it.cycle, it.moq], kind: 'mod' });
    else if (r < 0.43) rows.push({ line: line++, it: it, np: [it.safety, it.cycle, it.moq], kind: 'same' });
  });
  return rows;
})();
/* 把数量凑成与说明一致：103 修改、23 相同 */
(function () {
  var mod = ROWS.filter(function (r) { return r.kind === 'mod'; }), same = ROWS.filter(function (r) { return r.kind === 'same'; });
  while (mod.length > 103) { var x = mod.pop(); x.kind = 'same'; x.np = [x.it.safety, x.it.cycle, x.it.moq]; same.push(x); }
  while (same.length > 23) { var y = same.pop(); ROWS.splice(ROWS.indexOf(y), 1); }
  ROWS.forEach(function (r, i) { r.line = i + 2; });
})();
var CHANGED = ROWS.filter(function (r) { return r.kind !== 'same'; });
CHANGED.forEach(function (r) {
  var bp = r.kind === 'new' ? null : batchParams(r.it);
  r.before = bp ? calcWith(r.it, bp).rep : null;
  r.after = calcWith(r.it, r.np).rep;
  r.status = r.kind === 'new' ? null : sugStatus(r.it);
});
var CNT = {
  rows: ROWS.length, mod: CHANGED.filter(function (r) { return r.kind === 'mod'; }).length, newc: CHANGED.filter(function (r) { return r.kind === 'new'; }).length,
  same: ROWS.length - CHANGED.length,
  diff: CHANGED.filter(function (r) { return r.before !== r.after; }).length,
  review: CHANGED.filter(function (r) { return r.status === '已确认'; }).length,
  sumB: CHANGED.reduce(function (s, r) { return s + (r.before || 0); }, 0), sumA: CHANGED.reduce(function (s, r) { return s + r.after; }, 0)
};

function steps(st) {
  var s = [['1 上传文件', ''], ['2 整体校验', ''], ['3 查看影响', ''], ['4 确认生效', '']];
  var map = { picked: [ 'on' ], validating: ['done', 'on'], preview: ['done', 'done', 'on'], conflict: ['done', 'done', 'bad'], success: ['done', 'done', 'done', 'done'],
    cancelled: ['done', 'done', 'bad'], errors: ['done', 'bad'], nochange: ['done', 'done'] };
  (map[st] || ['on']).forEach(function (c, i) { s[i][1] = c; });
  $('steps').innerHTML = s.map(function (x) { return '<span class="st ' + x[1] + '">' + x[0] + '</span>'; }).join('<span class="muted">›</span>');
}
function fileCard(name, info) { return '<div class="filecard"><div class="ico" style="background:' + (/\.csv$/.test(name) ? '#2563eb' : '#1e7b34') + '">' + (name.split('.').pop().toUpperCase().slice(0, 4)) + '</div><div><div>' + esc(name) + '</div><div class="small muted">' + info + '</div></div></div>'; }
var NOCHANGE = '所有参数保持导入前不变，没有产生新的参数版本，也没有新增修改历史。';
function wide(on) { document.querySelector('.two-col').style.gridTemplateColumns = on ? '1fr' : ''; document.querySelector('.two-col').children[1].style.display = on ? 'none' : ''; }

/* ---------- 影响预览 ---------- */
var pv = { page: 1, store: '', onlyDiff: false };
function previewHtml() {
  var h = '<div class="card"><div class="alert warn"><b>校验全部通过，参数还没有生效。</b>请查看这次导入的影响，确认后才一次生效；取消则什么都不改。离开本页视为取消。 ' +
    tbd('R12', '影响预览出现后离开或关闭页面时，浏览器先询问“离开将放弃本次导入，参数不会生效”；确认离开后按取消处理') + ' <button class="btn sm" id="pvLeave" style="border-style:dashed;border-color:#b49b4a;background:#fffdf5;color:#6b5a1e" title="原型演示：模拟计划员离开本页">演示：离开本页</button></div>' +
    fileCard(FILE, CNT.rows + ' 行数据 · 2026-12-20 15:31 上传 · 张敏');
  h += '<div class="stats" style="margin:16px 0 4px"><div class="s"><div class="k">文件行数</div><div class="v">' + CNT.rows + '</div></div>' +
    '<div class="s"><div class="k">修改参数</div><div class="v">' + CNT.mod + '</div></div>' +
    '<div class="s"><div class="k">新建参数</div><div class="v">' + CNT.newc + '</div><div class="small muted">原来缺少参数</div></div>' +
    '<div class="s"><div class="k">与现值相同</div><div class="v">' + CNT.same + '</div><div class="small muted">不列出，不记历史</div></div></div></div>';

  h += '<div class="card"><h2>对补货建议的影响</h2>';
  if (CTX === 'nobatch') {
    h += '<div class="alert info">还没有已完成的计算批次，无法估算建议变化。你仍可以确认导入。</div>';
  } else {
    h += '<div class="kv" style="grid-template-columns:150px 1fr"><div class="k">对比批次</div><div><b>' + LATEST.id + '</b>（最近一次成功的批次 · 参数版本 v' + LATEST.ver + ' · 计算日期 ' + LATEST_CALC_DATE + '）</div></div>';
    h += '<div class="stats" style="margin-bottom:10px"><div class="s"><div class="k">该批中会变化的建议</div><div class="v">' + CNT.diff + ' 条</div><div class="small muted">其中新增参与计算 ' + CNT.newc + ' 条</div></div>' +
      '<div class="s"><div class="k">数量不变</div><div class="v">' + (CHANGED.length - CNT.diff) + ' 条</div></div>' +
      '<div class="s"><div class="k">建议补货量合计</div><div class="v">' + CNT.sumB + ' → ' + CNT.sumA + '</div><div class="small">' + diffHtml(CNT.sumA - CNT.sumB) + ' <span class="muted">只含本次涉及的门店商品</span></div></div>' +
      '<div class="s"><div class="k">其中已确认的建议</div><div class="v">' + CNT.review + ' 条</div><div class="small muted">导入后显示“参数已变，建议复核”</div></div></div>';
    h += '<div class="calc" style="margin-bottom:12px">“改后”是估算：沿用批次 ' + LATEST.id + ' 的计算日期、该批记下的当前库存和对应日期的需求预测，只把参数换成新值，按现有公式计算。不写入任何批次。</div>';
  }
  var stores = {}, prods = {};
  CHANGED.forEach(function (r) { stores[r.it.store] = (stores[r.it.store] || 0) + 1; prods[r.it.prod] = (prods[r.it.prod] || 0) + 1; });
  h += '<div class="sec"><h3>涉及的门店（' + Object.keys(stores).length + ' 个）</h3><div class="chips">' + Object.keys(stores).sort().map(function (k) { return '<span class="chip">' + k + ' ' + storeName(k) + ' · ' + stores[k] + '</span>'; }).join('') + '</div></div>';
  h += '<div class="sec"><h3>涉及的商品（' + Object.keys(prods).length + ' 个）</h3><div class="chips">' + Object.keys(prods).sort().map(function (k) { return '<span class="chip">' + k + ' ' + prodName(k) + ' · ' + prods[k] + '</span>'; }).join('') + '</div></div>';

  h += '<div class="filters" style="margin:14px 0 8px"><b style="margin-right:8px">逐个门店商品（只含与现值不同的 ' + CHANGED.length + ' 个）</b><label>门店</label><select id="pvStore">' + storeOptions() + '</select>' +
    (CTX === 'nobatch' ? '' : '<label><input type="checkbox" id="pvDiff"' + (pv.onlyDiff ? ' checked' : '') + '> 只看建议数量会变化的</label>') +
    tbd('R6', '预览明细按门店编码、商品编码升序，每页 50 条，可按门店筛选、只看建议数量会变化的') + '</div>';
  h += '<div class="table-wrap"><table class="grid"><thead><tr><th class="num">行号</th><th>门店</th><th>商品</th><th>参数 现值 → 新值<div class="small muted">安全天数 / 补货周期 / 起订量</div></th>' +
    (CTX === 'nobatch' ? '' : '<th class="num">建议补货量 改前</th><th class="num">改后<span class="est">估算</span></th><th class="num">差值</th><th>该批建议状态</th>') + '</tr></thead><tbody id="pvTb"></tbody></table></div><div class="pager" id="pvPg"></div></div>';

  h += timingHtml('preview');
  h += '<div class="card" style="display:flex;justify-content:flex-end;gap:8px;align-items:center"><span class="small muted" style="flex:1">确认后：生成一个新的参数版本，' + CHANGED.length + ' 个门店商品的修改历史各新增一条（来源为本文件名与行号）。</span>' +
    '<button class="btn" id="pvCancel">取消导入</button><button class="btn primary" id="pvOk">确认导入</button></div>';
  return h;
}
function renderPvTable() {
  var rows = CHANGED.filter(function (r) { return (!pv.store || r.it.store === pv.store) && (!pv.onlyDiff || r.before !== r.after); });
  var size = 50;
  $('pvTb').innerHTML = rows.length ? rows.slice((pv.page - 1) * size, pv.page * size).map(function (r) {
    var cur = r.kind === 'new' ? null : [r.it.safety, r.it.cycle, r.it.moq];
    var t = '<tr><td class="num">' + r.line + '</td><td>' + r.it.store + ' ' + r.it.storeName + '</td><td>' + r.it.prod + ' ' + r.it.prodName + '</td><td>' + pStr(cur) + ' → <b>' + pStr(r.np) + '</b>' + (r.kind === 'new' ? ' <span class="tag blue">新建</span>' : '') + '</td>';
    if (CTX !== 'nobatch') t += '<td class="num">' + (r.before == null ? '<span class="muted">该批未参与计算</span>' : r.before) + '</td><td class="num"><b>' + r.after + '</b></td><td class="num">' + diffHtml(r.before == null ? null : r.after - r.before) + '</td>' +
      '<td>' + (r.status ? '<span class="tag ' + (r.status === '已确认' ? 'green' : r.status === '已调整' ? 'orange' : 'gray') + '">' + r.status + '</span>' : '<span class="muted">—</span>') + '</td>';
    return t + '</tr>';
  }).join('') : '<tr><td colspan="8"><div class="empty">该门店没有符合条件的门店商品</div></td></tr>';
  $('pvPg').innerHTML = pager(rows.length, pv.page, size, function (p) { pv.page = p; renderPvTable(); });
}
function bindPreview() {
  $('pvStore').value = pv.store;
  $('pvStore').onchange = function () { pv.store = this.value; pv.page = 1; renderPvTable(); };
  if ($('pvDiff')) $('pvDiff').onchange = function () { pv.onlyDiff = this.checked; pv.page = 1; renderPvTable(); };
  renderPvTable();
  $('pvLeave').onclick = openLeave;
  $('pvCancel').onclick = function () { location.href = 'import.html?state=cancelled' + (CTX ? '&ctx=' + CTX : ''); };
  $('pvOk').onclick = function () { location.href = 'import.html?state=' + (qs('conflict') ? 'conflict' : 'success') + (CTX ? '&ctx=' + CTX : ''); };
}

/* ---------- 各状态 ---------- */
var ERRS = [
  [3, 'S002', 'P031', '商品编码', '商品不存在'],
  [7, 'S004', 'P010', '安全库存天数', '需在 0～60 之间，当前为 75'],
  [18, 'S006', 'P012', '补货周期', '需在 1～30 之间，当前为 0'],
  [25, 'S001', 'P004', '门店编码 + 商品编码', '同一门店商品在文件中重复出现（第 25、61 行）'],
  [61, 'S001', 'P004', '门店编码 + 商品编码', '同一门店商品在文件中重复出现（第 25、61 行）']
];
function show(st) {
  steps(st);
  var r = '';
  wide(st === 'preview' || st === 'conflict' || st === 'success');
  if (st === 'validating') {
    r = '<div class="card">' + fileCard(FILE, CNT.rows + ' 行数据') + '<div style="margin-top:14px"><span class="spin"></span>正在整体校验并估算影响，请稍候……参数不会有任何变化。</div></div>';
  } else if (st === 'preview') {
    r = previewHtml();
  } else if (st === 'conflict') {
    r = '<div class="card"><div class="alert error"><b>参数已被他人修改，请重新查看影响后再保存。</b><br>你查看影响时参数版本是 v40，现在是 v41（' + USERS.other + ' 15:33 单条保存）。本次导入没有生效：参数、修改历史都没有因为这个文件改变。 ' +
      tbd('R5', '导入确认时发现参数版本已变：提供“重新查看影响”，用同一个已上传的文件按最新参数重新校验和估算，不必重新选择文件') + '</div>' + fileCard(FILE, CNT.rows + ' 行数据 · 2026-12-20 15:31 上传') +
      '<div style="margin-top:14px;display:flex;gap:8px"><a class="btn primary" href="import.html?state=preview' + (CTX ? '&ctx=' + CTX : '') + '">重新查看影响</a><a class="btn" href="import.html">取消导入</a></div></div>';
  } else if (st === 'success') {
    r = '<div class="card"><div class="alert success"><b>导入成功，已一次生效。</b>参数版本 v40 → <b>v41</b>。 ' +
      tbd('R8', '导入成功后的生效提示常驻在结果区，直到离开页面；不用几秒后自动消失的提示') + '</div>' + fileCard(FILE, CNT.rows + ' 行数据 · 2026-12-20 15:33 确认导入 · 张敏') +
      '<div class="stats" style="margin:16px 0 6px"><div class="s"><div class="k">文件行数</div><div class="v">' + CNT.rows + '</div></div><div class="s"><div class="k">新建参数</div><div class="v">' + CNT.newc + '</div></div><div class="s"><div class="k">修改参数</div><div class="v">' + CNT.mod + '</div></div><div class="s"><div class="k">与现值相同</div><div class="v">' + CNT.same + '</div><div class="small muted">不记历史</div></div></div>' +
      '<div class="small" style="margin:8px 0 12px">' + CHANGED.length + ' 个门店商品的修改历史各新增一条，来源记为“导入：' + FILE + ' 第 N 行”，首次用上的批次暂为“尚未被计算批次使用”。</div>' +
      timingHtml('saved', 41) +
      '<a class="btn primary" href="params.html">去计划参数查看</a> <a class="btn" href="import.html">再导入一个文件</a></div>';
  } else if (st === 'cancelled') {
    r = '<div class="card"><div class="alert info"><b>已取消导入。</b>' + NOCHANGE + '参数版本仍为 v40。</div>' + fileCard(FILE, CNT.rows + ' 行数据') + '</div>';
  } else if (st === 'errors') {
    r = '<div class="card"><div class="alert error"><b>导入未生效：</b>128 行中有 <b>4 行</b>不合规，共 <b>5 个错误</b>（已全部列出）。' + NOCHANGE + '请修改文件后重新上传。</div>' +
      fileCard(FILE, '128 行数据 · 2026-12-20 15:31 上传') +
      '<div style="display:flex;justify-content:space-between;align-items:center;margin:14px 0 8px"><b>错误清单</b><button class="btn sm" onclick="toast(\'原型：下载错误清单\')">下载错误清单</button></div>' +
      '<table class="grid"><thead><tr><th class="num">行号</th><th>门店编码</th><th>商品编码</th><th>出错的列</th><th>原因</th></tr></thead><tbody>' +
      ERRS.map(function (e) { return '<tr><td class="num">' + e[0] + '</td><td>' + e[1] + '</td><td>' + e[2] + '</td><td>' + e[3] + '</td><td style="white-space:normal;color:#b42318">' + e[4] + '</td></tr>'; }).join('') +
      '</tbody></table><div class="small muted" style="margin-top:8px">有错误时不显示影响预览（保持现状）。</div></div>';
  } else if (st === 'nochange') {
    r = '<div class="card"><div class="alert info"><b>没有改动：</b>文件中 128 行都与现值相同。' + NOCHANGE + '</div>' + fileCard(FILE, '128 行数据 · 2026-12-20 15:31 上传') + '<div class="small muted" style="margin-top:8px">没有改动时不显示影响预览（保持现状）。</div></div>';
  }
  $('result').innerHTML = r;
  $('upCard').style.display = (st && st !== 'picked') ? 'none' : '';
  if (st === 'preview') bindPreview();
  if (st === 'errors' || st === 'nochange' || st === 'cancelled') $('result').insertAdjacentHTML('beforeend', '<a class="btn primary" href="import.html">重新选择文件</a>');
}

var st = qs('state');
if (st) show(st); else steps('');
if (st === 'success') { RECENT.unshift(['2026-12-20 15:33', FILE, '<span class="tag green">成功</span> ' + CNT.rows + ' 行 → v41', USERS.me]); renderRecent(); setTopVer(41); }
if (st === 'conflict') setTopVer(41);
if (st === 'cancelled') { RECENT.unshift(['2026-12-20 15:32', FILE, '<span class="tag gray">已取消，未生效</span>', USERS.me, '在影响预览中取消 ' + tbd('R7', '在影响预览中点“取消导入”的，导入记录结果显示“已取消，未生效”（与离开页面的“未确认，未生效”区分）')]); renderRecent(); }
if (st === 'errors') { RECENT.unshift(['2026-12-20 15:31', FILE, '<span class="tag red">未生效</span> 4 行有错', USERS.me]); renderRecent(); }
if (st === 'nochange') { RECENT.unshift(['2026-12-20 15:31', FILE, '<span class="tag gray">没有改动</span>', USERS.me]); renderRecent(); }

$('file').onchange = function () {
  var f = this.files[0]; if (!f) return;
  $('picked').innerHTML = fileCard(f.name, Math.max(1, Math.round(f.size / 1024)) + ' KB');
  $('btnGo').disabled = false; steps('picked');
};
$('btnGo').onclick = function () {
  FILE = $('file').files[0].name;
  show('validating');
  setTimeout(function () { show($('sim').value); }, 1200);
};

/* ---------- R12：离开本页时的询问（原型用页面内模拟对话框画出浏览器询问的样子） ---------- */
function openLeave() {
  if (!$('leaveDlg')) document.body.insertAdjacentHTML('beforeend',
    '<div class="mask open" id="leaveMask"></div>' +
    '<div id="leaveDlg" style="position:fixed;top:16px;left:50%;transform:translateX(-50%);width:440px;background:#fff;border-radius:8px;box-shadow:0 10px 36px rgba(0,0,0,.35);z-index:60;font:13px/1.6 system-ui,-apple-system,sans-serif;color:#202124">' +
    '<div style="padding:18px 22px 6px;font-size:15px;font-weight:600">离开此页？</div>' +
    '<div style="padding:4px 22px 14px">离开将放弃本次导入，参数不会生效</div>' +
    '<div style="display:flex;justify-content:flex-end;gap:8px;padding:0 18px 16px"><button class="btn" id="leaveGo">离开</button><button class="btn primary" id="leaveStay">留在本页</button></div>' +
    '<div style="border-top:1px dashed #b49b4a;background:#fffdf5;color:#6b5a1e;font-size:12px;padding:8px 14px;border-radius:0 0 8px 8px">原型模拟：真实实现用浏览器自带的离开询问（关闭、刷新或离开页面时由浏览器弹出，样式由浏览器决定）。</div></div>');
  $('leaveMask').style.display = 'block'; $('leaveDlg').style.display = 'block';
  $('leaveStay').onclick = function () { $('leaveMask').style.display = 'none'; $('leaveDlg').style.display = 'none'; };
  $('leaveGo').onclick = function () { location.href = 'import.html?state=left' + (CTX ? '&ctx=' + CTX : ''); };
}
if (st === 'left') {
  $('result').innerHTML = '<div class="alert info" style="border-style:dashed">原型场景：计划员在影响预览中离开了本页并选择“离开”。按取消处理：参数没有生效，参数版本仍为 v40；导入记录显示“未确认，未生效”（见右侧“最近导入”第一条）。</div>';
  RECENT.unshift(['2026-12-20 15:32', FILE, '<span class="tag gray">未确认，未生效</span>', USERS.me, '看完影响预览后没有确认就离开了页面，视为取消']); renderRecent();
}
if (st === 'left') { $('upCard').style.display = ''; steps(''); }
if (st === 'preview' && qs('demo') === 'leave') openLeave();
