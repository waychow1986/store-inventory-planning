/* 公共：顶栏、原型导览、待定标记、与计算先后关系的提示 */
function qs(name) { var m = new RegExp('[?&]' + name + '=([^&#]*)').exec(location.search); return m ? decodeURIComponent(m[1]) : ''; }
function $(id) { return document.getElementById(id); }
function esc(s) { return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/* 第 1 轮：意图没有写、原型先按推荐画出的规则，标“待定”，鼠标停留可看说明 */
function tbd(id, text) { return '<span class="tbd pending" title="' + esc(id + '（待定，推荐做法已画出）：' + text) + '">待定 ' + id + '</span>'; }

var NAV = [['params.html', '计划参数'], ['import.html', '参数导入'], ['batches.html', '计算批次'], ['suggestions.html', '补货建议']];
var PROTO_LINKS = [
  ['总览', [['index.html', '本次改动导览（场景清单）']]],
  ['单条保存前的影响预览', [
    ['params.html?demo=preview', '提交后先出影响预览（建议会变化）'],
    ['params.html?demo=preview-same', '预览：建议数量不变（0 条会变化）'],
    ['params.html?demo=preview-new', '预览：为缺少参数的门店商品新建参数'],
    ['params.html?demo=preview&ctx=running', '预览：有批次正在计算'],
    ['params.html?demo=preview&ctx=nobatch', '预览：还没有已完成的批次'],
    ['params.html?demo=preview&ctx=nosched', '预览：读不到定时规则'],
    ['params.html?demo=preview-fail', '预览：影响估算失败'],
    ['params.html?demo=conflict', '确认时参数已被他人修改'],
    ['params.html?demo=saved', '确认保存成功（含生效提示）'],
    ['params.html?demo=saved&ctx=running', '保存成功：有批次正在计算'],
    ['params.html?demo=nochange', '三项都没改：不出预览']]],
  ['导入前的影响预览', [
    ['import.html?state=preview', '校验通过 → 影响预览（96 个门店商品，可翻页）'],
    ['import.html?state=preview&ctx=running', '影响预览：有批次正在计算'],
    ['import.html?state=preview&ctx=nobatch', '影响预览：还没有已完成的批次'],
    ['import.html?state=conflict', '确认时参数已被他人修改'],
    ['import.html?state=success', '确认导入成功（含生效提示）'],
    ['import.html?state=cancelled', '在预览中取消'],
    ['import.html?state=errors', '有错误行（保持现状，不出预览）'],
    ['import.html?state=nochange', '全部与现值相同（保持现状）']]],
  ['事后追溯', [
    ['params.html?demo=history', '修改历史：首次被哪个批次用上'],
    ['batches.html', '计算批次：每批的参数版本（保持现状）'],
    ['batches.html?state=after-save', '保存后新建的第一批用上 v41'],
    ['batches.html?state=running', '有批次正在计算']]],
  ['已确认建议的复核标记', [
    ['suggestions.html', '最近成功批次：参数已变，建议复核'],
    ['suggestions.html?only=review', '只看需要复核的建议'],
    ['suggestions.html?batch=20261220-01', '较早批次：不显示标记'],
    ['suggestions.html?demo=export', '导出：文件不带标记']]]
];

function renderChrome(active, ver) {
  var here = location.pathname.split('/').pop() + location.search;
  if (active) {
    var h = '<div class="topbar"><div class="brand">库存计划系统</div><nav>';
    NAV.forEach(function (n) { h += '<a href="' + n[0] + '"' + (n[0] === active ? ' class="active"' : '') + '>' + n[1] + '</a>'; });
    h += '</nav><div class="user"><span>当前参数版本 <span class="ver-chip" id="topVer">v' + (ver || CUR_VERSION) + '</span></span><span>' + USERS.me + '（计划员）</span><a href="#" onclick="return false">退出</a></div></div>';
    document.body.insertAdjacentHTML('afterbegin', h);
  }
  var p = '<div id="proto"><div class="panel"><div class="note">原型导览（不是产品界面）：点下面的链接查看各画面与关键状态。带 <span class="tbd pending">待定</span> 标记的是意图没有写、原型先按推荐画出的规则，鼠标停留可看说明，等产品负责人决定。</div>';
  PROTO_LINKS.forEach(function (g) {
    p += '<h4>' + g[0] + '</h4>';
    g[1].forEach(function (l) { p += '<a href="' + l[0] + '"' + (l[0] === here ? ' class="cur"' : '') + '>' + l[1] + '</a>'; });
  });
  p += '</div><button class="tgl" type="button">原型导览</button></div><div id="toast"></div>';
  document.body.insertAdjacentHTML('beforeend', p);
  document.querySelector('#proto .tgl').onclick = function () { $('proto').classList.toggle('open'); };
}
function setTopVer(v) { var e = $('topVer'); if (e) e.textContent = 'v' + v; }

function toast(msg, type, ms) {
  var t = document.createElement('div'); t.className = 'toast ' + (type || ''); t.innerHTML = msg;
  $('toast').appendChild(t); setTimeout(function () { t.remove(); }, ms || 3200);
}
function openLayer(id) { $('mask').classList.add('open'); $(id).classList.add('open'); }
function closeLayers() { $('mask').classList.remove('open'); document.querySelectorAll('.modal.open,.drawer.open').forEach(function (e) { e.classList.remove('open'); }); }

function pager(total, page, size, onGo, scope) {
  var pages = Math.max(1, Math.ceil(total / size));
  var h = '<div>共 ' + total + ' 条，每页 ' + size + ' 条</div><div class="pages">';
  for (var i = 1; i <= pages; i++) {
    if (pages > 8 && i > 3 && i < pages - 1 && Math.abs(i - page) > 1) { if (i === 4 || i === pages - 2) h += '<span>…</span>'; continue; }
    h += i === page ? '<span class="cur">' + i + '</span>' : '<a href="#" data-p="' + i + '">' + i + '</a>';
  }
  h += '</div>';
  setTimeout(function () {
    document.querySelectorAll((scope || '') + ' .pager [data-p]').forEach(function (a) { a.onclick = function (e) { e.preventDefault(); onGo(+a.getAttribute('data-p')); }; });
  });
  return h;
}
function storeOptions(all) { var h = '<option value="">' + (all || '全部门店') + '</option>'; STORES.forEach(function (s) { h += '<option value="' + s[0] + '">' + s[0] + ' ' + s[1] + '</option>'; }); return h; }

/* 场景开关：ctx=running（有批次在计算）| queued（排队中）| nobatch（还没有成功批次）| nosched（读不到定时规则） */
var CTX = qs('ctx');
var RUNNING = CTX === 'running' ? { id: '20261220-03', status: '计算中', ver: 40 } : (CTX === 'queued' ? { id: '20261220-03', status: '排队中', ver: 40 } : null);

/* 与计算先后关系的提示。mode: 'preview'（保存前）或 'saved'（保存成功后，newVer 为新版本号） */
function timingHtml(mode, newVer) {
  var verTxt = mode === 'saved' ? '新参数版本 <b>v' + newVer + '</b>' : '新参数（确认后生成新的参数版本，当前为 v' + CUR_VERSION + '）';
  var li = [];
  if (RUNNING) {
    li.push('批次 <b>' + RUNNING.id + '</b> 正在' + RUNNING.status.replace('中', '') + '，使用参数版本 <b>v' + RUNNING.ver + '</b>。<b>新参数不影响这一批，从之后新建的批次开始生效。</b>');
  } else {
    li.push('当前没有批次在排队或计算中。');
  }
  li.push(verTxt + '从' + (mode === 'saved' ? '' : '保存') + '之后新建的第一个计算批次开始生效（定时或手动触发都算）。');
  if (CTX === 'nosched') {
    li.push('<span style="color:#b45309">暂时无法获取下一次定时计算时间。</span>');
  } else {
    li.push('下一次定时计算：<b>' + NEXT_SCHEDULE + '</b>（每天 02:00）。' + (RUNNING ? '<span class="muted">如果到时批次 ' + RUNNING.id + ' 仍在计算，这次定时计算会被跳过。</span> ' + tbd('R11', '有批次在计算时，提示中补一句：到下一次定时计算时该批仍未完成，这次定时计算会被跳过（现有批次互斥规则）') : ''));
  }
  li.push('保存参数不会自动开始计算。<a href="batches.html">去计算批次</a>');
  return '<div class="timing"><h3>' + (mode === 'saved' ? '新参数什么时候生效' : '与计算的先后') + '</h3><ul><li>' + li.join('</li><li>') + '</li></ul></div>';
}
