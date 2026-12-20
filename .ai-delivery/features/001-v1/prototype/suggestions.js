renderChrome('suggestions.html');
var ITEMS = buildItems().filter(function (it) { return it.hasParam; });
var LATEST = SUCCESS_BATCHES[0];
var st = qs('state');
var batch = findBatch(qs('batch')) || LATEST;
if (batch.status !== '成功') batch = LATEST;
var readonly = batch.id !== LATEST.id;
var page = 1, sel = {}, cur = null;

$('r17').innerHTML = tbd('R17', '批次下拉只列出成功的批次；失败、已跳过的批次只在计算批次页显示');
$('fBatch').innerHTML = SUCCESS_BATCHES.map(function (b, i) {
  return '<option value="' + b.id + '"' + (b.id === batch.id ? ' selected' : '') + '>' + b.id + ' · ' + b.trig + ' · ' + b.end.slice(0, 16) + ' 完成 · 参数 v' + b.ver + (i === 0 ? '（最近）' : '') + '</option>';
}).join('');
$('fBatch').onchange = function () { location.href = 'suggestions.html?batch=' + this.value; };

/* 每条建议的确认状态：写死几条已确认 / 已调整，展示各种状态 */
var S = {};
ITEMS.forEach(function (it, i) {
  var c = calc(it), r = { calc: c, status: '待确认', adj: null, log: [], confirmBy: null, confirmAt: null };
  if (readonly) { r.status = '已确认'; r.confirmBy = USERS.other; r.confirmAt = batch.end.slice(0, 11) + '09:12:30'; if (i % 9 === 2) { r.adj = c.rep + it.moq; r.log.push({ at: batch.end.slice(0, 11) + '09:05:11', by: USERS.other, b: c.rep, a: r.adj }); } }
  else if (it.store === 'S001' && i % 3 === 0) { r.status = '已确认'; r.confirmBy = USERS.me; r.confirmAt = '2026-12-20 11:02:48'; }
  else if (it.store === 'S001' && i % 3 === 1 && c.rep > 0) { r.status = '已调整'; r.adj = Math.max(it.moq, c.rep - (c.rep % 12) + 12); r.log.push({ at: '2026-12-20 10:58:20', by: USERS.me, b: c.rep, a: r.adj }); }
  else if (it.store === 'S002' && i % 7 === 0 && c.rep > 0) { r.status = '已确认'; r.adj = 0; r.log.push({ at: '2026-12-20 11:10:05', by: USERS.other, b: c.rep, a: 0 }); r.confirmBy = USERS.other; r.confirmAt = '2026-12-20 11:10:40'; }
  S[it.key] = r;
});
var STATUS_TAG = { '待确认': 'orange', '已调整': 'blue', '已确认': 'green' };

function renderEmpty() {
  $('fBatch').disabled = true; $('fBatch').innerHTML = '<option>暂无成功批次</option>';
  $('body').innerHTML = '<div class="card"><div class="empty"><div class="icon">▤</div>还没有成功的计算批次，暂无补货建议。<br><span class="small">系统会在每天 02:00 自动计算，也可以到 <a href="batches.html">计算批次</a> 手动触发。计算失败的批次不产生补货建议。</span></div></div>';
}
if (st === 'empty') { renderEmpty(); } else { layout(); }

function layout() {
  var b = batch;
  $('body').innerHTML =
    (readonly ? '<div class="alert warn">这是较早的批次（最近的成功批次是 <a href="suggestions.html">' + LATEST.id + '</a>），只能查看和导出，不能确认或调整。 ' + tbd('R18', '只有最近一个成功批次的建议可以确认、调整；较早的批次只读') + '</div>' : '') +
    '<div class="card"><div class="stats">' +
    '<div class="s"><div class="k">批次</div><div class="v">' + b.id + '</div><div class="small muted">' + (b.trig === '手动' ? '手动 · ' + b.by : '定时') + ' · ' + b.start + ' 开始</div></div>' +
    '<div class="s"><div class="k">参数版本</div><div class="v">v' + b.ver + '</div><div class="small muted">整批按此版本计算</div></div>' +
    '<div class="s"><div class="k">建议条数</div><div class="v">' + ITEMS.length + '</div><div class="small muted">需补货 <span id="needCnt"></span> 条</div></div>' +
    '<div class="s"><div class="k">缺少参数</div><div class="v" style="color:#b45309">' + b.missing + '</div><div class="small"><a href="params.html?filter=missing">去设置</a> <span class="muted">未参与计算</span></div></div>' +
    '<div class="s"><div class="k">待确认 / 已调整 / 已确认</div><div class="v" id="stCnt"></div></div>' +
    '</div></div>' +
    '<div class="card"><div class="filters" style="margin-bottom:12px">' +
    '<label>门店</label><select id="fStore">' + storeOptions() + '</select>' +
    '<label>商品</label><input type="text" id="fProd" placeholder="商品编码或名称" style="width:180px">' +
    '<label>状态</label><select id="fSt"><option value="">全部</option><option>待确认</option><option>已调整</option><option>已确认</option></select>' +
    '<button class="btn primary" id="btnQ">查询</button><button class="btn" id="btnR">重置</button><span style="flex:1"></span>' +
    (readonly ? '' : '<button class="btn" id="btnBulk" disabled>批量确认</button>' + tbd('R19', '可以勾选多条（含“全选本页”）一次确认；已确认的不能勾选')) +
    '<button class="btn" id="btnExp">导出 Excel</button></div>' +
    '<div class="small muted" style="margin-bottom:8px">按门店编码、商品编码排序 ' + tbd('R24', '默认按门店编码、商品编码升序；不提供按列排序') + ' · 表中同时列出计算依据（日均预测需求保留 2 位小数）' + tbd('R23', '补货建议表显示计算依据：日均预测需求、安全库存天数、补货周期、最小起订量（均为该批参数版本的值），便于核对') + ' · 状态 ' + tbd('R20', '建议状态分“待确认 / 已调整 / 已确认”：调整过但未确认显示“已调整”，确认后显示“已确认”，导出文件的状态列同样取值') + '</div>' +
    '<div class="table-wrap"><table class="grid"><thead><tr>' + (readonly ? '' : '<th><input type="checkbox" id="chkAll" title="全选本页"></th>') +
    '<th>门店</th><th>商品</th><th class="num">当前库存</th><th class="num">日均预测需求</th><th class="num">安全库存天数</th><th class="num">补货周期</th><th class="num">最小起订量</th><th class="num">建议库存</th><th class="num">建议补货量</th><th class="num">调整后数量</th><th>状态</th><th>操作</th></tr></thead><tbody id="tb"></tbody></table></div>' +
    '<div class="pager" id="pg"></div></div>';
  if (st === 'nomatch') $('fProd').value = '有机豆浆';
  $('btnQ').onclick = function () { page = 1; render(); };
  $('btnR').onclick = function () { $('fStore').value = ''; $('fProd').value = ''; $('fSt').value = ''; page = 1; render(); };
  $('btnExp').onclick = openExport;
  if (!readonly) $('btnBulk').onclick = function () { openConfirm(Object.keys(sel)); };
  render();
}

function filtered() {
  var s = $('fStore').value, p = $('fProd').value.trim(), f = $('fSt').value;
  return ITEMS.filter(function (it) {
    if (s && it.store !== s) return false;
    if (p && it.prod.indexOf(p) < 0 && it.prodName.indexOf(p) < 0) return false;
    if (f && S[it.key].status !== f) return false;
    return true;
  });
}
function render() {
  var rows = filtered(), size = 50, h = '', cols = readonly ? 12 : 13;
  var cnt = { '待确认': 0, '已调整': 0, '已确认': 0 }, need = 0;
  ITEMS.forEach(function (it) { cnt[S[it.key].status]++; if (S[it.key].calc.rep > 0) need++; });
  $('stCnt').innerHTML = '<span style="color:#b45309">' + cnt['待确认'] + '</span> / <span style="color:#1d63d8">' + cnt['已调整'] + '</span> / <span style="color:#1e7b34">' + cnt['已确认'] + '</span>';
  $('needCnt').textContent = need;
  $('btnExp').disabled = !rows.length;
  if (!rows.length) {
    $('tb').innerHTML = '<tr><td colspan="' + cols + '"><div class="empty"><div class="icon">⌕</div>当前批次中没有符合条件的补货建议。<br><span class="small">缺少参数的门店商品不参与计算，不会出现在这里。<a href="#" id="clr">清除条件</a></span></div></td></tr>';
    $('pg').innerHTML = ''; $('clr').onclick = function (e) { e.preventDefault(); $('btnR').onclick(); }; return;
  }
  rows.slice((page - 1) * size, page * size).forEach(function (it) {
    var r = S[it.key], c = r.calc, done = r.status === '已确认';
    h += '<tr' + (r.flash ? ' class="hl"' : '') + '>' + (readonly ? '' : '<td><input type="checkbox" data-c="' + it.key + '"' + (done ? ' disabled' : '') + (sel[it.key] ? ' checked' : '') + '></td>') +
      '<td>' + it.store + ' ' + it.storeName + '</td><td>' + it.prod + ' ' + it.prodName + '</td><td class="num">' + it.stock + '</td><td class="num">' + c.avg.toFixed(2) + '</td><td class="num">' + it.safety + '</td><td class="num">' + it.cycle + '</td><td class="num">' + it.moq + '</td>' +
      '<td class="num">' + c.sug + '</td><td class="num">' + (r.adj != null ? '<span class="strike">' + c.rep + '</span>' : '<b>' + c.rep + '</b>') + (c.raw > 0 && c.raw < it.moq ? '<div class="small muted">按起订量补足</div>' : '') + '</td>' +
      '<td class="num">' + (r.adj != null ? '<b>' + r.adj + '</b>' : '<span class="muted">—</span>') + '</td>' +
      '<td><span class="tag ' + STATUS_TAG[r.status] + '">' + r.status + '</span></td><td>' +
      (readonly || done ? '' : '<button class="btn link" data-ok="' + it.key + '">确认</button><button class="btn link" data-adj="' + it.key + '">调整</button>') +
      (r.log.length || done ? '<button class="btn link" data-log="' + it.key + '">记录' + (r.log.length ? '(' + r.log.length + ')' : '') + '</button>' : '') + '</td></tr>';
  });
  $('tb').innerHTML = h;
  $('pg').innerHTML = pager(rows.length, page, size, function (p) { page = p; render(); });
  document.querySelectorAll('[data-ok]').forEach(function (b) { b.onclick = function () { openConfirm([b.getAttribute('data-ok')]); }; });
  document.querySelectorAll('[data-adj]').forEach(function (b) { b.onclick = function () { openAdj(b.getAttribute('data-adj')); }; });
  document.querySelectorAll('[data-log]').forEach(function (b) { b.onclick = function () { openLog(b.getAttribute('data-log')); }; });
  document.querySelectorAll('[data-c]').forEach(function (b) { b.onchange = function () { if (b.checked) sel[b.getAttribute('data-c')] = 1; else delete sel[b.getAttribute('data-c')]; bulkBtn(); }; });
  if ($('chkAll')) $('chkAll').onchange = function () { var on = this.checked; document.querySelectorAll('[data-c]:not([disabled])').forEach(function (b) { b.checked = on; b.onchange(); }); };
  bulkBtn();
}
function bulkBtn() { if (!$('btnBulk')) return; var n = Object.keys(sel).length; $('btnBulk').disabled = !n; $('btnBulk').textContent = n ? '批量确认（' + n + '）' : '批量确认'; }
function item(key) { for (var i = 0; i < ITEMS.length; i++) if (ITEMS[i].key === key) return ITEMS[i]; }

function openAdj(key) {
  var it = item(key), r = S[key]; cur = key;
  $('aInfo').innerHTML = '<div class="k">门店商品</div><div>' + it.store + ' ' + it.storeName + ' / ' + it.prod + ' ' + it.prodName + '</div><div class="k">建议补货量</div><div>' + r.calc.rep + '</div><div class="k">最小起订量</div><div>' + it.moq + '（参数版本 v' + batch.ver + '）</div>' + (r.adj != null ? '<div class="k">当前调整数量</div><div>' + r.adj + '</div>' : '');
  $('aQty').value = r.adj != null ? r.adj : r.calc.rep; $('aQty').classList.remove('err'); $('aErr').textContent = '';
  $('aHint').textContent = '整数；为 0（本次不补货）或不小于最小起订量 ' + it.moq;
  $('r22').innerHTML = tbd('R22', '调整数量时不要求填写原因');
  openLayer('mAdj');
}
$('aSave').onclick = function () {
  var it = item(cur), r = S[cur], v = $('aQty').value.trim(), msg = '';
  if (v === '') msg = '请输入调整后数量';
  else if (!/^-?\d+$/.test(v)) msg = '调整后数量必须是整数';
  else if (+v < 0) msg = '调整后数量不能为负数';
  else if (+v > 0 && +v < it.moq) msg = '调整后数量需为 0 或不小于最小起订量 ' + it.moq;
  if (msg) { $('aErr').textContent = msg + '，未保存'; $('aQty').classList.add('err'); return; }
  var before = r.adj != null ? r.adj : r.calc.rep;
  if (+v === before) { closeLayers(); toast('数量没有变化，未保存', 'warn'); return; }
  r.log.unshift({ at: '2026-12-20 15:45:' + String(10 + r.log.length).padStart(2, '0'), by: USERS.me, b: before, a: +v });
  r.adj = +v; r.status = '已调整'; r.flash = true; closeLayers(); render();
  toast('已保存调整：' + before + ' → <b>' + v + '</b>（仍待确认）', 'success');
};

var confirmKeys = [];
function openConfirm(keys) {
  confirmKeys = keys;
  var one = keys.length === 1 ? item(keys[0]) : null, r = one ? S[keys[0]] : null;
  $('cBody').innerHTML = one
    ? '<div class="kv"><div class="k">门店商品</div><div>' + one.store + ' ' + one.storeName + ' / ' + one.prod + ' ' + one.prodName + '</div><div class="k">确认数量</div><div><b>' + (r.adj != null ? r.adj : r.calc.rep) + '</b>' + (r.adj != null ? '（调整后，原建议 ' + r.calc.rep + '）' : '') + '</div></div>'
    : '<p>确认选中的 <b>' + keys.length + '</b> 条补货建议？各条按其调整后数量（没有调整的按建议补货量）确认。</p>';
  $('cBody').innerHTML += '<div class="alert warn" style="margin:0">确认后不能再调整。确认只标记状态，不会下发采购单或调拨单。</div>';
  openLayer('mConfirm');
}
$('cOk').onclick = function () {
  confirmKeys.forEach(function (k) { var r = S[k]; r.status = '已确认'; r.confirmBy = USERS.me; r.confirmAt = '2026-12-20 15:46:02'; r.flash = true; delete sel[k]; });
  closeLayers(); render(); toast('已确认 ' + confirmKeys.length + ' 条补货建议', 'success');
};

function openLog(key) {
  var it = item(key), r = S[key];
  var h = '<div class="kv"><div class="k">门店商品</div><div>' + it.store + ' ' + it.storeName + ' / ' + it.prod + ' ' + it.prodName + '</div><div class="k">批次</div><div>' + batch.id + '（参数 v' + batch.ver + '）</div><div class="k">建议补货量</div><div>' + r.calc.rep + '</div>' +
    '<div class="k">状态</div><div><span class="tag ' + STATUS_TAG[r.status] + '">' + r.status + '</span>' + (r.confirmBy ? ' ' + r.confirmBy + ' 于 ' + r.confirmAt + ' 确认' : '') + '</div></div>';
  h += '<h2>调整记录</h2>';
  if (!r.log.length) h += '<div class="empty" style="padding:24px">没有调整过，按建议补货量确认</div>';
  else h += '<table class="grid"><thead><tr><th>修改时间</th><th>修改人</th><th class="num">改前数量</th><th class="num">改后数量</th></tr></thead><tbody>' +
    r.log.map(function (l) { return '<tr><td>' + l.at + '</td><td>' + l.by + '</td><td class="num">' + l.b + '</td><td class="num"><b>' + l.a + '</b></td></tr>'; }).join('') + '</tbody></table>';
  $('lBody').innerHTML = h; openLayer('dLog');
}

function openExport() {
  var rows = filtered(), cond = [];
  if ($('fStore').value) cond.push('门店 ' + $('fStore').value);
  if ($('fProd').value.trim()) cond.push('商品 “' + esc($('fProd').value.trim()) + '”');
  if ($('fSt').value) cond.push('状态 ' + $('fSt').value);
  var fname = '补货建议_' + batch.id + ($('fStore').value ? '_' + $('fStore').value : '') + '.xlsx';
  $('xBody').innerHTML = '<div style="padding:18px 0;text-align:center"><span class="spin"></span>正在生成导出文件（' + rows.length + ' 条）……</div>';
  openLayer('mExport');
  setTimeout(function () {
    $('xBody').innerHTML = '<div class="alert success">导出文件已生成，共 <b>' + rows.length + '</b> 条，与当前页面的批次和筛选条件一致。</div>' +
      '<div class="kv"><div class="k">批次</div><div>' + batch.id + '（参数 v' + batch.ver + '）</div><div class="k">筛选条件</div><div>' + (cond.join('，') || '无（全部建议）') + '</div><div class="k">文件</div><div>' + fname + '</div>' +
      '<div class="k">链接有效期</div><div>1 小时，至 <b>2026-12-20 16:47</b> 失效</div></div>' +
      '<div style="display:flex;gap:8px;margin-bottom:12px"><button class="btn primary" onclick="toast(\'原型：开始下载 ' + fname + '\')">下载文件</button><button class="btn" onclick="toast(\'已复制下载链接\')">复制链接</button><a class="btn" href="export-expired.html">原型：1 小时后打开链接</a></div>' +
      '<div class="small muted">文件中的列：门店编码、门店名称、商品编码、商品名称、当前库存、建议库存、建议补货量、调整后数量、状态；另加：日均预测需求、安全库存天数、补货周期、最小起订量，表头上方注明批次号与参数版本。 ' + tbd('R21', '导出文件在意图要求的列之外，增加计算依据四列，并在表头上方写批次号、参数版本、筛选条件、导出人和导出时间') + '</div>';
  }, 1200);
}

$('mask').onclick = closeLayers;
var demo = qs('demo');
if (demo === 'adjust-error') { var k = ITEMS.filter(function (it) { return it.moq >= 12 && S[it.key].status === '待确认'; })[0].key; openAdj(k); $('aQty').value = item(k).moq - 5; $('aSave').onclick(); }
if (demo === 'log') openLog(ITEMS.filter(function (it) { return S[it.key].log.length; })[0].key);
if (demo === 'export') openExport();
