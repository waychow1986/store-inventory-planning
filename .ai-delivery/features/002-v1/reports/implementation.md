# 实现报告：修改计划参数前先看影响（Feature 002-v1）

依据：编码计划 `plan.md`（第 1 版，已批准）、意图第 2 版、规格 `spec.md`、已批准原型 `prototype/`（b76f495）、系统现状 `.ai-delivery/system-current.md`。

## 进度

- 已完成：
  - 后端（计划第 2 节第 1～10 步）：迁移 `V3__param_impact.sql`；`ScheduleService`（批次页与“与计算的先后”共用）；影响估算 `ImpactEstimator`（复用 `Calculator.calculate`）；预览的保存、确认、取消、明细与归属检查（`PreviewService`、`PreviewController`、`SessionKey`）；删除 `PUT /api/params/{s}/{p}`，新增单条预览入口；导入改为“未确认，未生效”+ 预览、重新查看影响 / 重试、取消导入；修改历史“首次用上的批次”；复核标记、条数、`reviewNeeded` 筛选与导出；三个按登录名生效的测试开关；契约 `openapi.yaml`。
  - 前端（第 11～18 步）：数据路由（`createBrowserRouter`）；单条编辑 → 估算中 → 预览 / 估算失败 → 确认 / 返回修改 / 取消 / 冲突；常驻成功提示与行高亮；导入四步、导入影响预览（统计、门店 / 商品标签、分页明细与筛选）、冲突、估算失败、取消、成功、离开询问；修改历史“首次用上的批次”；补货建议页复核标记、条数、“只看这些”、勾选筛选、悬停说明、“参数历史”、按复核筛选导出。
  - 测试（第 19 步）：后端单元 `ImpactEstimatorTest`、`FirstUseResolverTest`、`SuggestionFilterTest`、`SessionKeyTest`；集成 `ImpactPreviewIT`、`ImportPreviewIT`、`FirstUseIT`、`ReviewMarkIT`；前端 `ParamEditDialog.test.tsx`（改）、`EffectTiming.test.tsx`、`ImportImpactPreview.test.tsx`；端到端 `param-preview`、`import-preview`、`param-trace`、`review-mark` 四个新文件；按第 14 节修改受影响的已有测试。
  - 观感：本机按 1366×900 与 390 宽截图、对照原型修改两轮（见“截图清单”与“观感修改记录”）。
- 正在做：无。
- 剩余：无。测试环境上的全量端到端与冒烟由平台准备测试环境时执行。
- 关键决定：见计划第 11 节 D-1～D-14，照计划实现；本节以下为实现中的补充。
  - 预览按登录会话绑定：会话标识只存 SHA-256 摘要（`SessionKey`）；别人或另一会话的确认、取消、明细一律 404。
  - 确认事务按计划在读已提交级别、锁顺序 `param_head` → `param_import` → `param_preview`；定时规则在事务外读取。
  - 离开导入页：站内跳转用 `useBlocker` + `window.confirm('离开将放弃本次导入，参数不会生效')`，关闭 / 刷新用 `beforeunload`（按产品负责人决定 DC-HT-DLV-20261221-BB2517EB95F2-0002）。
  - 准备测试环境退回（第 2 轮，见“修复说明 F-1”）：判定为用例与测试暂停开关的问题，不是产品错误；暂停开关登记被挡住的批次，三个依赖“计算中”批次的用例改为确认该批确实被挡住、否则重来。
  - 独立核验反馈 LF-015（第 3 轮，见“修复说明 F-2”）：复核标记改为与状态标签同一行；补货建议表用紧凑样式、长表头分两行，保证操作列不被挤出。
- 下一步：交付测试环境；平台执行 `bash e2e/run.sh` 与冒烟集。

## 偏离计划的说明（非实质）

| 编号 | 计划 | 实际 | 理由 |
|---|---|---|---|
| P-1 | 第 2 节第 3、9 步：测试开关在 `EstimateTestSwitches` 与 `TestSupportController` | 新增公用类 `common/PlannerTestSwitch`（按登录名的 Redis 开关）；“定时规则读不到”开关放在 `ScheduleService` 内，两个估算开关在 `EstimateTestSwitches` | 三个开关写法相同，抽一个公用类；键名、时限、行为与计划第 3.9 节一致 |
| P-2 | 第 2 节文件清单 | 另有新文件 `impact/EffectTiming.java`、`impact/ImpactEstimateException.java`、`param/FirstUseResolver.java`、`suggestion/ReviewInfo.java` | 文件拆分不同；`FirstUseResolver` 为计划中 `FirstUseResolverTest` 所测的纯函数 |
| P-3 | 第 5.6 节：导入的重新查看影响、取消写在 `PreviewService` / `ImportService` | 编排（读回文件、比对、取消导入）在 `ImportService`；`PreviewService` 提供 `createImportPreview`、`closePendingOfImport`，须在持有导入记录锁的读已提交事务内调用 | 只是职责划分；锁顺序与事务边界同计划第 5.3 节 |
| P-4 | 第 5.1 节：单条预览先在事务外读定时规则，再在事务内检查门店商品与参数 | 先检查门店商品存在与参数校验（不访问网络），再读定时规则，再开事务 | 不合规的请求不必访问 PowerJob；结果与计划相同 |
| P-5 | 第 7.2 节：单条“影响明细”表列为门店、商品、当前库存…… | 列与列名不变；门店、商品两列中编码与名称分两行显示 | 860 px 弹框放不下九列（首轮截图最后一列被截断） |
| P-6 | 第 8 节：定时规则变慢的集成测试“把 `ScheduleService` 换成延迟 5 秒返回的测试替身” | 在共用的 `IntegrationTestConfig` 中注册 `@Primary` 的 `DelayableScheduleService`（缺省不延迟，用例中设 5 秒） | 另起 Spring 上下文会让集成测试重新清库；共用上下文不影响其他用例 |
| P-7 | 第 5.6 节第 3 步未写：重新查看影响时文件按现有规则重新校验不通过 | 导入记录改为“未生效”（`REJECTED`），写入错误清单，返回与上传相同的拒绝结果 | 预置数据下不会发生；写明以免产生不确定状态（列入自定事项） |

## 截图清单

存于 `reports/screenshots/`，除 LF-004 为手机宽 390 外均为桌面 1366×900，按视口截取（不截整页）。

| 文件 | 页面与状态 | 观感检查点 / 验收标准 |
|---|---|---|
| `LF-001.png` | 计划参数页编辑框：按钮“下一步：查看影响”与上方说明 | LF-001；AC1 |
| `LF-002.png` | 单条影响预览弹窗顶部：警示条、要保存的修改、对补货建议的影响（已确认建议的复核提前告知） | LF-002；AC1、AC6；R2 |
| `LF-003.png` | 同一预览下半部：明细表“改后”带“估算”、估算方法说明、与计算的先后 | LF-003、LF-008 |
| `LF-004.png` | 手机宽 390 的单条预览底部：“返回修改”“取消”“确认保存” | LF-004 |
| `LF-005.png` | 估算失败：顶部错误提示，底部只有“取消”“重试” | LF-005；AC-101 |
| `LF-006.png` | 确认冲突：编辑框顶部错误与两个版本号，按钮“重新查看影响” | LF-006；AC17 |
| `LF-007.png` | 保存成功：常驻成功提示（v原 → v新、修改历史新增 1 条、新参数什么时候生效），被保存行高亮 | LF-007；AC4、AC10 |
| `LF-008.png` | 有批次在计算时的预览：批次号、参数版本、加粗“新参数不影响这一批……”、跳过补句 | LF-008；AC8 |
| `LF-009.png` | 修改历史抽屉：“首次用上的批次”列与口径说明 | LF-009；AC12 |
| `LF-010.png` | 导入页：步骤条“3 查看影响”、警示条“离开本页视为取消”、统计卡 | LF-010、LF-011；AC3 |
| `LF-011.png` | 导入影响预览下半部：门店 / 商品标签、明细表与筛选、与计算的先后、确认 / 取消 | LF-011；AC3、AC6 |
| `LF-012.png` | 导入确认冲突：错误提示、文件卡片、“重新查看影响”“取消导入” | LF-012；AC17 |
| `LF-013.png` | 最近导入：“未确认，未生效”“已取消，未生效”灰色标签与说明 | LF-013；AC4、AC-102 |
| `LF-015.png` | 补货建议页最近成功批次：复核条数卡、“只看这些”、勾选项、标记在“已确认”右侧同一行与悬停说明、“参数历史”（F-2 后重拍） | LF-015；AC14 |
| `LF-016.png` | 较早批次：顶部提示写明不显示复核标记，概要与筛选区无复核项 | LF-016；AC15 |

LF-014（浏览器自带的离开询问）没有截图：浏览器自带对话框不在页面中、无法截取；由端到端用例 AC-102 断言站内跳转的 `confirm` 文字与刷新 / 关闭时出现 `beforeunload` 对话框。

观感修改记录（对照原型）：第 1 轮发现单条预览明细表在 860 px 弹框中最后一列被截断、弹框内表头吸顶与内容重叠、复核说明被表格滚动容器裁掉、补货建议页操作列被挤出、最近导入结果列被截断、手机宽下表头逐字换行；第 2 轮分别改为编码与名称分行、弹框内表头不吸顶、说明框固定定位、状态列可换行、最近导入时间与文件列可换行、手机宽下表格横向滚动，并在较早批次提示中补“不显示复核标记”；结束前全部检查点重新截图。

## 改了哪个用例与理由

计划第 14 节所列已有测试均已按计划修改，断言含义不变：

| 文件 | 改动 |
|---|---|
| `api/.../it/IntegrationTestBase.java` | 新增 `preview`、`confirm`、`saveParam`（预览 + 确认）、`importAndConfirm`、`testSwitch`、`paramOf`、`ensureSuccessfulBatch` |
| `api/.../it/IntegrationTestConfig.java` | 增加可设延迟的 `DelayableScheduleService`（见 P-6），缺省不延迟 |
| `api/.../it/ParamIT.java` | 保存改为预览 + 确认；并发保存改为并发确认同一基准版本的 8 份预览：恰 1 份成功、7 份 409 |
| `api/.../it/ImportIT.java` | 有改动的导入先断言 `PENDING_CONFIRM` 与参数未变，确认后断言 `APPLIED`、版本、历史 |
| `api/.../it/BatchIT.java`、`LogSecretsIT.java` | `PUT` 改为预览入口 / 预览 + 确认 |
| `api/.../export/ExportWorkbookTest.java` | `SuggestionDto` 新增 `review` 字段，构造时补 `null` |
| `web/src/__tests__/ParamEditDialog.test.tsx` | 按钮名改为“下一步：查看影响”、请求地址改为预览入口；新增预览、返回修改、冲突、估算失败、没有改动的用例 |
| `e2e/support/app.ts` | `setParam` 改为预览 + 确认；新增 `previewParam`、`confirmPreview`、`importAndConfirm`、`plannerSwitch`、`latestSuccessful` |
| `e2e/tests/params.spec.ts` | 保存流程改为“下一步：查看影响”→“确认保存”，成功提示改为常驻提示中的“v → v”；关闭修改历史抽屉的按钮按全名“关闭”（`exact: true`）定位——新增的常驻提示有“关闭提示”按钮，按部分名称会同时匹配两个按钮 |
| `e2e/tests/import.spec.ts` | 成功导入改为出现影响预览后点“确认导入”，成功后点“再导入一个文件”再看最近导入（成功画面按原型占满宽度）；模板用例接受“没有改动”或影响预览（出现预览时取消） |
| `e2e/tests/calculation.spec.ts`（冒烟 SMK-001） | 计算中导入改为上传 + 确认，断言导入记录为 `APPLIED`；命令与断言含义不变（计划 K-9） |

准备测试环境退回后（第 2 轮，理由见“修复说明 F-1”）另改：

| 文件 | 改动 | 理由 |
|---|---|---|
| `e2e/support/app.ts` | `support` 增加 `GET`；新增 `triggerHeldBatch(api, prepare?)`：打开暂停开关、触发一批，等到 `GET /api/test-support/calc-hold` 的 `heldBatchNos` 含该批才返回；该批未被挡住就算完时重新来一次（含 `prepare`），最多 8 次 | 测试环境同一计算队列上有不遵守暂停开关的消费者，原写法拿到的批次可能立即算完 |
| `e2e/tests/batches.spec.ts`（AC18、AC-101、AC-102，Feature 001 已有用例） | 打开暂停开关并触发改为 `triggerHeldBatch` | 同上；断言不变 |
| `e2e/tests/param-preview.spec.ts`（AC8） | 同上 | 同上；断言不变 |
| `e2e/tests/param-trace.spec.ts`（AC-106、AC11） | 同上；保存参数放进 `prepare`，每次重来按 `moq + 5 + 次数` 重新保存，使“首次用上”的批次就是被挡住的那一批 | 同上；断言不变 |
| `e2e/tests/calculation.spec.ts` AC12（冒烟 SMK-001） | 同上 | 同上；断言与命令不变，只是用了共用夹具，不属于冒烟用例更新 |
| `api/.../it/BatchIT.java#onlyOneActiveBatchAtATime` | 增加断言：该批计算中时 `CalcHold.heldBatchNos()` 与 `GET /api/test-support/calc-hold` 含该批；算完后不再含 | 覆盖新增的登记 |

独立核验反馈 LF-015 后（第 3 轮，见“修复说明 F-2”）另改：

| 文件 | 改动 | 理由 |
|---|---|---|
| `e2e/tests/review-mark.spec.ts`（AC14） | 增加断言：宽 1366、1440、1920 下复核标记与状态标签同一行、在其右侧 | 复现并防止核验指出的观感缺陷；原有断言不变 |

## 计划中待验证假设的结果

| 编号 | 结果 |
|---|---|
| H-1 | 依赖中的 Flyway 为 11.7.2，`Flyway.configure().getIgnoreMigrationPatterns()` 缺省为 `[*:future]`。没有用旧提交的 jar 对已执行 V3 的库实际启动一次。 |
| H-2 | `createBrowserRouter` + 页面内 `<Routes>` 下 `useBlocker` 可用：本机端到端 AC-102 中顶栏导航被拦下并显示规定文字，选“取消”留在本页、选“确定”离开。 |
| H-3 | 本机 Chromium 中，上传并点击页面后 `page.reload()` 与 `page.close({ runBeforeUnload: true })` 都出现 `beforeunload` 对话框（端到端 AC-102 通过）。 |
| H-4 | 集成测试 `ImportPreviewIT#readCommittedWritesAreAllowed` 读 `@@binlog_format` 通过（dev 实例为 `ROW`/`MIXED` 或未开二进制日志）；三组并发用例（确认与取消 20 次、估算失败后重试与取消 20 次、两个导入同时重试 20 次）均无死锁、无 500。 |

## 修复说明

### F-1 准备测试环境：三个依赖“计算中”批次的端到端用例失败（第 2 轮退回）

- 症状：`batches.spec.ts` AC18、`param-preview.spec.ts` AC8、`param-trace.spec.ts` AC-106 在打开暂停开关（`PUT /api/test-support/calc-hold`）后触发的批次没有停在“计算中”，而是很快成功（等“计算中”时拿到“成功”；预览写“当前没有批次在排队或计算中”；修改历史显示该批“成功”）。重跑时没有别的命令同时在跑，仍失败。
- 判断：不是产品错误。计算、暂停开关与 `batches.spec.ts` AC18 自 Feature 001 起都没有改过，这条用例此前通过。暂停开关只对注入了测试令牌的实例生效（`CalcHold.held()`）；按平台说明，已发布交付的模拟运行环境沿用同一组 `test` 依赖实例，且不带 `testOnly` 的测试令牌，它的计算消费者与测试环境的实例共用同一个计算请求队列，取走的批次不受暂停开关约束、立即算完。会话中读不到测试环境，这一来源没有在测试环境中直接证实。
- 本机复现：用 dev 依赖起两个实例，一个带测试令牌（8080，页面经 5173 转发），一个不带（8081，共用同一组依赖）。修改前三条用例全过（只有一个实例时）；加上不带令牌的实例后 `param-trace.spec.ts` AC-106 失败，症状与退回日志一致（修改历史显示“20261221-11 成功”），不带令牌的实例日志中有 2 个批次计算完成。
- 根因：用例假设队列上所有计算消费者都遵守暂停开关，只凭“计算中”状态判断该批已被挡住。
- 修改：`CalcHold.awaitRelease(batchNo)` 在等待期间把批次号登记在 Redis 集合 `invplan:test:calc-held-batches`（35 分钟过期，结束等待即移除）；新增 `GET /api/test-support/calc-hold` 返回 `held` 与 `heldBatchNos`（契约只增不改，`openapi.yaml` 已补）；三条用例改用 `triggerHeldBatch`（见“改了哪个用例与理由”）。只在测试造数入口开放时生效，正式环境不涉及。
- 修改后：同样两个实例下，`batches.spec.ts` AC18 与 `param-trace.spec.ts` AC-106 各连续 4 次、`param-preview.spec.ts` AC8 连续 3 次全部通过。
- 可能影响的验收标准：只涉及上述用例所证明的 AC8、AC11、AC12、AC-106 与 Feature 001 的 AC18；产品行为不变。
- 冒烟 SMK-001（`calculation.spec.ts` AC12）同样等该批“计算中”，有同样的风险，一并改用 `triggerHeldBatch`；命令与断言含义不变。
- 最终验证（两个实例并存）：`calculation.spec.ts` AC12 通过（不带令牌的实例取走 2 批后重来成功）；`batches.spec.ts`、`param-preview.spec.ts`、`param-trace.spec.ts` 全部 14 条通过（80 秒；13 个批次中 7 个被不带令牌的实例取走）。

### F-2 独立核验：“参数已变，建议复核”标记另起一行（LF-015）

- 症状：核验在 1440 与 1920 宽下看到标记显示在“已确认”标签下方，规格 LF-015 与原型 `suggestions.html` 要求在状态标签右侧。
- 复现：在 `review-mark.spec.ts` 中增加断言：宽 1366、1440、1920 下标记与状态标签的垂直中心相差小于 4 px，且标记在标签右侧。修改前本机失败（宽 1366 即相差 26 px）。
- 根因：第 2 轮观感修改为不让操作列被挤出，把状态列设为可换行（`.grid td.status-cell { white-space: normal; min-width: 9em }`）；页面内容区最宽约 1234 px，宽屏下表格同样受限，浏览器于是把标记折到下一行。比原型多一列“批量确认”勾选列，所以照原型不换行时表格宽出约 83 px。
- 修改：状态列改为不换行（标记与标签同一行，同原型）；补货建议表改用已有的紧凑表格样式（单元格内边距 8 px），较长的数字列表头在固定位置分两行（如“当前 / 库存”“日均 / 预测需求”），使 13 列在 1234 px 内放下、操作列完整可见。只改样式与表头折行，列、列名文字与数据不变。
- 修改后：同一用例本机通过；三个宽度下表格 `scrollWidth` 与 `clientWidth` 相等（不需横向滚动）；LF-015 截图已重拍。
- 可能影响的验收标准：AC14（页面显示标记）、LF-015；其余验收标准不涉及。
