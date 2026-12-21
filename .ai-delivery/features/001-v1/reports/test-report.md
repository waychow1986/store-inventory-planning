# 测试报告：库存计划与补货系统（第一期）· 第 9 步独立核验（第 1 轮，全量）

- 测试环境：`AIDH_SERVICE_WEB_URL`（web，对外）；api 不对外，只经 web 的 `/api/` 访问。候选提交 `2329ff891c04`。
- 身份：计划员 `e2e-planner-a`（测试计划员甲）、`e2e-planner-b`（测试计划员乙），口令取自 `AIDH_SECRET_E2E_PLANNER_A_PASSWORD`/`_B_PASSWORD`；造数入口令牌 `AIDH_SECRET_TEST_SUPPORT_TOKEN`（只用于编码计划 7.3 表中列出的条目）。报告与证据中不出现任何口令或令牌值。
- 方法：Playwright 1.65.1 + Chromium，临时脚本放在 `/tmp/qa/s/`（仓库外），桌面 1440×900、手机 390×844；页面操作为主，纯数据规则辅以页面会话内调用公开接口（`/api/...`），接口返回存为证据。原型截图（`prototype/` 用 file:// 打开）用于逐屏对照。
- 范围：`verificationScope = full`，`recheck.round = 1`、无 `items`，本轮验全部条目。
- 环境起点：平台已在本环境运行过端到端用例，已有批次 20261221-01～16（含 1 个定时成功、1 个已跳过、1 个超时失败），参数版本 v13。

## 要判定的条目

- 意图验收标准：AC1～AC21（规格 8.1 的细化一并判定）。
- 规格新增验收标准：AC-101～AC-110。
- 规格观感检查点：LF-001～LF-019。

## 进度

- 已验：全部 50 条——AC1～AC21、AC-101～AC-110、LF-001～LF-019，结论都已写入。
- 剩余：无。
- 下一步：提交结果信封（done）。
- 环境改动：已清理（见“汇总”）。

## 逐条结论

### AC1 参数页查看、查找、修改后显示新值（含规格 AC1 细化）

- 考什么：参数页列出门店商品三项参数，可按门店、商品、参数状态查找；保存后列表显示新值；缺少参数的行可“设置参数”；没有删除入口；三项都没变时提示“没有改动”、版本不变。
- 预期：S003+“牛奶”只出 S003-P001；“P017”命中 10 个门店；“只看缺少参数”出 4 行；保存后版本 +1，列表显示新值、最后修改人与时间；未改动保存提示“没有改动”，版本不变。
- 实际：S003+“牛奶”→ 只有 S003 P001 纯牛奶一行；全部门店+“P017”→ 10 行；“查看缺少参数”→ S003-P017、S005-P022、S008-P009、S010-P030 四行，标“缺少参数，不参与计算”，操作为“设置参数”；S009-P029 保存 0/1/5 后版本 v14→v15，再保存 60/30/0 → v16，列表行显示新值、修改人“测试计划员甲”和时间，刷新后仍为新值；三项不变再保存 → “没有改动，未保存。参数版本不变。”，版本仍 v15；列表操作列只有“编辑”“历史”/“设置参数”，无删除。
- 结论：**达标（met）**
- 证据：`evidence/AC1-AC2-AC3-params-log.txt`、`evidence/AC1-01-search-store-keyword.png`、`evidence/AC1-02-search-keyword-code.png`、`evidence/AC1-03-saved-new-value.png`、`evidence/AC1-04-no-change.png`、`evidence/LF-004-AC1-missing-filter.png`、`evidence/LF-003-params-1440.png`
- 说明：本轮首次执行脚本时中途出错，S009-P029 已被保存为 60/30/0（v14，见历史），之后已按历史中的原值 10/7/12 保存回去（v17）。

### AC2 保存参数时的校验（含规格 AC2 细化）

- 考什么：三项任一越界、为负、为空、不是整数时整次不保存，字段下方写字段名、原因、允许范围，顶部提示“保存不成功，请修改标红的字段。参数保持原值。”；参数、版本、历史都不变；绕过页面直接提交同样被拒绝（SP-3）。
- 预期（界限两侧）：61/0/-1、-1/31/1.5、空/空/空、7.5/abc/1e2、空格/10.0/全角０ 均不保存；10.0 视为整数 10（编码计划 3.4）；60/30/0 与 0/1/5 可保存。
- 实际：五组无效输入弹框都不关闭，出错字段 `aria-invalid=true` 标红，字段下方分别显示“安全库存天数需在 0～60 之间（允许 0～60 的整数）”“补货周期需在 1～30 之间（允许 1～30 的整数）”“最小起订量不能为负数（允许不小于 0 的整数）”“…不能为空”“…必须是整数（允许…的整数）”；顶部提示语一致；之后版本仍 v14、值不变、历史条数 1→1。接口直接提交 61、0、31、-1、7.5、"5"、null、true 都返回 400 及对应字段错误；不存在的门店返回 404。边界 60/30/0、0/1/5 保存成功。
- 结论：**达标（met）**
- 证据：`evidence/AC1-AC2-AC3-params-log.txt`、`evidence/AC2-01-invalid-1.png`～`evidence/AC2-05-invalid-5.png`

### AC3 修改历史（含规格 AC3 细化）

- 考什么：每次保存成功新增一条历史，显示修改人、时间、改前、改后、来源、参数版本，倒序；新建的改前显示“（空）”。
- 预期：S009-P029 三次保存后历史 3 条，倒序；S010-P030 新建后 1 条，改前“（空）”。
- 实际：S009-P029 抽屉“按时间倒序，共 3 条”，每条有时间、“测试计划员甲”、“单条保存”、v16/v15/v14，以及“改前（划线）→ 改后（加粗）”；无效保存没有新增。S010-P030 设置参数 6/9/40 后历史 1 条：v18，三项均为“（空） → 新值”；接口 `before: null`。导入产生的历史见 AC5。
- 结论：**达标（met）**
- 证据：`evidence/AC3-01-LF-006-history.png`、`evidence/AC3-02-history-create-empty-before.png`、`evidence/AC3-history-S009-P029.json`、`evidence/AC3-history-S010-P030-create.json`、`evidence/AC10-AC11-AC17-calc-log.txt`

### AC7 每天 02:00 定时触发出现定时批次

- 考什么：无需人操作，到 02:00 批次列表出现触发方式为“定时”的新批次。
- 预期：PowerJob 中任务表达式为每天 02:00，下一次触发时刻为下一个北京时间 02:00；由 PowerJob 派发的定时运行在批次列表出现“定时”批次并完成。
- 实际：`/api/schedule` 返回 `registered:true, enabled:true, cron "0 0 2 * * ?", nextTriggerAt "2026-12-22T02:00:00+08:00"`，批次页写“定时计算：每天 02:00 自动计算”；经造数入口 `scheduled-trigger`（编码计划 7.3：经 PowerJob `runJob` 派发，走与 02:00 相同的处理器）后，批次列表新增 20261221-21“定时”“成功”，参数版本 v21，297 条建议，批次总数 20→21。
- 结论：**达标（met）**，依赖假设。
- 假设：本会话无法等到真实的 02:00（会话时间约 10:30，下一次为次日 02:00）；按编码计划 7.3/7.4 约定的观察点，以 PowerJob 算出的下一次触发时刻（北京时间 02:00）与经 PowerJob 真实派发的同一处理器运行作为证据，假设到点时 PowerJob 按此时刻派发。
- 证据：`evidence/AC12-AC18-AC7-log.txt`、`evidence/AC7-scheduled-batch-row.png`

### AC8 手动触发、后台运行、状态更新（含规格 AC8 细化）

- 考什么：先弹确认框（参数版本、缺少参数数）；确认后列表立即出现新批次，不需等待；状态变为成功/失败；停在批次页 10 秒内自动更新，刷新后为最新状态。
- 实际：确认框显示“参数版本 v17（开始计算时锁定…）、参与计算 296 个门店商品、缺少参数 4 个…去设置”；点“开始计算”后约 0.34 秒列表第一行即为新批次 20261221-17，提示“已创建批次 20261221-17，正在后台计算。你可以继续其他操作。”；不点刷新，9 秒内该行变为“成功”，刷新后仍为“成功”。新批次出现时状态已是“计算中”（排队到计算在 1 秒内完成，显示与实际状态一致）。
- 结论：**达标（met）**
- 证据：`evidence/AC8-B1-trigger-dialog.png`、`evidence/AC8-B1-after-trigger.png`、`evidence/AC8-B1-auto-refreshed.png`、`evidence/AC10-AC11-AC17-calc-log.txt`

### AC9 批次列表的列（含规格 AC9 细化）

- 考什么：每批显示批次号、触发方式（定时 / 手动·触发人）、状态、开始时间、完成时间、参数版本、缺少参数数、建议条数；失败附原因、已跳过附“批次 X 仍在计算，本次定时计算未执行”且版本、缺少参数、建议条数为“—”；按开始时间倒序分页、全部保留。
- 实际：表头“批次号、触发方式、状态、开始计算时间、完成时间、参数版本、缺少参数、建议条数、操作”；手动显示“手动 · 测试计划员甲”，定时显示“定时”；失败行附“计算超时未完成，本批没有产生补货建议，请重新触发计算”（红字），已跳过行附“批次 20261221-19 仍在计算，本次定时计算未执行”，其余列为“—”；“共 23 条，每页 20 条”，第 2 页按开始时间倒序续列（含被调早开始时间的失败批次）。
- 结论：**达标（met）**
- 证据：`evidence/AC9-batch-list-1440.png`、`evidence/AC9-01-page1-bottom-pagination.png`、`evidence/AC9-02-LF-011-page2-failed-rows.png`、`evidence/AC18-03-LF-011-skipped-row.png`、`evidence/AC9-pagination-log.txt`

### AC10 建议库存与补货量按公式计算

- 考什么：成功批次中每个有参数的门店商品各一条建议，数值与手算一致。
- 方法：批次开始前取全部参数快照；对批次中每一条建议，经公开观察点 `/api/store-products/{s}/{p}/inputs?from=批次开始日&days=补货周期` 取当前库存与逐日预测，独立按公式计算：日均 = 预测和 ÷ 周期；建议库存 = ceil(日均 ×（安全天数 + 周期））；补货量 = 建议库存 − 库存，≤0 取 0，0<x<起订量取起订量。
- 手算样例：B2 的 S009-P029（20/10/50，库存 93，10 天预测和 342）：日均 34.2，建议库存 = ceil(34.2×30)=1026，补货量 = 933 —— 页面/接口为 1026、933；S010-P030（6/9/40，库存 49，9 天和 257）：ceil(257×15/9=428.33)=429，补货量 380 —— 一致。
- 实际：批次 20261221-17（v17）296 条、20261221-18（v19）297 条、20261221-19（v19）297 条、20261221-21（v21）297 条，逐条比对建议库存、补货量、当前库存、预测和、日均（2 位）、按起订量补足标志与三项参数，全部一致，无重复、无遗漏、无多余。
- 结论：**达标（met）**
- 证据：`evidence/AC10-AC11-AC17-calc-log.txt`、`evidence/AC10-B1-sample-suggestions.json`、`evidence/AC12-AC18-AC7-log.txt`

### AC11 修改参数后下一批使用新值

- 实际：S009-P029 改为 20/10/50（v18→v19）后手动触发 20261221-18：批次参数版本 v19，S009-P029 建议的参数为 20/10/50，建议库存 1026、补货量 933，与按新值手算一致。
- 结论：**达标（met）**
- 证据：`evidence/AC10-AC11-AC17-calc-log.txt`、`evidence/AC11-B2-trigger-dialog.png`、`evidence/AC9-batch-list-1440.png`

### AC12 计算开始后修改/导入参数不影响本批

- 方法：用造数入口 `calc-hold`（编码计划 7.3）让批次停在“计算中”。
- 实际：20261221-19 锁定 v19 并进入“计算中”后，单条保存 S009-P029 为 25/12/60（v19→v20），再导入 CSV 修改 S001-P001、S002-P002（APPLIED，v20→v21）；解除暂停后该批成功，参数版本仍 v19；297 条建议按 v19 快照逐条比对全部一致，S009-P029 仍为 20/10/50、S001-P001 为 11/5/48、S002-P002 为 6/10/12。之后开始的定时批次 20261221-21 使用 v21，三者分别为 25/12/60、14/7/49、8/11/19，297 条按新快照比对全部一致。
- 结论：**达标（met）**
- 证据：`evidence/AC12-AC18-AC7-log.txt`、`evidence/AC12-B3-trigger-dialog.png`、`evidence/AC12-B3-after-trigger.png`

### AC17 缺少参数的门店商品

- 实际：20261221-17（v17）缺少参数 4、建议 296，S010-P030 无建议；在参数页“设置参数（新建）”为 S010-P030 设 6/9/40 后，参数页缺少参数 4→3、已设参数 296→297；之后的 20261221-18 缺少参数 3、建议 297，S010-P030 出现建议（建议库存 429、补货量 380，与手算一致）。
- 结论：**达标（met）**
- 证据：`evidence/AC10-AC11-AC17-calc-log.txt`、`evidence/AC17-01-param-created.png`、`evidence/AC9-batch-list-1440.png`

### AC18 已有批次在计算时手动触发与定时触发

- 实际：20261221-19 计算中时，点“手动触发计算”直接提示“已有批次在计算（批次 20261221-19），请等它完成后再触发。没有新建批次。”，批次总数 19→19；直接 POST 返回 409“已有批次在计算”。同时经 PowerJob 派发一次定时运行，列表新增 20261221-20“定时”“已跳过”，附“批次 20261221-19 仍在计算，本次定时计算未执行”，版本、缺少参数、建议条数为“—”。
- 结论：**达标（met）**
- 证据：`evidence/AC12-AC18-AC7-log.txt`、`evidence/AC18-02-already-running.png`、`evidence/AC18-03-LF-011-skipped-row.png`、`evidence/LF-012-AC18-running-banner.png`

### AC-101 超时 30 分钟判失败

- 方法：`calc-hold` 让 20261221-22 停在计算中，造数入口 `age` 把开始时间提前 31 分钟。
- 实际：28 秒内变为“失败”，原因“计算超时未完成，本批没有产生补货建议，请重新触发计算”；`/api/batches/successful` 和补货建议页批次下拉（18 项）都不含它；之后手动触发 20261221-23 成功。
- 结论：**达标（met）**
- 证据：`evidence/AC-101-AC-102-timeout-log.txt`、`evidence/AC9-02-LF-011-page2-failed-rows.png`、`evidence/AC-101-02-retrigger-ok.png`

### AC-102 超时后迟到的结果不写入

- 实际：解除暂停后，api 日志显示“批次 20261221-22 计算完成，297 条建议，结果已发出”随后“批次 20261221-22 的计算结果：DROPPED”；20 秒后该批仍为“失败”、完成时间不变，`/api/suggestions?batchNo=20261221-22` 返回 400“该批次没有补货建议”，下拉中仍没有它。
- 结论：**达标（met）**（规格标“需要读代码证明”，但迟到结果确实已送达，并能在页面、接口与服务日志上观察到，故按观察判定）
- 证据：`evidence/AC-101-AC-102-timeout-log.txt`、`evidence/AC-102-api-log-late-result-dropped.jsonl`

### AC-107 退出

- 实际：点顶栏“退出”回到 `/login`；之后打开 `/batches` 被转到 `/login?returnTo=%2Fbatches`（无“过期”提示），`/api/auth/me` 返回 401 UNAUTHENTICATED。
- 结论：**达标（met）**
- 证据：`evidence/AC19-auth-log.txt`、`evidence/AC-107-after-logout.png`

### AC4 导入有错误行时整体不生效并列出全部错误（含规格 AC4 细化）

- 考什么：任一行不合规（含重复、门店/商品不存在）时列出全部出错行的行号、列、原因；参数、版本、历史都不变；错误清单可下载（行号、列、原因、原值）。
- 输入：`ac4-errors.xlsx`（列顺序打乱，另有一列“备注”；第 3 行门店不存在，第 4 行商品不存在，第 5 行三项越界，第 6 行空/7.5/abc，第 7、8 行重复，第 9 行整行为空，第 2、10 行合规）。预期 8 个数据行，6 行出错，共 10 个错误。`ac4-errors.csv`（补货周期 31，第 3、4 行重复，门店不存在）预期 3 行出错，共 4 个错误。
- 实际：xlsx 提示“导入未生效：8 行中有 6 行不合规，共 10 个错误（已全部列出）…”，错误表 10 行：行号 3～8、门店编码、商品编码、出错的列、原因（含允许范围与当前值，重复写“第 7、8 行”），与预期逐条一致；整行为空的第 9 行跳过，行号不错位。csv 为 4 行中 3 行出错、共 4 个错误。两次导入后版本 v23 不变、全部 300 个门店商品参数不变、抽查历史条数不变。“下载错误清单”得到 `ac4-errors_错误清单.xlsx`，列为行号、列、原因、原值，内容与页面一致。
- 结论：**达标（met）**
- 证据：`evidence/AC4-AC5-AC6-import-log.txt`、`evidence/AC4-01-LF-008-errors-xlsx.png`、`evidence/AC4-02-errors-csv.png`、`evidence/AC4-error-list-download.xlsx`、`evidence/AC4-error-list-download-content.txt`

### AC5 导入全部通过时一次生效（含规格 AC5 细化）

- 预期：`ac5-success.xlsx`（列顺序打乱、多一列）中 3 行修改、1 行为缺少参数的 S003-P017 新建、1 行与现值相同 → 版本 +1（只一个），新建 1、修改 3、相同 1；变化的 4 个门店商品各新增一条历史（来源“导入：文件名 第 N 行”），相同的那行不记历史。
- 实际：提示“导入成功，已一次生效。参数版本 v23 → v24。”，统计块：文件行数 5、新建参数 1、修改参数 3、与现值相同 1；全部参数比对只有 S003-P017、S004-P001～P003 四个变化，值与文件一致；参数页显示新值；S004-P001 历史新增“导入 ac5-success.xlsx 第 2 行，v24，13/7/48 → 14/8/50”，S003-P017 为“第 5 行，改前空”；S004-P005 没有新增历史。`ac5-success.csv`（无 BOM）→ v24→v25。`ac5-nochange.csv` 全部与现值相同 → “没有改动：文件中的 2 行都与现值相同。参数版本仍为 v25，没有新增修改历史。”
- 结论：**达标（met）**
- 证据：`evidence/AC4-AC5-AC6-import-log.txt`、`evidence/AC5-01-LF-009-success-xlsx.png`、`evidence/AC5-02-params-after-import.png`、`evidence/AC5-03-history-import-source.png`、`evidence/AC5-04-success-csv.png`、`evidence/AC5-05-nochange.png`

### AC6 文件类型、空文件、缺列、超限（含规格 AC6 细化）

- 实际（每次之后都核对了版本不变、参数不变）：.xls 与 .txt →“文件类型不支持。只能上传 .xlsx 或 .csv 文件”；0 字节 csv、只有表头的 xlsx/csv →“文件中没有数据行”；缺两列 →“缺少必需的列：补货周期、最小起订量。必需的列为：…”；损坏的 xlsx →“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”（决定 DC-HT-…-0003）；5,001 行 →“文件超过上限：数据行数不能超过 5,000 行”；正好 5,000 行不触发行数上限（进入逐行校验）；10.5 MB 经页面 →“文件超过上限：文件大小不能超过 10 MB”。绕过页面直接提交 10.5 MB、12.5 MB 与 .xls 也被拒绝，提示一致。列顺序不同、多出的列不算错误（见 AC4、AC5）。
- 结论：**达标（met）**
- 证据：`evidence/AC4-AC5-AC6-import-log.txt`、`evidence/AC6-01-xls.png`～`evidence/AC6-10-10_5MB-ui.png`

### AC-105 最近导入记录

- 实际：“最近导入”表按时间倒序列出导入时间、导入人“测试计划员甲”、文件名、结果：成功为“成功 5 行 → v24”，未生效为“未生效 6 行有错”或原因（超过上限、文件类型不支持等），没有改动为“没有改动 2 行”。刚完成的导入（成功或未生效）都在最前面。
- 结论：**达标（met）**
- 证据：`evidence/AC-105-recent-imports.png`、`evidence/AC4-AC5-AC6-import-log.txt`、`evidence/AC4-01-LF-008-errors-xlsx.png`

### AC-106 模板下载与按模板导入

- 实际：下载得到 `参数导入模板.xlsx` 与 `参数导入模板.csv`，表头都只有“门店编码、商品编码、安全库存天数、补货周期、最小起订量”，csv 为 UTF-8 带 BOM。在两个模板中各填一行合规数据后直接导入，都通过：v25→v26、v26→v27，历史来源为“template-filled.xlsx/csv 第 2 行”（之后已恢复原值）。
- 结论：**达标（met）**
- 证据：`evidence/AC-106-log.txt`、`evidence/AC-106-template.xlsx`、`evidence/AC-106-template.csv`、`evidence/AC-106-import-log.txt`、`evidence/AC-106-import-template-filled-xlsx.png`、`evidence/AC-106-import-template-filled-csv.png`

### AC13 计算结果重复送达不重复写入

- 方法：在 20261221-24 上先完成调整与确认（S001-P001 调整后确认为 0，S001-P002～P005 已确认），再用造数入口 `redeliver-result`（编码计划 7.3）以相同消息编号再投递一次该批结果，等待 15 秒。
- 实际：重复送达前后全部 298 条建议（编号、门店商品、建议库存、建议补货量、调整后数量、状态、确认数量、确认人）完全相同；门店商品没有重复；概览统计前后相同（298 条，待确认 293、已确认 5）；页面上 S001-P001 仍为“已确认、调整后 0”。
- 结论：**达标（met）**
- 证据：`evidence/AC15-AC21-AC103-AC108-AC13-log.txt`、`evidence/AC13-redeliver-before-after.json`、`evidence/AC13-after-redeliver-page.png`

### AC14 默认最近成功批次、切换批次、筛选（含规格 AC14 细化）

- 实际：打开补货建议页默认显示 20261221-24（最近），下拉 20 项与 `/api/batches/successful` 的 20 个成功批次一致，不含失败的 -03、-22 与已跳过的 -04、-20；切换到 20261221-19 后显示该批。门店 S002 + 商品“奶” → 只有 P001、P002 两行，与按接口全集筛出的期望一致；再加状态“已调整” → 无结果；“重置”恢复。全部 298 条按门店编码、商品编码升序。
- 结论：**达标（met）**
- 证据：`evidence/AC14-AC-104-AC-109-log.txt`、`evidence/AC14-01-LF-013-default-latest.png`、`evidence/AC14-02-filter-store-keyword.png`、`evidence/AC14-03-filter-status-nomatch.png`

### AC15 确认与调整（含规格 AC15 细化）

- 预期：S001-P001 起订量 48、建议补货量 112：空、1.5、-1、47、abc 都不保存并分别提示；112 提示“数量没有变化，未保存”；48、0 可保存，状态“已调整”，原建议划线；确认后“已确认”，无确认/调整入口。
- 实际：空 →“请输入调整后数量”；1.5、abc →“调整后数量必须是整数”；-1 →“调整后数量不能为负数”；47 →“调整后数量需为 0 或不小于最小起订量 48”；112 →“数量没有变化，未保存”；之后建议无变化、无调整记录。保存 48 后行显示 112（划线）与 48、状态“已调整”；乙再调整为 0 成功；确认框显示“0（调整后，原建议 112）”与警示；确认后状态“已确认”，确认数量 0，“确认”“调整”消失、勾选框不可选；接口再调整/再确认返回 409。接口直接提交 1.5、-1、"5"、null 都被拒绝。较早批次没有确认、调整入口（见 AC-104）。
- 结论：**达标（met）**
- 证据：`evidence/AC15-AC21-AC103-AC108-AC13-log.txt`、`evidence/AC15-01-adjust-empty.png`～`evidence/AC15-06-adjust-112.png`、`evidence/AC15-07-LF-015-adjusted-48.png`、`evidence/AC15-08-LF-017-confirm-dialog.png`、`evidence/AC15-09-confirmed.png`

### AC16 导出补货建议（含规格 AC16 细化）

- 实际：在 20261221-24、门店 S001 下点“导出 Excel”，先显示“正在生成导出文件……”，随后显示 30 条、批次与参数 v29、筛选条件“门店 S001 上海徐汇店”、文件名 `补货建议_20261221-24_S001.xlsx`、“1 小时，至 11:44 失效”、“下载文件”“复制链接”。下载的文件：上方 5 行为批次号、参数版本、筛选条件、导出人、导出时间，第 7 行表头 13 列（含计算依据四列），30 行与接口/页面同批同条件逐行逐列一致、顺序一致，状态为“已确认/待确认”。未登录打开链接 → 登录页，乙登录后继续下载到同一文件；未登录直接取文件返回 401。元数据 `expiresAt` = 生成时刻 + 1 小时。用造数入口 `expire`（编码计划 7.3）使其过期后打开链接 → 不下载，显示“下载链接已失效”页及失效时间、“去补货建议页”；文件接口返回 410。筛选结果为空时“导出 Excel”不可点、接口返回 EMPTY_RESULT。较早批次也可导出。
- 结论：**达标（met）**，依赖假设。
- 假设：没有等满真实 1 小时，用编码计划约定的造数入口把失效时间提前；假设到点后的行为与之相同（失效时刻判断以服务端 `expiresAt` 为准，已观察到为生成后 1 小时）。
- 证据：`evidence/AC16-export-log.txt`、`evidence/AC16-export-compare.txt`、`evidence/AC16-export-S001.xlsx`、`evidence/AC16-export-after-login.xlsx`、`evidence/AC16-page-rows-S001.json`、`evidence/LF-018-01-export-generating.png`、`evidence/AC16-01-LF-018-export-dialog.png`、`evidence/AC16-02-unauth-link-login.png`、`evidence/AC16-03-LF-019-expired.png`

### AC19 登录、全部门店权限、修改人（含规格 AC19 细化）

- 实际：未登录打开 /params、/imports、/batches、/suggestions、/exports/… 都转到登录页（带 returnTo），接口返回 401；空账号密码 →“请输入账号和密码”；错误密码与不存在的账号都是“账号或密码错误，请重新输入”；乙连续 6 次错误后仍能正常登录（不锁定）；登录页只有“忘记密码或没有账号，请联系系统管理员”，无注册/找回；登录后回到 /suggestions。用造数入口使会话“2 小时无操作”后再点导航 → 登录页提示“登录已过期，请重新登录”，重新登录后回到该页。甲、乙都能修改不同门店的参数与建议；参数历史、调整记录、确认人、导出人分别显示“测试计划员甲”“测试计划员乙”，与实际操作人一致。
- 结论：**达标（met）**
- 证据：`evidence/AC19-auth-log.txt`、`evidence/AC19-01-unauth-redirect-login.png`～`evidence/AC19-06-expired-login.png`、`evidence/AC21-01-adjust-log.png`、`evidence/AC3-01-LF-006-history.png`

### AC20 预置数据

- 实际：门店 10 个（S001～S010），每店 30 个商品，共 300 个门店商品；首次部署时 4 个缺少参数（S003-P017、S005-P022、S008-P009、S010-P030）；第一个批次 20261221-01（v1）缺少参数 4、建议 296；抽查门店商品均有当前库存与从当天起 30 天的预测。
- 结论：**达标（met）**
- 证据：`evidence/AC20-AC-110-cleanup-log.txt`、`evidence/LF-004-AC1-missing-filter.png`、`evidence/AC9-02-LF-011-page2-failed-rows.png`

### AC21 调整记录

- 实际：S001-P001 的“记录”列出两条（倒序）：10:43:48 测试计划员乙 48→0；10:43:45 测试计划员甲 112→48；确认后还显示“测试计划员甲 于 … 确认，确认数量 0”。
- 结论：**达标（met）**
- 证据：`evidence/AC21-01-adjust-log.png`、`evidence/AC21-02-log-with-confirm.png`、`evidence/AC15-AC21-AC103-AC108-AC13-log.txt`

### AC-103 批量确认

- 实际：勾选 S001-P002、P003（已调整为 200）、P004 后按钮为“批量确认（3）”，确认框说明“确认选中的 3 条…各条按其调整后数量（没有调整的按建议补货量）确认”及警示；确认后三条都为“已确认”，确认数量 313、200、0；已确认行的勾选框不可选；“全选本页”只勾选可选的 26 条。
- 结论：**达标（met）**
- 证据：`evidence/AC-103-01-LF-014-selected.png`、`evidence/AC-103-02-dialog.png`、`evidence/AC-103-03-after-batch-confirm.png`、`evidence/AC15-AC21-AC103-AC108-AC13-log.txt`

### AC-104 较早批次只读

- 实际：切到 20261221-19，显示“这是较早的批次（最近的成功批次是 20261221-24），只能查看和导出，不能确认或调整。”（带链接）；勾选框 0、确认/调整按钮 0，“导出 Excel”可点；较早批次导出接口成功。
- 结论：**达标（met）**
- 证据：`evidence/AC-104-LF-016-older-batch.png`、`evidence/AC14-AC-104-AC-109-log.txt`、`evidence/AC16-export-log.txt`

### AC-108 两个页面同时操作同一条建议

- 实际：甲、乙同时打开 S001-P005（待确认）；乙先确认；甲在旧画面上调整为 300 → 提示“这条建议已确认，不能再调整”，画面刷新为“已确认”，确认按钮消失；最终数量 182、确认人“测试计划员乙”保持不变。接口层再确认已确认建议返回 409（见 AC15）。
- 结论：**达标（met）**
- 证据：`evidence/AC-108-01-adjust-after-other-confirmed.png`、`evidence/AC-108-02-after.png`、`evidence/AC15-AC21-AC103-AC108-AC13-log.txt`

### AC-109 地址中带不存在的批次

- 实际：打开 `/suggestions?batch=29991231-99` → 提示“批次不存在”（附“查看最近的成功批次”），表格不显示任何建议；`store=S999` 同样提示“门店不存在”；接口返回 400 `param: batchNo`。
- 结论：**达标（met）**
- 证据：`evidence/AC-109-batch-not-exist.png`、`evidence/AC14-AC-104-AC-109-log.txt`

### AC-110 日志、页面与错误提示中没有密码和组件凭据

- 实际：在平台读取的服务日志（status ok，2,479 行，未丢弃）中，两个计划员口令、本次输入的错误口令、造数令牌、管理员令牌、PowerJob 应用口令出现次数均为 0；匹配 password/secret/accesskey/jdbc:/amqp:// 的行数为 0。登录与错误提示不回显口令，密码框为 password 类型，页面源码不含口令。
- 结论：**达标（met）**，依赖假设。
- 假设：MySQL、Redis、RabbitMQ、MinIO 的连接凭据没有注入给核验会话，无法按值比对，只能按凭据特征字样检查；假设凭据未以其他形式出现。
- 证据：`evidence/AC-110-log-scan.txt`、`evidence/AC19-auth-log.txt`、`evidence/AC20-AC-110-cleanup-log.txt`、`evidence/AC19-03-wrong-password.png`

## 观感检查点（桌面 1440 与手机 390，对照已批准原型 `prototype/`）

原型的“原型导览”、“已定 Rn”标记、“原型模拟校验结果”下拉不属于产品画面（规格第 12 节），对照时不计。手机宽度的适配是输入 `implementation` 中申报的自定事项（表格在容器内横向滚动、筛选行每项一行），各页 390 宽下文档本身没有横向滚动。

| 编号 | 考什么 | 结论 | 证据 | 说明 |
|---|---|---|---|---|
| LF-001 | 登录卡片居中，标题、副标题、账号、密码、登录按钮、底部联系管理员；失败/过期提示在卡片内、输入框上方 | 达标 | `evidence/LF-001-login-1440.png`、`evidence/LF-001-login-390.png`、`evidence/AC19-03-wrong-password.png`、`evidence/AC19-06-expired-login.png` | 与原型 index.html 一致 |
| LF-002 | 顶栏：系统名、四个入口（当前高亮）、当前参数版本、姓名（计划员）、退出 | 达标 | `evidence/LF-002-topbar-params.png`、`evidence/AC9-batch-list-1440.png`、`evidence/AC14-01-LF-013-default-latest.png` | 当前页带 `aria-current` 并高亮 |
| LF-003 | 参数页标题区右侧“批量导入”；四个统计块；缺少参数数值警示色，下方“查看” | 达标 | `evidence/LF-003-params-1440.png`、`evidence/LF-003-params-390.png` | 与原型 params.html 一致 |
| LF-004 | 缺少参数行整行区分，三项合并显示标签，操作为“设置参数”；已设参数行为“编辑”“历史” | 达标 | `evidence/LF-004-AC1-missing-filter.png`、`evidence/LF-002-topbar-params.png` | |
| LF-005 | 字段下允许范围提示；出错框标红、错误在字段下；新建标题“设置参数（新建）”并说明目前不参与计算 | 达标 | `evidence/AC2-01-invalid-1.png`、`evidence/LF-005-create-dialog.png` | 与原型 demo=edit-error、demo=create 一致 |
| LF-006 | 历史为右侧抽屉，顶部门店商品；表格列；有变化“改前（划线）→ 改后（加粗）”，没变化灰色，新建改前“（空）” | 达标 | `evidence/AC3-01-LF-006-history.png`、`evidence/LF-006-history-unchanged-grey.png`、`evidence/AC3-02-history-create-empty-before.png` | |
| LF-007 | 导入页左右两栏；左栏三步进度、文件选择区、“开始校验并导入”；右栏文件格式表、两个模板按钮、“最近导入” | 达标 | `evidence/LF-007-import-page-1440.png`、`evidence/LF-007-imports-390.png` | 文件选择用中文“选择文件”按钮替代原生控件，为已申报的自定事项；“最近导入”文件名列较窄（见观察） |
| LF-008 | 校验不通过：第二步出错状态；红色“导入未生效”含出错行数、错误数、参数不变；文件信息、下载错误清单、错误表（原因红字）、行号说明 | 达标 | `evidence/AC4-01-LF-008-errors-xlsx.png` | 与原型 state=errors 一致 |
| LF-009 | 成功：三步完成；绿色提示及版本变化；四个统计块；“去计划参数查看”“再导入一个文件” | 达标 | `evidence/AC5-01-LF-009-success-xlsx.png` | |
| LF-010 | 批次页标题区右侧“刷新”“手动触发计算”（主按钮）；列表上方定时规则与“本页每 10 秒自动刷新状态” | 达标 | `evidence/LF-010-batches-1440.png`、`evidence/LF-010-batches-390.png`、`evidence/AC8-B1-trigger-dialog.png` | |
| LF-011 | 状态标签各一种颜色，“计算中”带转动图标；失败/已跳过原因小字在标签下，失败为红字 | 达标（依赖假设） | `evidence/AC9-batch-list-1440.png`、`evidence/AC9-02-LF-011-page2-failed-rows.png`、`evidence/AC18-03-LF-011-skipped-row.png`、`evidence/LF-012-AC18-running-banner.png` | 成功绿、失败红（原因红字）、已跳过灰（原因灰字）、计算中蓝带图标均已看到。假设：“排队中”在本环境不到 1 秒即转为“计算中”，屏幕上无法停留取证，假设其标签颜色与原型一致 |
| LF-012 | 有批次在排队/计算时上方提示条：图标、批次号、状态、参数版本、“完成前不能再触发新的计算” | 达标 | `evidence/LF-012-AC18-running-banner.png`、`evidence/AC18-02-already-running.png` | 与原型 state=running 一致 |
| LF-013 | 建议页标题区右侧批次下拉；统计块：批次、参数版本、建议条数（含需补货）、缺少参数、三种状态数（颜色同标签） | 达标 | `evidence/AC14-01-LF-013-default-latest.png`、`evidence/LF-013-suggestions-390.png` | |
| LF-014 | 筛选行：门店、商品、状态、查询、重置，行尾“批量确认（n）”“导出 Excel”；未勾选时批量确认不可点 | 达标 | `evidence/AC14-01-LF-013-default-latest.png`、`evidence/AC-103-01-LF-014-selected.png` | |
| LF-015 | 调整过的建议补货量划线、调整后加粗；未调整的建议量加粗、调整后“—”；三种状态颜色；已确认行只有“记录” | 达标 | `evidence/AC15-07-LF-015-adjusted-48.png`、`evidence/AC-103-03-after-batch-confirm.png`、`evidence/LF-015-moq-applied-row.png`、`evidence/LF-015-adjust-dialog-390.png` | “按起订量补足”注明在建议补货量下 |
| LF-016 | 较早批次：表格上方警示条，链接到最近成功批次；没有勾选列 | 达标 | `evidence/AC-104-LF-016-older-batch.png` | |
| LF-017 | 确认弹框底部警示“确认后不能再调整。确认只标记状态，不会下发采购单或调拨单。” | 达标 | `evidence/AC15-08-LF-017-confirm-dialog.png`、`evidence/AC-103-02-dialog.png` | |
| LF-018 | 导出弹框先“正在生成导出文件”（带图标），再绿色提示与批次、筛选条件、文件名、有效期（失效时间）、“下载文件”“复制链接” | 达标 | `evidence/LF-018-01-export-generating.png`、`evidence/AC16-01-LF-018-export-dialog.png` | |
| LF-019 | 失效页带顶栏，卡片：图标、标题、失效时间说明、“请回到补货建议页重新导出”、主按钮“去补货建议页” | 达标 | `evidence/AC16-03-LF-019-expired.png`、`evidence/LF-019-expired-390.png` | 按钮可回到 /suggestions |

## 未申报的自定事项

没有发现。导入的 12.5 MB 文件经接口直接提交时，本环境仍由后端返回“文件超过上限”并写入最近导入记录，比实现报告中已接受的收窄（DC-HT-…-0005）更接近规格，不属于新增行为。

## 观察（不判达标与否）

- 参数导入页“最近导入”表的文件名列在桌面宽度下很窄，英文/数字文件名被逐字符折成 3～5 行；内容完整可读（`evidence/AC5-01-LF-009-success-xlsx.png`、`evidence/AC4-01-LF-008-errors-xlsx.png`）。原型中文文件名只折 2 行。
- 同一视图连续操作时，右上角的操作提示会叠在修改历史抽屉的门店/商品行上，几秒后消失（`evidence/AC3-01-LF-006-history.png`）。提示的停留方式按规格第 11 节由编码自定。
- 手动触发后列表首次显示新批次时已是“计算中”，没有看到“排队中”：本环境中排队到开始计算不到 1 秒，显示与实际状态一致。
- 建议表中待确认、未调整的行也显示“记录”入口（原型中只有已调整/已确认的行显示）；点开后内容为空列表，不影响结果。

## 冒烟的挑选与确认

- 本次端到端用例只有 `bash e2e/run.sh`（全部用例）。按计划 7.5 与实现报告，用例文件在 `e2e/tests/`，入口为 Playwright。挑选覆盖本次主路径（参数 → 计算 → 建议）、可单独运行的用例：
  - 计算主链路：`cd e2e && npm ci && npx playwright test tests/calculation.spec.ts`（AC10～AC13、AC17、AC20）
  - 补货建议确认与调整：`cd e2e && npm ci && npx playwright test tests/suggestions.spec.ts`（AC14、AC15、AC21 等）
- 核验工作区中没有 `e2e/` 目录，上面的命令按实现报告与编码计划中写明的路径给出，单独运行的用时没有亲测。
- 输入 `implementation.smokeUpdates` 为空，没有需要确认的更新或去掉的用例。

## 汇总

- 意图验收标准 AC1～AC21：21 条全部达标；其中 AC7（没有等到真实的 02:00，以 PowerJob 下一次触发时刻和派发的运行为证据）、AC16（1 小时失效用造数入口提前）依赖假设。
- 规格新增 AC-101～AC-110：10 条全部达标；AC-110 依赖假设（组件凭据值不可得，按特征字样检查）。
- 观感检查点 LF-001～LF-019：19 条全部达标；LF-011 中“排队中”标签依赖假设。
- 不达标：0；无法验证：0；未申报的自定事项：0。
- 环境清理：测试中补上参数的 S010-P030、S003-P017 已用 `clear-parameter` 恢复为缺少参数；改过的预置参数已按原值保存回去；`calc-hold` 已解除。结束时参数版本 v37，已设参数 296、缺少参数 4，与开始时一致。保存与清理产生的版本、历史、批次、导入记录与已确认的建议都留在环境中（产品不提供删除）。
