/* 计划参数页：列表、编辑、单条影响预览、确认保存、修改历史 */
renderChrome('params.html');
var ITEMS = buildItems();
var page = 1, editing = null, pending = null, version = CUR_VERSION, flash = null, demo = qs('demo');
$('fStore').innerHTML = storeOptions();
if (qs('filter') === 'missing') $('fState').value = 'missing';

function filtered() {
  var s = $('fStore').value, p = $('fProd').value.trim(), st = $('fState').value;
  return ITEMS.filter(function (it) {
    if (s && it.store !== s) return false;
    if (p && it.prod.indexOf(p) < 0 && it.prodName.indexOf(p) < 0) return false;
    if (st === 'set' && !it.hasParam) return false;
    if (st === 'missing' && it.hasParam) return false;
    return true;
  });
}
function render() {
  var rows = filtered(), size = 50, h = '';
  if (!rows.length) {
    $('tb').innerHTML = '<tr><td colspan="8"><div class="empty"><div class="icon">⌕</div>没有符合条件的门店商品。</div></td></tr>';
    $('pg').innerHTML = ''; return;
  }
  if (flash) { var fi = rows.indexOf(get(flash)); if (fi >= 0) page = Math.floor(fi / size) + 1; }
  rows.slice((page - 1) * size, page * size).forEach(function (it) {
    var cls = it.key === flash ? 'hl' : (it.hasParam ? '' : 'missing');
    h += '<tr class="' + cls + '"><td>' + it.store + ' ' + it.storeName + '</td><td>' + it.prod + ' ' + it.prodName + '</td>';
    if (it.hasParam) {
      h += '<td class="num">' + it.safety + '</td><td class="num">' + it.cycle + '</td><td class="num">' + it.moq + '</td><td>' + it.updatedBy + '</td><td>' + it.updatedAt + '</td>' +
        '<td><button class="btn link" data-e="' + it.key + '">编辑</button><button class="btn link" data-h="' + it.key + '">历史</button></td>';
    } else {
      h += '<td colspan="3" style="text-align:center"><span class="tag orange">缺少参数，不参与计算</span></td><td>—</td><td>—</td>' +
        '<td><button class="btn link" data-e="' + it.key + '">设置参数</button></td>';
    }
    h += '</tr>';
  });
  $('tb').innerHTML = h;
  $('pg').innerHTML = pager(rows.length, page, size, function (p) { page = p; flash = null; render(); });
  document.querySelectorAll('[data-e]').forEach(function (b) { b.onclick = function () { openEdit(b.getAttribute('data-e')); }; });
  document.querySelectorAll('[data-h]').forEach(function (b) { b.onclick = function () { openHist(b.getAttribute('data-h')); }; });
}
function get(key) { for (var i = 0; i < ITEMS.length; i++) if (ITEMS[i].key === key) return ITEMS[i]; }

/* ---------- 第一步：编辑 ---------- */
function openEdit(key, keepValues) {
  var it = get(key); editing = it;
  $('eTitle').textContent = it.hasParam ? '编辑参数' : '设置参数（新建）';
  $('eStore').textContent = it.store + ' ' + it.storeName; $('eProd').textContent = it.prod + ' ' + it.prodName;
  if (!keepValues) { $('eSafety').value = it.hasParam ? it.safety : ''; $('eCycle').value = it.hasParam ? it.cycle : ''; $('eMoq').value = it.hasParam ? it.moq : ''; }
  $('eAlert').innerHTML = it.hasParam ? '' : '<div class="alert info">这个门店商品还没有参数，目前不参与计算。保存后，之后新建的批次会为它算出补货建议。</div>';
  $('eSubmit').textContent = '下一步：查看影响';
  clearErr(); closeLayers(); openLayer('mEdit');
}
function clearErr() { ['Safety', 'Cycle', 'Moq'].forEach(function (f) { $('err' + f).textContent = ''; $('e' + f).classList.remove('err'); }); }
function check(id, name, min, max) {
  var v = $('e' + id).value.trim(), msg = '';
  if (v === '') msg = name + '不能为空';
  else if (!/^-?\d+$/.test(v)) msg = name + '必须是整数';
  else if (+v < min || (max != null && +v > max)) msg = max != null ? name + '需在 ' + min + '～' + max + ' 之间' : name + '不能为负数';
  if (msg) { $('err' + id).textContent = msg + (max != null ? '（允许 ' + min + '～' + max + ' 的整数）' : '（允许不小于 0 的整数）'); $('e' + id).classList.add('err'); }
  return msg ? null : +v;
}
$('eSubmit').onclick = function () {
  clearErr();
  var a = check('Safety', '安全库存天数', 0, 60), b = check('Cycle', '补货周期', 1, 30), c = check('Moq', '最小起订量', 0, null);
  if (a == null || b == null || c == null) { $('eAlert').innerHTML = '<div class="alert error">保存不成功，请修改标红的字段。参数保持原值。</div>'; return; }
  var it = editing;
  if (it.hasParam && it.safety === a && it.cycle === b && it.moq === c) {
    closeLayers(); toast('没有改动，未保存。参数版本不变。', 'warn', 5000); return;   /* 保持现状，不出预览 */
  }
  pending = { it: it, np: [a, b, c], baseVer: version };
  openPreview();
};

/* ---------- 第二步：影响预览（不改任何数据） ---------- */
function openPreview() {
  closeLayers(); openLayer('mPrev');
  $('pFoot').innerHTML = '<button class="btn" id="pCancel">取消</button><button class="btn primary" disabled>确认保存</button>';
  $('pCancel').onclick = cancelPreview;
  $('pBody').innerHTML = '<div style="padding:40px 0;text-align:center"><span class="spin"></span>正在按最近一次已完成批次估算影响……参数还没有保存。</div>';
  setTimeout(function () { demo === 'preview-fail' ? renderFail() : renderPreview(); }, demo ? 300 : 900);
}
function cancelPreview() { pending = null; closeLayers(); toast('已取消。参数没有保存，参数版本仍为 v' + version + '。', '', 4000); }
$('pX').onclick = cancelPreview;

function renderFail() {
  $('pBody').innerHTML = '<div class="alert error"><b>暂时无法估算这次修改的影响，参数没有保存。</b>请稍后重试；如果一直失败，请联系系统管理员。 ' +
    tbd('R3', '影响估算失败时不能保存：只能重试或取消，不提供“不看影响直接保存”') + '</div>' + paramsBlock(pending.it, pending.np);
  $('pFoot').innerHTML = '<button class="btn" id="pCancel">取消</button><button class="btn primary" id="pRetry">重试</button>';
  $('pCancel').onclick = cancelPreview;
  $('pRetry').onclick = function () { demo = ''; openPreview(); };
}

function paramsBlock(it, np) {
  var cur = it.hasParam ? [it.safety, it.cycle, it.moq] : null;
  function c(i, name) {
    var b = cur ? cur[i] : null, a = np[i];
    return '<td>' + name + '</td><td class="num">' + (b == null ? '<span class="muted">（空）</span>' : b) + '</td><td class="num"><b>' + a + '</b></td><td>' + (b === a ? '<span class="muted">不变</span>' : '<span class="tag blue">修改</span>') + '</td>';
  }
  return '<div class="sec"><h3>要保存的修改</h3>' +
    '<div class="kv" style="margin-bottom:8px"><div class="k">门店</div><div>' + it.store + ' ' + it.storeName + '</div><div class="k">商品</div><div>' + it.prod + ' ' + it.prodName + '</div></div>' +
    '<table class="grid"><thead><tr><th>参数</th><th class="num">现值</th><th class="num">新值</th><th></th></tr></thead><tbody>' +
    '<tr>' + c(0, '安全库存天数') + '</tr><tr>' + c(1, '补货周期（天）') + '</tr><tr>' + c(2, '最小起订量') + '</tr></tbody></table></div>';
}

function renderPreview() {
  var it = pending.it, np = pending.np, h = '';
  h += '<div class="alert warn" style="margin-bottom:12px">这是预览，<b>参数还没有保存</b>：参数值、参数版本、修改历史和补货建议都没有变化。确认保存后才生效。</div>';
  h += paramsBlock(it, np);
  h += '<div class="sec"><h3>对补货建议的影响</h3>';
  if (CTX === 'nobatch') {
    h += '<div class="alert info" style="margin:0">还没有已完成的计算批次，无法估算建议变化。你仍可以确认保存。</div>';
  } else {
    var bp = it.hasParam ? batchParams(it) : null;
    var before = bp ? calcWith(it, bp) : null, after = calcWith(it, np);
    var changed = !before || before.rep !== after.rep;
    var st = it.hasParam ? sugStatus(it) : null;
    h += '<div class="kv" style="grid-template-columns:150px 1fr"><div class="k">对比批次</div><div><b>' + LATEST.id + '</b>（最近一次成功的批次 · 参数版本 v' + LATEST.ver + ' · 计算日期 ' + LATEST_CALC_DATE + '） <a href="suggestions.html?key=' + it.key + '">在补货建议中查看</a></div>' +
      '<div class="k">该批中会变化的建议</div><div><b style="font-size:16px">' + (changed ? 1 : 0) + '</b> 条' + (before ? '' : '（新增参与计算 1 条）') + '</div></div>';
    h += '<table class="grid"><thead><tr><th>门店商品</th><th class="num">当前库存<div class="small muted">该批记录</div></th><th class="num">建议库存<div class="small muted">改前 → 改后</div></th><th class="num">建议补货量 改前</th><th class="num">改后<span class="est">估算</span></th><th class="num">差值</th><th>该批建议状态</th></tr></thead><tbody><tr>' +
      '<td>' + it.store + ' / ' + it.prod + ' ' + it.prodName + '</td><td class="num">' + it.stock + '</td>' +
      '<td class="num">' + (before ? before.sug : '—') + ' → ' + after.sug + '</td>' +
      '<td class="num">' + (before ? before.rep : '<span class="muted">该批未参与计算</span>') + '</td><td class="num"><b>' + after.rep + '</b></td><td class="num">' + diffHtml(before ? after.rep - before.rep : null) + '</td>' +
      '<td>' + (st ? '<span class="tag ' + (st === '已确认' ? 'green' : st === '已调整' ? 'orange' : 'gray') + '">' + st + '</span>' : '<span class="muted">—</span>') + '</td></tr></tbody></table>';
    if (bp && (bp[0] !== it.safety || bp[1] !== it.cycle || bp[2] !== it.moq))
      h += '<div class="small muted" style="margin-top:6px">该批计算时用的参数是 ' + pStr(bp) + '（v' + LATEST.ver + '），此后已改为现值，所以“改前”与现值算出的数量可能不同。</div>';
    if (st === '已确认')
      h += '<div class="alert info" style="margin:8px 0 0">这条建议在批次 ' + LATEST.id + ' 中已确认' + '。保存后，它的确认数量和“已确认”状态都不变，补货建议页上会显示“参数已变，建议复核”。 ' +
        tbd('R2', '预览中显示该建议在对比批次中的状态；已确认的，提前告知保存后会显示“参数已变，建议复核”') + '</div>';
    h += '<div class="calc" style="margin-top:8px">“改后”是估算：沿用批次 ' + LATEST.id + ' 的计算日期 ' + LATEST_CALC_DATE + '、该批记下的当前库存和对应日期的需求预测，只把参数换成新值，按现有公式计算。不写入任何批次；已有批次的建议数量不会改变。</div>';
  }
  h += '</div>';
  h += timingHtml('preview');
  $('pBody').innerHTML = h;
  $('pFoot').innerHTML = '<span style="flex:1">' + tbd('R1', '预览中除“确认保存”“取消”外，提供“返回修改”：回到编辑框并保留刚填的值，不保存') + '</span>' +
    '<button class="btn" id="pBack">返回修改</button><button class="btn" id="pCancel">取消</button><button class="btn primary" id="pOk">确认保存</button>';
  $('pCancel').onclick = cancelPreview;
  $('pBack').onclick = function () { openEdit(it.key, true); };
  $('pOk').onclick = confirmSave;
}

/* ---------- 第三步：确认保存 ---------- */
var conflictOnce = demo === 'conflict';
function confirmSave() {
  if (conflictOnce) {            /* 原型模拟：预览期间李卫东保存了另一个门店商品，版本 v40 → v41 */
    conflictOnce = false; version++; setTopVer(version);
    $('verNow').textContent = 'v' + version; $('verNote').textContent = '2026-12-20 15:31:02 · ' + USERS.other + ' · 单条保存';
    openEdit(pending.it.key, true);
    $('eAlert').innerHTML = '<div class="alert error"><b>参数已被他人修改，请重新查看影响后再保存。</b><br>你打开预览时参数版本是 v' + pending.baseVer + '，现在是 v' + version + '（' + USERS.other + ' 15:31 单条保存）。你的修改没有保存，下面保留了你填的值。 ' +
      tbd('R4', '确认时发现参数版本已变：回到编辑框并保留填写的值，按“重新查看影响”按最新参数重新估算') + '</div>';
    $('eSubmit').textContent = '重新查看影响';
    return;
  }
  var it = pending.it, np = pending.np, wasNew = !it.hasParam, old = version;
  var hs = histOf(it);
  if (hs.length && !hs[0].used && !RUNNING) hs[0].superseded = true;   /* 上一条还没被任何批次用上，被这次修改替代 */
  version++;
  it.hist = [{ at: '2026-12-20 15:32:18', by: USERS.me, src: '单条保存', ver: version, before: wasNew ? null : [it.safety, it.cycle, it.moq], after: np.slice() }].concat(hs);
  it.safety = np[0]; it.cycle = np[1]; it.moq = np[2]; it.hasParam = true; it.updatedBy = USERS.me; it.updatedAt = '2026-12-20 15:32:18';
  flash = it.key; pending = null;
  $('verNow').textContent = 'v' + version; $('verNote').textContent = '2026-12-20 15:32:18 · 张敏 · 单条保存'; setTopVer(version);
  if (wasNew) { $('cntSet').textContent = +$('cntSet').textContent + 1; $('cntMiss').textContent = +$('cntMiss').textContent - 1; }
  closeLayers(); render();
  $('savedBox').innerHTML = '<div class="alert success pinned"><button class="x" onclick="this.parentNode.remove()">×</button>' +
    '<b>已保存：' + it.store + ' ' + it.storeName + ' / ' + it.prod + ' ' + it.prodName + '。</b>参数版本 v' + old + ' → <b>v' + version + '</b>，修改历史新增 1 条。 ' +
    tbd('R8', '保存成功后的生效提示常驻在页面顶部，直到计划员关闭或离开页面；不用几秒后自动消失的提示') +
    '<div style="margin-top:8px">' + timingHtml('saved', version) + '</div></div>';
  window.scrollTo(0, 0);
}

/* ---------- 修改历史：增加“首次被哪个批次用上” ---------- */
function histOf(it) {
  if (it.hist) return it.hist;
  if (!it.hasParam) return [];
  var runUse = RUNNING ? { id: RUNNING.id, status: RUNNING.status } : null;
  if (it.key === 'S001-P004') return it.hist = [
    { at: '2026-12-20 14:10:37', by: USERS.me, src: '导入：参数调整_1220a.xlsx 第 5 行', ver: 40, before: [6, 7, 24], after: [it.safety, it.cycle, it.moq], used: runUse },
    { at: '2026-12-20 11:05:12', by: USERS.other, src: '单条保存', ver: 39, before: [7, 7, 24], after: [6, 7, 24], superseded: true },
    { at: '2026-12-20 10:15:22', by: USERS.me, src: '单条保存', ver: 38, before: [7, 7, 12], after: [7, 7, 24], used: { id: '20261220-02', status: '成功' } },
    { at: '2026-12-19 16:48:03', by: USERS.me, src: '导入：参数调整_1219.xlsx 第 5 行', ver: 37, before: [5, 7, 12], after: [7, 7, 12], used: { id: '20261220-01', status: '成功' } },
    { at: '2026-12-01 09:02:15', by: USERS.other, src: '系统预置', ver: 1, before: null, after: [5, 7, 12], used: { id: '20261201-01', status: '成功' } }
  ];
  if (CHANGED_AFTER[it.key]) {
    var bp = CHANGED_AFTER[it.key].p || [it.safety, it.cycle, it.moq];
    var row = +it.key.slice(-2) + 2;
    var mid = it.key === 'S006-P012'
      ? { at: '2026-12-18 15:02:44', by: USERS.other, src: '单条保存', ver: 36, before: [bp[0], bp[1], 24], after: bp, used: { id: '20261218-02', status: '失败' } }
      : { at: '2026-12-15 10:05:40', by: USERS.other, src: '导入：新品参数.csv 第 ' + row + ' 行', ver: 29, before: [bp[0] + 1, bp[1], bp[2]], after: bp, used: { id: '20261215-01', status: '成功' } };
    var first = CHANGED_AFTER[it.key].same
      ? { at: '2026-12-20 14:10:37', by: USERS.me, src: '导入：参数调整_1220a.xlsx 第 ' + row + ' 行', ver: 40, before: [it.safety + 2, it.cycle, it.moq], after: [it.safety, it.cycle, it.moq], used: runUse }
      : { at: '2026-12-20 14:10:37', by: USERS.me, src: '导入：参数调整_1220a.xlsx 第 ' + row + ' 行', ver: 40, before: bp, after: [it.safety, it.cycle, it.moq], used: runUse };
    var list = [first];
    if (CHANGED_AFTER[it.key].same) list.push({ at: '2026-12-20 11:20:09', by: USERS.other, src: '单条保存', ver: 39, before: [it.safety, it.cycle, it.moq], after: [it.safety + 2, it.cycle, it.moq], superseded: true });
    list.push(mid);
    return it.hist = list;
  }
  return it.hist = [
    { at: it.updatedAt + ':08', by: it.updatedBy, src: '单条保存', ver: 30, before: [it.safety + 2, it.cycle, it.moq], after: [it.safety, it.cycle, it.moq], used: { id: '20261215-01', status: '成功' } },
    { at: '2026-12-01 09:02:15', by: USERS.other, src: '系统预置', ver: 1, before: null, after: [it.safety + 2, it.cycle, it.moq], used: { id: '20261201-01', status: '成功' } }
  ];
}
function usedCell(x) {
  if (x.used) {
    var c = { '成功': 'green', '失败': 'red', '计算中': 'blue', '排队中': 'purple' }[x.used.status];
    return '<a href="batches.html' + (RUNNING && x.used.id === RUNNING.id ? '?state=running' : '') + '">' + x.used.id + '</a> <span class="tag ' + c + '">' + x.used.status + '</span>' +
      (x.used.status === '失败' ? '<div class="small muted">该批失败，没有产生补货建议</div>' : '');
  }
  if (x.superseded) return '<span class="muted">未被任何批次使用（已被后续修改替代）</span>';
  return '<span class="tag gray">尚未被计算批次使用</span><div class="small muted">将由之后新建的第一个批次使用</div>';
}
function cell(h, i) {
  var b = h.before ? h.before[i] : null, a = h.after[i];
  if (h.before && b === a) return '<td class="num muted">' + a + '</td>';
  return '<td class="num">' + (b == null ? '<span class="muted">（空）</span>' : '<span class="strike">' + b + '</span>') + ' → <b>' + a + '</b></td>';
}
function openHist(key) {
  var it = get(key), hs = histOf(it);
  var h = '<div class="kv"><div class="k">门店</div><div>' + it.store + ' ' + it.storeName + '</div><div class="k">商品</div><div>' + it.prod + ' ' + it.prodName + '</div></div>' +
    '<div class="small muted" style="margin-bottom:8px">按时间倒序，共 ' + hs.length + ' 条。“首次用上的批次”：创建时锁定的参数版本中，这个门店商品的参数正好是这条修改的批次里最早的一个；已跳过的定时记录不算，失败的批次算并显示状态。</div>' +
    '<table class="grid"><thead><tr><th>修改时间</th><th>修改人</th><th>来源</th><th>参数版本</th><th class="num">安全库存天数</th><th class="num">补货周期</th><th class="num">最小起订量</th><th>首次用上的批次 <span class="newmark">新增</span></th></tr></thead><tbody>';
  hs.forEach(function (x) { h += '<tr' + (x.at.indexOf('15:32') > 0 ? ' class="hl"' : '') + '><td>' + x.at + '</td><td>' + x.by + '</td><td style="white-space:normal">' + x.src + '</td><td>v' + x.ver + '</td>' + cell(x, 0) + cell(x, 1) + cell(x, 2) + '<td style="white-space:normal">' + usedCell(x) + '</td></tr>'; });
  h += '</tbody></table>';
  if (!hs.length) h += '<div class="empty">还没有修改记录</div>';
  $('hBody').innerHTML = h; openLayer('dHist');
}

$('btnQ').onclick = function () { page = 1; flash = null; render(); };
$('btnR').onclick = function () { $('fStore').value = ''; $('fProd').value = ''; $('fState').value = ''; page = 1; flash = null; render(); };
$('mask').onclick = function () { if ($('mPrev').classList.contains('open')) cancelPreview(); else closeLayers(); };
render();

/* ---------- 原型演示入口 ---------- */
function demoEdit(key, vals) { $('fStore').value = key.slice(0, 4); render(); openEdit(key); $('eSafety').value = vals[0]; $('eCycle').value = vals[1]; $('eMoq').value = vals[2]; $('eSubmit').onclick(); }
if (demo === 'preview' || demo === 'conflict' || demo === 'preview-fail') demoEdit('S001-P012', [14, 7, 24]);
if (demo === 'preview-same') demoEdit('S001-P009', [3, 3, 24]);
if (demo === 'preview-new') { $('fState').value = 'missing'; render(); openEdit('S003-P017'); $('eSafety').value = 7; $('eCycle').value = 7; $('eMoq').value = 12; $('eSubmit').onclick(); }
if (demo === 'saved') { demoEdit('S001-P012', [14, 7, 24]); setTimeout(confirmSave, 400); }
if (demo === 'conflict') setTimeout(confirmSave, 400);
if (demo === 'nochange') { demoEdit('S001-P012', [11, 7, 24]); }
if (demo === 'history') { $('fStore').value = 'S001'; render(); openHist('S001-P004'); }
