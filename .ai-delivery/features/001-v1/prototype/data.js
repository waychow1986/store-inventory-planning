/* 原型用的写死数据：10 个门店 × 30 个商品 = 300 个门店商品，其中 4 个故意不设参数。
   所有数字由下面的确定性函数生成，补货建议按意图中的公式现算，前后页面一致。 */
var STORES = [
  ['S001','上海徐汇店'],['S002','上海浦东店'],['S003','上海静安店'],['S004','杭州西湖店'],['S005','杭州滨江店'],
  ['S006','南京新街口店'],['S007','苏州园区店'],['S008','宁波鄞州店'],['S009','无锡梁溪店'],['S010','合肥蜀山店']
];
var PRODUCTS = [
  ['P001','纯牛奶 250ml×12'],['P002','酸奶 原味 1kg'],['P003','全麦吐司 400g'],['P004','鸡蛋 30枚'],['P005','东北大米 5kg'],
  ['P006','花生油 5L'],['P007','生抽酱油 500ml'],['P008','挂面 1kg'],['P009','速冻水饺 1kg'],['P010','矿泉水 550ml×24'],
  ['P011','橙汁 1L'],['P012','可乐 330ml×6'],['P013','薯片 原味 135g'],['P014','苏打饼干 400g'],['P015','巧克力 黑 100g'],
  ['P016','抽纸 3层×10包'],['P017','洗衣液 2kg'],['P018','洗洁精 1.5kg'],['P019','牙膏 120g'],['P020','洗发水 750ml'],
  ['P021','沐浴露 750ml'],['P022','卫生巾 日用 10片'],['P023','垃圾袋 3卷'],['P024','保鲜膜 30m'],['P025','电池 5号×4'],
  ['P026','咖啡 速溶 30条'],['P027','绿茶 250g'],['P028','燕麦片 1kg'],['P029','蜂蜜 500g'],['P030','坚果礼盒 750g']
];
var MISSING = { 'S003-P017':1, 'S005-P022':1, 'S008-P009':1, 'S010-P030':1 };
var USERS = { me: '张敏', other: '李卫东' };
var CUR_VERSION = 38;

function rnd(a, b) { var x = Math.sin(a * 131.7 + b * 17.31 + 7.7) * 10000; return x - Math.floor(x); }
function storeName(c) { for (var i = 0; i < STORES.length; i++) if (STORES[i][0] === c) return STORES[i][1]; return c; }
function prodName(c) { for (var i = 0; i < PRODUCTS.length; i++) if (PRODUCTS[i][0] === c) return PRODUCTS[i][1]; return c; }

/* 一个门店商品的所有数据 */
function buildItems() {
  var items = [];
  for (var s = 0; s < STORES.length; s++) for (var p = 0; p < PRODUCTS.length; p++) {
    var key = STORES[s][0] + '-' + PRODUCTS[p][0];
    var hasParam = !MISSING[key];
    var safety = 3 + Math.floor(rnd(s, p) * 12);            // 3..14
    var cycle = [3, 5, 7, 7, 10, 14][Math.floor(rnd(p, s + 3) * 6)];
    var moq = [0, 6, 12, 12, 24, 48][Math.floor(rnd(s + 9, p + 2) * 6)];
    var base = 4 + Math.floor(rnd(p + 1, 1) * 40);
    var factor = 0.6 + rnd(s + 1, 2) * 0.9;
    var fc = [];
    for (var d = 0; d < 30; d++) fc.push(Math.max(0, Math.round(base * factor * (0.75 + rnd(s * 31 + p, d) * 0.5))));
    var stock = Math.floor(rnd(s + 5, p + 11) * base * factor * 14);
    items.push({ key: key, store: STORES[s][0], storeName: STORES[s][1], prod: PRODUCTS[p][0], prodName: PRODUCTS[p][1],
      hasParam: hasParam, safety: safety, cycle: cycle, moq: moq, stock: stock, fc: fc,
      updatedBy: rnd(s, p + 50) > 0.5 ? USERS.me : USERS.other,
      updatedAt: '2026-12-' + (10 + Math.floor(rnd(s + 2, p + 7) * 10)) + ' ' + (9 + Math.floor(rnd(s, p + 3) * 9)) + ':' + String(Math.floor(rnd(p, s + 9) * 60)).padStart(2, '0') });
  }
  return items;
}

/* 意图中的公式：日均 = 未来补货周期天预测之和 ÷ 补货周期；建议库存 = 日均 ×（安全天数 + 补货周期）向上取整；
   补货量 = 建议库存 − 当前库存，≤0 取 0，0 < x < 起订量 取起订量 */
function calc(it) {
  var sum = 0; for (var d = 0; d < it.cycle; d++) sum += it.fc[d];
  var avg = sum / it.cycle;
  var sug = Math.floor((sum * (it.safety + it.cycle) + it.cycle - 1) / it.cycle);
  var raw = sug - it.stock, rep = raw <= 0 ? 0 : (raw < it.moq ? it.moq : raw);
  return { sum: sum, avg: avg, sug: sug, raw: raw, rep: rep };
}

/* 批次（倒序） */
var BATCHES = [
  { id: '20261220-02', trig: '手动', by: USERS.me, status: '成功', start: '2026-12-20 10:32:05', end: '2026-12-20 10:33:41', ver: 38, missing: 4, count: 296 },
  { id: '20261220-01', trig: '定时', status: '成功', start: '2026-12-20 02:00:00', end: '2026-12-20 02:01:38', ver: 37, missing: 4, count: 296 },
  { id: '20261219-03', trig: '定时', status: '已跳过', start: '2026-12-19 02:00:00', end: '', ver: null, missing: null, count: null, note: '批次 20261219-02 仍在计算，本次定时计算未执行' },
  { id: '20261219-02', trig: '手动', by: USERS.other, status: '成功', start: '2026-12-19 01:58:12', end: '2026-12-19 02:03:09', ver: 36, missing: 5, count: 295 },
  { id: '20261218-02', trig: '手动', by: USERS.other, status: '失败', start: '2026-12-18 17:40:31', end: '2026-12-18 17:41:02', ver: 36, missing: 5, count: null, note: '计算未完成，本批没有产生补货建议，请重新触发计算' },
  { id: '20261218-01', trig: '定时', status: '成功', start: '2026-12-18 02:00:00', end: '2026-12-18 02:01:45', ver: 35, missing: 5, count: 295 },
  { id: '20261217-01', trig: '定时', status: '成功', start: '2026-12-17 02:00:00', end: '2026-12-17 02:01:40', ver: 33, missing: 6, count: 294 },
  { id: '20261216-01', trig: '定时', status: '成功', start: '2026-12-16 02:00:00', end: '2026-12-16 02:01:52', ver: 31, missing: 6, count: 294 },
  { id: '20261215-01', trig: '定时', status: '成功', start: '2026-12-15 02:00:00', end: '2026-12-15 02:01:37', ver: 30, missing: 7, count: 293 }
];
var SUCCESS_BATCHES = BATCHES.filter(function (b) { return b.status === '成功'; });
function findBatch(id) { for (var i = 0; i < BATCHES.length; i++) if (BATCHES[i].id === id) return BATCHES[i]; return null; }

/* 参数版本记录（用于顶部与导入记录） */
var VERSIONS = [
  { v: 38, at: '2026-12-20 10:15:22', by: USERS.me, src: '单条保存', note: 'S001 上海徐汇店 / P004 鸡蛋 30枚' },
  { v: 37, at: '2026-12-19 16:48:03', by: USERS.me, src: '导入', note: '参数调整_1219.xlsx，120 行' },
  { v: 36, at: '2026-12-18 15:02:44', by: USERS.other, src: '单条保存', note: 'S006 南京新街口店 / P012 可乐 330ml×6' }
];
