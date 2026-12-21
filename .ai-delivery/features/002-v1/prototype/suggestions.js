/* 补货建议页：最近成功批次的“参数已变，建议复核”标记；较早批次与导出不带标记 */
renderChrome('suggestions.html');
var ITEMS = buildItems();
var batch = findBatch(qs('batch')) || LATEST;
var isLatest = batch.id === LATEST.id;
var F = { store: '', prod: '', status: '', review: qs('only') === 'review' }, page = 1;
var key = qs('key');
if (key) { F.store = key.slice(0, 4); F.prod = key.slice(5); }
if (qs('store')) F.store = qs('store');

$('fBatch').innerHTML = SUCCESS_BATCHES.map(function (b) { return '<option value="' + b.id + '"' + (b.id === batch.id ? ' selected' : '') + '>' + b.id + ' · ' + b.trig + ' · 参数版本 v' + b.ver + (b.id === LATEST.id ? '（最近）' : '') + '</option>'; }).join('');
$('fBatch').onchange = function () { location.href = 'suggestions.html?batch=' + this.value; };

var SUGS = ITEMS.filter(function (it) { return it.hasParam; }).map(function (it) {
  var p = isLatest ? batchParams(it) : [it.safety, it.cycle, it.moq];
  var c = calcWith(it, p);
  var st = isLatest ? sugStatus(it) : (rnd(+it.key.slice(1, 4), +it.key.slice(-3) + 9) < 0.7 ? '已确认' : '待确认');
  var adj = st === '已调整' ? c.rep + 12 : null;
  return { it: it, p: p, c: c, status: st, adj: adj, review: isLatest && needsReview(it, batch) };
});
var CNT = { all: SUGS.length, ok: 0, adj: 0, wait: 0, review: 0 };
SUGS.forEach(function (s) { if (s.status === '已确认') CNT.ok++; else if (s.status === '已调整') CNT.adj++; else CNT.wait++; if (s.review) CNT.review++; });

function reviewTag(s) {
  var c = CHANGED_AFTER[s.it.key];
  var tip = '本批使用参数版本 v' + batch.ver + '；这个门店商品的参数在之后被修改过（最近一次：v' + c.ver + '，2026-12-20 14:10，' + USERS.me + '，导入 参数调整_1220a.xlsx）' + (c.same ? '，现值与本批所用参数相同，但仍算修改过' : '') + '。确认数量和“已确认”状态不变。';
  return '<span class="review" title="' + esc(tip) + '">参数已变，建议复核</span>';
}
function render() {
  var h = '';
  if (!isLatest) h += '<div class="alert info">这是较早的批次，只能查看和导出，不能确认或调整。较早批次不显示“参数已变，建议复核”。</div>';
  h += '<div class="card"><div class="stats">' +
    '<div class="s"><div class="k">批次</div><div class="v">' + batch.id + '</div><div class="small muted">' + batch.trig + ' · 完成于 ' + batch.end + '</div></div>' +
    '<div class="s"><div class="k">参数版本</div><div class="v">v' + batch.ver + '</div>' + (isLatest ? '<div class="small muted">当前参数版本 v' + CUR_VERSION + '</div>' : '') + '</div>' +
    '<div class="s"><div class="k">建议条数</div><div class="v">' + CNT.all + '</div></div>' +
    '<div class="s"><div class="k">缺少参数</div><div class="v">' + batch.missing + '</div></div>' +
    '<div class="s"><div class="k">待确认 / 已调整 / 已确认</div><div class="v">' + CNT.wait + ' / ' + CNT.adj + ' / ' + CNT.ok + '</div></div>' +
    (isLatest ? '<div class="s"><div class="k">参数已变，建议复核</div><div class="v" style="color:#b45309">' + CNT.review + '</div><div class="small"><a href="#" id="lnkReview">只看这些</a> ' +
      tbd('R9', '批次概要显示“参数已变，建议复核”的条数，并可一键只看这些建议（筛选）') + '</div></div>' : '') +
    '</div></div>';
  h += '<div class="card"><div class="filters" style="margin-bottom:12px"><label>门店</label><select id="fStore">' + storeOptions() + '</select>' +
    '<label>商品</label><input type="text" id="fProd" placeholder="商品编码或名称" style="width:170px">' +
    '<label>状态</label><select id="fStatus"><option value="">全部</option><option>待确认</option><option>已调整</option><option>已确认</option></select>' +
    (isLatest ? '<label><input type="checkbox" id="fReview"> 只看参数已变、建议复核的</label>' : '') +
    '<button class="btn primary" id="btnQ">查询</button><button class="btn" id="btnR">重置</button><span style="flex:1"></span>' +
    (isLatest ? '<button class="btn" onclick="toast(\'原型：批量确认（保持现状）\')">批量确认</button>' : '') + '<button class="btn" id="btnX">导出</button></div>';
  h += '<div class="table-wrap"><table class="grid"><thead><tr><th>门店</th><th>商品</th><th class="num">当前库存</th><th class="num">日均预测需求</th><th class="num">安全库存天数</th><th class="num">补货周期</th><th class="num">最小起订量</th><th class="num">建议库存</th><th class="num">建议补货量</th><th class="num">调整后数量</th><th>状态</th><th>操作</th></tr></thead><tbody id="tb"></tbody></table></div><div class="pager" id="pg"></div></div>';
  $('body').innerHTML = h;
  $('fStore').value = F.store; $('fProd').value = F.prod; $('fStatus').value = F.status; if ($('fReview')) $('fReview').checked = F.review;
  $('btnQ').onclick = function () { F.store = $('fStore').value; F.prod = $('fProd').value.trim(); F.status = $('fStatus').value; F.review = $('fReview') ? $('fReview').checked : false; page = 1; rows(); };
  $('btnR').onclick = function () { F = { store: '', prod: '', status: '', review: false }; page = 1; render(); };
  if ($('lnkReview')) $('lnkReview').onclick = function (e) { e.preventDefault(); F = { store: '', prod: '', status: '', review: true }; page = 1; render(); };
  $('btnX').onclick = openExport;
  rows();
}
function rows() {
  var list = SUGS.filter(function (s) {
    if (F.store && s.it.store !== F.store) return false;
    if (F.prod && s.it.prod.indexOf(F.prod) < 0 && s.it.prodName.indexOf(F.prod) < 0) return false;
    if (F.status && s.status !== F.status) return false;
    if (F.review && !s.review) return false;
    return true;
  });
  var size = 50;
  if (!list.length) { $('tb').innerHTML = '<tr><td colspan="12"><div class="empty"><div class="icon">⌕</div>没有符合条件的建议</div></td></tr>'; $('pg').innerHTML = ''; return; }
  $('tb').innerHTML = list.slice((page - 1) * size, page * size).map(function (s) {
    var tagc = s.status === '已确认' ? 'green' : s.status === '已调整' ? 'orange' : 'gray';
    var op = !isLatest || s.status === '已确认' ? '<span class="muted">—</span>' : '<button class="btn link">调整</button><button class="btn link">确认</button>';
    if (s.review) op = '<a href="params.html?' + (s.it.key === 'S001-P004' ? 'demo=history' : '') + '">参数历史</a>';
    return '<tr' + (key && s.it.key === key ? ' class="hl"' : '') + '><td>' + s.it.store + ' ' + s.it.storeName + '</td><td>' + s.it.prod + ' ' + s.it.prodName + '</td><td class="num">' + s.it.stock + '</td><td class="num">' + s.c.avg.toFixed(2) + '</td>' +
      '<td class="num">' + s.p[0] + '</td><td class="num">' + s.p[1] + '</td><td class="num">' + s.p[2] + '</td><td class="num">' + s.c.sug + '</td><td class="num">' + s.c.rep + '</td><td class="num">' + (s.adj == null ? '—' : s.adj) + '</td>' +
      '<td><span class="tag ' + tagc + '">' + s.status + '</span>' + (s.review ? reviewTag(s) : '') + '</td><td>' + op + '</td></tr>';
  }).join('');
  $('pg').innerHTML = pager(list.length, page, size, function (p) { page = p; rows(); });
  if (isLatest && !$('r10')) $('pg').firstChild.insertAdjacentHTML('beforeend', ' <span id="r10">' + tbd('R10', '鼠标停在“参数已变，建议复核”上，说明本批所用参数版本、之后最近一次修改（版本、时间、人、来源）；行上提供“参数历史”入口') + '</span>');
}
function openExport() {
  $('xBody').innerHTML = '<div class="alert success">已生成导出文件 <b>补货建议_' + batch.id + '.xlsx</b>（' + SUGS.length + ' 条）。</div>' +
    '<div><a href="#" onclick="toast(\'原型：开始下载\');return false">点这里下载</a> <span class="small muted">链接 60 分钟内有效</span></div>' +
    '<div class="small muted" style="margin-top:12px">文件内容与格式保持现状：不包含“参数已变，建议复核”标记，状态列仍为“已确认”等原有取值。</div>';
  openLayer('mExport');
}
$('mask').onclick = closeLayers;
render();
if (qs('demo') === 'export') openExport();
