/* 公共：顶栏、原型导览、提示、弹窗、分页 */
function qs(name) { var m = new RegExp('[?&]' + name + '=([^&#]*)').exec(location.search); return m ? decodeURIComponent(m[1]) : ''; }
function $(id) { return document.getElementById(id); }
function esc(s) { return String(s == null ? '' : s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/* 第 2 轮：R1～R24 产品负责人已全部按推荐决定，标记改为“已定” */
function tbd(id, text) { return '<span class="tbd done" title="' + esc(id + '（已定，第 2 轮按推荐）：' + text) + '">已定 ' + id + '</span>'; }

var NAV = [['params.html', '计划参数'], ['import.html', '参数导入'], ['batches.html', '计算批次'], ['suggestions.html', '补货建议']];
var PROTO_LINKS = [
  ['登录', [['index.html', '登录页'], ['index.html?state=error', '登录失败'], ['index.html?state=expired', '会话已过期，需重新登录']]],
  ['计划参数', [['params.html', '参数列表（300 个门店商品）'], ['params.html?filter=missing', '只看缺少参数的 4 个'], ['params.html?state=nomatch', '查找无结果'], ['params.html?demo=edit-error', '编辑：保存校验失败'], ['params.html?demo=create', '为缺少参数的门店商品新建参数'], ['params.html?demo=saved', '保存成功（版本 +1）'], ['params.html?demo=history', '查看修改历史']]],
  ['参数导入', [['import.html', '选择文件'], ['import.html?state=validating', '校验中'], ['import.html?state=errors', '校验不通过（逐行列出全部错误）'], ['import.html?state=badtype', '文件类型不对'], ['import.html?state=emptyfile', '文件为空'], ['import.html?state=missingcol', '缺少必需的列'], ['import.html?state=success', '导入成功（一次生效）']]],
  ['计算批次', [['batches.html', '批次列表（含成功 / 失败 / 已跳过）'], ['batches.html?state=running', '有批次在计算中（再次触发被拒）'], ['batches.html?state=empty', '首次部署，还没有批次']]],
  ['补货建议', [['suggestions.html', '默认：最近一个成功批次'], ['suggestions.html?batch=20261219-02', '切换到较早批次（只读）'], ['suggestions.html?demo=adjust-error', '调整数量：校验失败'], ['suggestions.html?demo=log', '查看调整记录'], ['suggestions.html?demo=export', '导出：生成下载链接'], ['suggestions.html?state=nomatch', '筛选无结果'], ['suggestions.html?state=empty', '还没有成功批次'], ['export-expired.html', '下载链接已失效']]]
];

function renderChrome(active) {
  var here = location.pathname.split('/').pop() + location.search;
  if (active) {
    var h = '<div class="topbar"><div class="brand">库存计划系统</div><nav>';
    NAV.forEach(function (n) { h += '<a href="' + n[0] + '"' + (n[0] === active ? ' class="active"' : '') + '>' + n[1] + '</a>'; });
    h += '</nav><div class="user"><span>当前参数版本 <span class="ver-chip">v' + CUR_VERSION + '</span></span><span>' + USERS.me + '（计划员）</span><a href="index.html">退出</a></div></div>';
    document.body.insertAdjacentHTML('afterbegin', h);
  }
  var p = '<div id="proto"><div class="panel"><div class="note">原型导览（不是产品界面）：点下面的链接查看各画面与关键状态。带 <span class="tbd done">已定</span> 标记的是意图没有写、产品负责人在第 2 轮已决定（R1～R24 按推荐）的规则，鼠标停留可看说明。</div>';
  PROTO_LINKS.forEach(function (g) {
    p += '<h4>' + g[0] + '</h4>';
    g[1].forEach(function (l) { p += '<a href="' + l[0] + '"' + (l[0] === here ? ' class="cur"' : '') + '>' + l[1] + '</a>'; });
  });
  p += '</div><button class="tgl" type="button">原型导览</button></div><div id="toast"></div>';
  document.body.insertAdjacentHTML('beforeend', p);
  document.querySelector('#proto .tgl').onclick = function () { $('proto').classList.toggle('open'); };
}

function toast(msg, type, ms) {
  var t = document.createElement('div'); t.className = 'toast ' + (type || ''); t.innerHTML = msg;
  $('toast').appendChild(t); setTimeout(function () { t.remove(); }, ms || 3200);
}
function openLayer(id) { $('mask').classList.add('open'); $(id).classList.add('open'); }
function closeLayers() { $('mask').classList.remove('open'); document.querySelectorAll('.modal.open,.drawer.open').forEach(function (e) { e.classList.remove('open'); }); }

function pager(total, page, size, onGo) {
  var pages = Math.max(1, Math.ceil(total / size));
  var h = '<div>共 ' + total + ' 条，每页 ' + size + ' 条</div><div class="pages">';
  for (var i = 1; i <= pages; i++) {
    if (pages > 8 && i > 3 && i < pages - 1 && Math.abs(i - page) > 1) { if (i === 4 || i === pages - 2) h += '<span>…</span>'; continue; }
    h += i === page ? '<span class="cur">' + i + '</span>' : '<a href="#" data-p="' + i + '">' + i + '</a>';
  }
  h += '</div>';
  setTimeout(function () {
    document.querySelectorAll('.pager [data-p]').forEach(function (a) { a.onclick = function (e) { e.preventDefault(); onGo(+a.getAttribute('data-p')); }; });
  });
  return h;
}
function storeOptions(all) { var h = '<option value="">' + (all || '全部门店') + '</option>'; STORES.forEach(function (s) { h += '<option value="' + s[0] + '">' + s[0] + ' ' + s[1] + '</option>'; }); return h; }
