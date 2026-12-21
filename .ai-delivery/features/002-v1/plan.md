# 编码计划：修改计划参数前先看影响（Feature 002-v1）

## 0. 目标与依据

- 目标：单条保存与参数导入在保存前先出影响预览、确认后才保存（版本已变则不保存）；预览与保存后写明与计算的先后；修改历史每条显示首次用上的批次；最近成功批次中参数改过的已确认建议显示“参数已变，建议复核”。
- 依据：意图第 2 版（已确认，AC1～AC17、假设 1～7）；规格 `spec.md`（FR-001～FR-029、BR-1～BR-10、ERR-1～ERR-9、SEC-1～SEC-6、AC-101～AC-110、LF-001～LF-016、A-1～A-11）；已批准原型 `prototype/`（b76f495）；人的答案 R1～R12 与导出复核筛选问题（Q-1）；系统现状 `.ai-delivery/system-current.md`（下称“现状”，引用写“现状 1.x / 2.x”）。
- 写法：只写本次改什么；现状中的约定（查询参数 400、错误体、时间口径、日志不记客户内容、Intl 日期显示、契约文件与契约测试、测试造数入口的令牌规则等）照旧沿用，不复述。

回退方式：回退合并提交后重新部署即可撤回代码；数据库迁移 `V3__param_impact.sql` 不撤（新代码之前的版本按 Flyway 缺省的 `*:future` 忽略已执行的 V3，见第 10 节假设 H-1），回退后留下：新表 `param_preview`、`param_preview_item` 及其中的预览记录（旧代码不读）、`param_import.status` 新增的两个枚举值及取这两个值的导入记录（旧页面“最近导入”中这些记录的结果列为空白）；经“确认保存 / 确认导入”已经生效的参数修改是普通的参数版本与修改历史，回退后照样有效。撤不回的：无（本次不发通知、不改外部资源）。

## 1. 总体做法

1. **服务端保存预览，确认按预览编号进行**（FR-001～FR-017、SEC-1、ROLE-3、ERR-7、ERR-8）。
   - 提交单条参数或上传导入文件时，服务端校验通过且有改动后，在一个只读快照中读当前参数版本（`baseVersion`）与现值，按最近一个成功批次估算影响，把“要保存的修改 + 估算结果”写入 `param_preview` / `param_preview_item`，返回预览编号；参数、版本、历史、批次、建议都不写（FR-005）。
   - 确认时只按预览编号进行，请求不带参数值：在版本头写锁下比较 `baseVersion` 与当前版本，相同才把预览中保存的改动按现有规则写入（单条一条历史；导入每个改动一条历史，来源为文件名与行号），否则 409 不保存（BR-5）。这样“确认的就是看过的那份影响”。
   - 预览属于发起它的计划员与当前登录会话（会话标识只存 SHA-256 摘要），别人或登录过期后的确认、取消一律 404（ROLE-3、A-8、A-9）。
   - 同一预览重复确认：第一次确认把预览置为已确认并存下结果，后到的确认直接返回这份结果（A-10、AC-107）。
   - 现有的直接保存接口 `PUT /api/params/{storeCode}/{productCode}` 删除，不留绕过预览的保存入口（见第 11 节 D-2）。
2. **影响估算复用现有计算公式**（BR-2、AC6、AC16）：对比批次为预览时最近一个成功批次；每个门店商品用该批记下的当前库存（该批没有它时用预览时的当前库存，A-1）、该批计算日期起“新补货周期”天的需求预测，调用现有 `Calculator.calculate` 算出“改后”；“改前”取该批建议补货量。
3. **首次用上的批次与复核标记都在查询时按现有数据算出**，不新增写入路径（BR-6、BR-7、BR-8、FR-023）：首次用上的批次由 `param_revision` 与 `calc_batch.param_version_no` 推出，本次上线前的记录同样适用；复核标记由最近成功批次锁定的版本与之后的 `SINGLE` / `IMPORT` 修订推出。
4. **与计算的先后**由服务端在预览与确认的响应中给出（FR-018、AC8～AC10）：当前活动批次（现有 `BatchRepository#active`）、当前与将生成的版本号、下一次定时计算时间（与 `/api/schedule` 共用新抽出的 `ScheduleService`，保证与批次页一致）。读 PowerJob 定时规则一律在开启数据库事务之前进行，不在持有任何数据库锁或连接时等待网络（第 5.3、5.7 节）。
5. **导入记录**增加两种结果：`PENDING_CONFIRM`（显示“未确认，未生效”，预览出现时即写入，离开页面不需要再发请求）与 `CANCELLED`（“已取消，未生效”）（BR-9、A-4、A-5）。
6. **前端**在现有页面上增加预览、提示与标记，画面按已批准原型；离开导入页的询问：站内跳转用浏览器自带的 `window.confirm` 显示规定文字，关闭 / 刷新用浏览器自带的离开询问（文字由浏览器决定）；这一做法已由产品负责人按推荐决定（第 9 节 K-1、第 15 节）。

不新增外部依赖、服务、配置项与机密；不改部署声明与依赖声明（第 6 节）。

## 2. 改哪些文件与顺序

路径缩写同现状：`{be}` = `api/src/main/java/com/storeplanning/invplan`，`{web}` = `web/src`，`{it}` = `api/src/test/java/com/storeplanning/invplan/it`。按下列顺序实现，每步带上对应测试。

| 序 | 文件 | 改动 | 对应 |
|---|---|---|---|
| 1 | `api/src/main/resources/db/migration/V3__param_impact.sql`（新） | 新表 `param_preview`、`param_preview_item`；`param_import.status` 枚举增加 `PENDING_CONFIRM`、`CANCELLED`（第 4 节） | FR-005、BR-9 |
| 2 | `{be}/schedule/ScheduleService.java`（新）、`{be}/schedule/ScheduleController.java` | 把读取 PowerJob 定时规则的逻辑从控制器移到服务，控制器与“与计算的先后”共用；测试造数开关“定时规则读不到”（第 3.9 节） | FR-018、BR-10、ERR-6、A-11 |
| 3 | `{be}/impact/ImpactEstimator.java`（新）、`{be}/impact/ImpactItem.java`（新）、`{be}/impact/EstimateTestSwitches.java`（新，两个测试开关：估算失败、视为没有成功批次） | 估算：读对比批次、该批建议、需求预测，调用 `Calculator.calculate` | BR-1～BR-3、AC6、AC7、AC16、A-1 |
| 4 | `{be}/impact/EffectTimingService.java`（新） | 组装“与计算的先后”（定时规则在事务外先读好传入） | FR-018、AC8～AC10 |
| 5 | `{be}/impact/PreviewRepository.java`（新）、`{be}/impact/PreviewService.java`（新）、`{be}/impact/PreviewController.java`（新）、`{be}/impact/SessionKey.java`（新） | 预览的保存、读取明细、确认、取消、归属检查 | FR-004～FR-008、FR-013～FR-017、BR-5、ROLE-3、ERR-7、ERR-8 |
| 6 | `{be}/param/ParamService.java`、`{be}/param/ParamController.java`、`{be}/param/ParamRepository.java` | 删除 `save` 与 `PUT` 接口；新增单条预览入口；抽出共用的“写入修订 + 现值 + 版本”方法；修改历史增加首次用上的批次 | FR-001～FR-003、FR-006、FR-022、FR-023、BR-6 |
| 7 | `{be}/paramimport/ImportService.java`、`ImportController.java`、`ImportRepository.java`、`ImportResult.java` | 校验通过且有改动时写 `PENDING_CONFIRM` 并生成预览；重新查看影响、取消导入；生效改由确认执行 | FR-009～FR-017、BR-4、BR-9 |
| 8 | `{be}/suggestion/SuggestionRepository.java`、`SuggestionController.java`、`SuggestionDto.java`、`SuggestionFilter.java`、`{be}/export/ExportService.java` | 复核标记、条数、`reviewNeeded` 筛选与导出条件 | FR-024～FR-029、BR-7、BR-8、AC-110 |
| 9 | `{be}/testsupport/TestSupportController.java` | 三个只在测试环境开放的开关（第 3.9 节） | AC7、AC9、AC-101 的可测性 |
| 10 | `api/src/main/resources/static/openapi.yaml` | 按第 3 节更新契约；`OpenApiContractTest` 照旧检查一致 | 现状 1.5 |
| 11 | `{web}/main.tsx`、`{web}/App.tsx` | `BrowserRouter` 换成 `createBrowserRouter` + `RouterProvider`（路由表不变），以便导入页用 `useBlocker` | FR-015 |
| 12 | `{web}/api/types.ts`、`{web}/lib/labels.ts` | 新类型与文字（导入结果、首次用上、复核） | — |
| 13 | `{web}/components/EffectTiming.tsx`（新）、`{web}/components/ImpactTable.tsx`（新）、`{web}/components/StickyNotice.tsx`（新） | “与计算的先后 / 新参数什么时候生效”列表；改前改后明细表；常驻提示 | FR-018、FR-019、LF-003、LF-007、LF-008 |
| 14 | `{web}/components/ParamEditDialog.tsx`、`{web}/components/SingleImpactPreview.tsx`（新）、`{web}/pages/ParamsPage.tsx` | 编辑 → 估算中 → 预览 → 确认 / 返回修改 / 取消；冲突回到编辑框；估算失败只能重试或取消；常驻成功提示与行高亮 | FR-001～FR-008、FR-019、LF-001～LF-007 |
| 15 | `{web}/components/ParamHistoryDrawer.tsx` | “首次用上的批次”列与口径说明；入参改为门店商品的编码与名称，供补货建议页复用 | FR-022、LF-009、FR-027 |
| 16 | `{web}/pages/ImportPage.tsx`、`{web}/components/ImportImpactPreview.tsx`（新） | 四步步骤条、导入影响预览（统计、门店 / 商品标签、分页明细与筛选）、确认 / 取消 / 冲突 / 重试、常驻成功提示、最近导入新状态、离开询问 | FR-009～FR-017、FR-019、LF-010～LF-014 |
| 17 | `{web}/pages/SuggestionsPage.tsx`、`{web}/components/SuggestionDialogs.tsx`、`{web}/components/ReviewMark.tsx`（新） | 复核条数卡、“只看这些”、勾选筛选、标记与悬停说明、“参数历史”入口；导出带 `reviewNeeded` | FR-025～FR-029、LF-015、LF-016 |
| 18 | `{web}/styles.css` | 新样式（沿用原型 `style.css` 的类名与配色） | LF-* |
| 19 | 测试（第 8、13、14 节） | 新增单元、集成、端到端用例；按第 14 节修改受影响的已有测试 | 全部 |
| 20 | `.ai-delivery/features/002-v1/runtime/deployment.json`（新） | 本 Feature 的开发者命令（第 8 节） | — |

## 3. 接口契约

契约文件仍为 `api/src/main/resources/static/openapi.yaml`（`GET /api/openapi.yaml`），按本节更新，`OpenApiContractTest` 检查实现与契约一致。以下接口都要求登录（未登录 401，现状规则）；写请求要求 CSRF（现状规则）；错误体沿用现状 `{code, message, param?, fieldErrors?, …}`，本节写明的附加字段放在错误体顶层。查询参数沿用 `@AllowedQuery`：未声明的参数名、重复、空值、类型或范围不对一律 400 `INVALID_QUERY_PARAM` 并给出 `param`（现状 1.8）。时间为业务时区带偏移的 ISO-8601（现状）。

### 3.1 共用结构

`ParamValues`：`{safetyDays: int, cycleDays: int, moq: int}`（现状取值规则）。

`CompareBatch`（对比批次，BR-1）：`{batchNo: string, paramVersionNo: int, calcDate: "YYYY-MM-DD"}`；没有成功批次时整个字段为 `null`（ERR-4）。

`ImpactItem`（一个门店商品的影响，BR-2、BR-3）：

| 字段 | 类型 | 含义 |
|---|---|---|
| `storeCode`、`storeName`、`productCode`、`productName` | string | 门店商品 |
| `rowNo` | int \| null | 导入文件中的行号；单条为 `null` |
| `before` | ParamValues \| null | 参数现值（预览时）；原来缺少参数为 `null`（“新建”） |
| `after` | ParamValues | 新值 |
| `inBatch` | boolean | 对比批次中有没有它的建议；没有对比批次时为 `false` |
| `batchParams` | ParamValues \| null | 对比批次计算它时所用的参数（`inBatch=false` 时为 `null`） |
| `currentStock` | int \| null | 估算用的当前库存：`inBatch` 时为该批记下的值，否则为预览时的当前库存（A-1）；没有对比批次时为 `null` |
| `suggestedStockBefore`、`suggestedStockAfter` | int \| null | 建议库存改前（该批）、改后（估算） |
| `qtyBefore` | int \| null | 改前建议补货量 = 该批 `suggested_qty`；`inBatch=false` 时为 `null`（页面显示“该批未参与计算”） |
| `qtyAfter` | int \| null | 改后建议补货量（估算）；没有对比批次时为 `null` |
| `qtyDiff` | int \| null | `qtyAfter − qtyBefore`；任一为 `null` 时为 `null` |
| `qtyChanged` | boolean | `inBatch=false` 且有对比批次时为 `true`（新增参与计算）；否则 `qtyAfter ≠ qtyBefore`；没有对比批次时为 `false` |
| `suggestionStatus` | `PENDING` \| `ADJUSTED` \| `CONFIRMED` \| null | 该建议在对比批次中的状态（预览时） |

`EffectTiming`（与计算的先后，FR-018）：

| 字段 | 类型 | 含义 |
|---|---|---|
| `currentVersion` | int | 预览中：当前参数版本；确认后：新参数版本（AC10） |
| `nextVersion` | int \| null | 预览中：确认后将生成的版本号（`currentVersion + 1`）；确认后为 `null` |
| `activeBatch` | `{batchNo, status: "QUEUED"\|"RUNNING", paramVersionNo: int}` \| null | 当前排队或计算中的批次；没有时为 `null` |
| `schedule` | `{available: boolean, nextTriggerAt: string \| null, description: string}` | 下一次定时计算；与 `GET /api/schedule` 同一来源；`registered=false`、任务未启用或没有下一次触发时间时 `available=false`、`nextTriggerAt=null`（A-11） |

页面按 `EffectTiming` 写出 FR-018 第 1～5 项（第 5.7 节），文字不在接口里拼。

### 3.2 单条影响预览（替换现有直接保存）

**删除** `PUT /api/params/{storeCode}/{productCode}`（D-2）。

**`POST /api/params/{storeCode}/{productCode}/impact-preview`** — 请求体 `{safetyDays, cycleDays, moq}`（与原 `PUT` 相同的 JSON 取值规则，`ParamService.validate` 不变）。

| 结果 | 状态与内容 |
|---|---|
| 三项都与现值相同 | 200 `{changed: false, currentVersion: int, item: ParamItem, preview: null}`（页面提示“没有改动，未保存。参数版本不变。”，FR-002） |
| 有改动（或原来缺少参数） | 200 `{changed: true, currentVersion: int, item: ParamItem, preview: SinglePreview}` |
| 参数不合规则 | 400 `VALIDATION_FAILED`，`fieldErrors` 与现状相同（ERR-1） |
| 门店商品不存在 | 404 `STORE_PRODUCT_NOT_FOUND`（现状） |
| 估算失败 | 503 `IMPACT_ESTIMATE_FAILED`，`message` “暂时无法估算这次修改的影响，参数没有保存”；不写任何数据（FR-008） |

`SinglePreview`：`{previewId: string(UUID), kind: "SINGLE", baseVersion: int, createdAt: string, item: ImpactItem, compareBatch: CompareBatch | null, impact: {changedCount: 0|1, newlyIncludedCount: 0|1} | null, timing: EffectTiming}`。`impact` 在没有对比批次时为 `null`。`item.before` 为 `null` 表示原来缺少参数。

### 3.3 导入（上传接口的结果改变）

**`POST /api/param-imports`**（路径与 multipart 字段 `file` 不变）。`ImportResult` 现有字段不变，`status` 增加 `PENDING_CONFIRM`，并新增两个字段：

| 字段 | 类型 | 含义 |
|---|---|---|
| `preview` | ImportPreview \| null | `status=PENDING_CONFIRM` 且估算成功时有值 |
| `estimateFailed` | boolean | `status=PENDING_CONFIRM` 且估算失败时为 `true`（页面只给“重试”“取消导入”，FR-017） |

- 类型不对、超大、无法读取、没有数据行、缺列、超行数、逐行错误：与现状相同（`REJECTED`），不出预览（FR-009、AC5）。
- 全部与现值相同：与现状相同（`NO_CHANGE`）。
- 校验全部通过且有改动：导入记录写为 `PENDING_CONFIRM`（`createdCount`、`updatedCount`、`unchangedCount` 为相对预览时现值的条数，`versionAfter = versionBefore`），参数不生效，返回预览（FR-010）。

`ImportPreview`：

| 字段 | 类型 | 含义 |
|---|---|---|
| `previewId`、`kind: "IMPORT"`、`baseVersion`、`createdAt` | — | 同单条 |
| `importId`、`fileName`、`dataRowCount` | — | 导入记录 |
| `updatedCount`、`createdCount`、`unchangedCount`、`revisionCount` | int | 修改、新建、与现值相同条数；`revisionCount = updatedCount + createdCount` |
| `compareBatch` | CompareBatch \| null | 对比批次 |
| `impact` | object \| null | `{changedCount, newlyIncludedCount, unchangedQtyCount, qtyBeforeTotal, qtyAfterTotal, qtyDiffTotal, confirmedCount}`：会变化的建议条数（含新增参与计算）、其中新增参与计算条数、数量不变条数、本次涉及的门店商品建议补货量合计改前（不在批中的按 0 计）与改后及差值、其中该批状态为已确认的条数；没有对比批次时为 `null` |
| `stores`、`products` | `[{code, name, count}]` | 涉及的门店、商品（只含与现值不同的门店商品），`count` 为涉及的门店商品数，按编码升序（FR-011 第 5 项） |
| `timing` | EffectTiming | 与计算的先后 |

明细逐条经第 3.5 节分页读取。

**`POST /api/param-imports/{importId}/impact-preview`**（重新查看影响 / 估算失败后重试，FR-016、FR-017、R5）— 无请求体。只对本人的、结果为 `PENDING_CONFIRM` 的导入记录有效：从 MinIO 读回这份已上传文件，按现有规则重新解析、校验，并按最新参数重新比对、估算；这次导入此前未确认的预览置为 `SUPERSEDED`（之后确认它返回 409 `PREVIEW_SUPERSEDED`）。返回 200 `ImportResult`（同上传；现在全部与现值相同时记录改为 `NO_CHANGE` 并返回 `NO_CHANGE`）。错误：404 `IMPORT_NOT_FOUND`（不存在或不是本人的）；409 `IMPORT_NOT_PENDING`（已成功、已取消、没有改动或未生效，`message` “这次导入已结束，不能再查看影响”）；读不到文件 503 `DEPENDENCY_UNAVAILABLE`（现状）。

**`POST /api/param-imports/{importId}/cancellation`**（取消导入，FR-014）— 无请求体。本人的 `PENDING_CONFIRM` 导入记录改为 `CANCELLED`，它未确认的预览置为 `CANCELLED`；返回 200 `ImportRecord`。已是 `CANCELLED` 的再取消返回 200（幂等）。错误：404 `IMPORT_NOT_FOUND`；409 `IMPORT_NOT_PENDING`。加锁按第 5.3 节：读已提交级别下先按主键锁导入记录，再锁这次导入的预览行（有没有预览行都一样，不加空隙锁），不碰版本头；与同一导入的“确认导入”或“重新查看影响 / 重试”同时到达时，后拿到导入记录锁的一方看到对方的结果：确认在先 → 取消返回 409 `IMPORT_NOT_PENDING`（记录已为 `APPLIED`）；取消在先 → 确认返回 409 `PREVIEW_CANCELLED`，重试返回 409 `IMPORT_NOT_PENDING`；重试在先 → 取消把重试新生成的预览一并置为 `CANCELLED`，返回 200。

**`GET /api/param-imports`**：`ImportRecord.status` 取值增加 `PENDING_CONFIRM`（页面“未确认，未生效”）与 `CANCELLED`（“已取消，未生效”）；其余不变（BR-9）。

### 3.4 确认与取消（单条与导入共用）

**`POST /api/param-previews/{previewId}/confirmation`** — 无请求体。

| 结果 | 状态与内容 |
|---|---|
| 版本未变，第一次确认 | 200 `ConfirmResult`，`duplicate=false`；参数按预览中保存的改动生效（FR-006、FR-013） |
| 已确认过（重复确认） | 200 同一份 `ConfirmResult`（存于预览记录），`duplicate=true`；不再写任何数据（A-10、AC-107） |
| 当前版本 ≠ `baseVersion` | 409 `PARAM_VERSION_CHANGED`，`message` “参数已被他人修改，请重新查看影响后再保存”，附加 `previewVersion: int`、`currentVersion: int`；不写任何数据（FR-007、FR-016、AC17） |
| 预览已取消 | 409 `PREVIEW_CANCELLED`，“这份影响预览已取消，参数没有保存” |
| 预览已被同一导入的“重新查看影响”替代 | 409 `PREVIEW_SUPERSEDED`，“这份影响预览已失效，请重新查看影响后再保存” |
| 预览不存在、不是本人的、或不是在当前登录会话中生成的 | 404 `PREVIEW_NOT_FOUND`，“影响预览不存在或已失效”（ROLE-3、A-9） |

`ConfirmResult`：`{previewId, kind: "SINGLE"|"IMPORT", versionBefore: int, versionAfter: int, revisionCount: int, item: ParamItem | null（单条：保存后的门店商品）, importRecord: {id, fileName, dataRowCount, createdCount, updatedCount, unchangedCount} | null（导入）, timing: EffectTiming（按确认那一刻，A-3）, duplicate: boolean}`。确认导入后导入记录改为 `APPLIED`、`version_after` 为新版本（显示“成功 → v新版本”）。

**`POST /api/param-previews/{previewId}/cancellation`** — 无请求体。`PENDING` 的预览置为 `CANCELLED`，导入预览同时把导入记录改为 `CANCELLED`；已是 `CANCELLED` 或 `SUPERSEDED` 的返回 200（幂等）。返回 200 `{previewId, status, currentVersion}`。错误：404 `PREVIEW_NOT_FOUND`；409 `PREVIEW_CONFIRMED`（已确认，不能取消）。

### 3.5 预览明细

**`GET /api/param-previews/{previewId}/items`**（FR-012、R6、AC-109）— 返回 `Page<ImpactItem>`，按门店编码、商品编码升序。只读本人、当前会话的预览（否则 404 `PREVIEW_NOT_FOUND`），已确认或已取消的仍可读。

| 查询参数 | 允许的取值 | 缺省 | 不合要求时 |
|---|---|---|---|
| `storeCode` | 已有门店编码（1～16 字符） | 不按门店筛选 | 400 `INVALID_QUERY_PARAM`，`param=storeCode`（空值“不能为空”；不存在“门店不存在”）；门店存在但不在本次预览中时返回空列表 |
| `changedOnly` | `true`、`false` | `false` | 400 `INVALID_QUERY_PARAM`，`param=changedOnly`，“取值不在允许的范围内（false、true）” |
| `page` | ≥ 1 的整数 | 1 | 400（现状规则） |
| `size` | 1～200 的整数 | 50 | 400（现状规则） |

`changedOnly=true` 只返回 `qtyChanged=true` 的条目。未识别的参数名一律拒绝（与本服务现有接口一致）。

### 3.6 修改历史

**`GET /api/params/{storeCode}/{productCode}/history`**：`HistoryEntry` 新增 `firstUse`（FR-022、FR-023、BR-6），其余字段、记录范围、排序不变：

| 字段 | 类型 | 取值 |
|---|---|---|
| `firstUse.kind` | string | `USED`（有首次用上的批次）、`NOT_YET_USED`（“尚未被计算批次使用”）、`SUPERSEDED`（“未被任何批次使用（已被后续修改替代）”） |
| `firstUse.batchNo` | string \| null | `USED` 时为批次号 |
| `firstUse.batchStatus` | `QUEUED`\|`RUNNING`\|`SUCCEEDED`\|`FAILED` \| null | `USED` 时为该批当前状态 |

### 3.7 补货建议与导出

**`GET /api/suggestions/overview`**：`OverviewBatch` 新增 `reviewCount: int | null` —— 所示批次为最近成功批次时为带复核标记的建议条数，否则 `null`（FR-026、AC14 细化）。

**`GET /api/suggestions`**：
- 新增查询参数 `reviewNeeded`：允许 `true`、`false`，缺省 `false`；`true` 时只列带复核标记的建议，可与 `storeCode`、`keyword`、`status` 同时使用。取值不合要求 400 `INVALID_QUERY_PARAM`（`param=reviewNeeded`）；`batchNo` 不是最近成功批次而 `reviewNeeded=true` 时 400 `INVALID_QUERY_PARAM`（`param=reviewNeeded`，“较早的批次没有复核标记”）（AC-109）。
- `SuggestionDto` 新增 `review: ReviewInfo | null`：只在最近成功批次、状态为 `CONFIRMED`、且该门店商品在该批锁定版本之后有过 `SINGLE`/`IMPORT` 修订时有值（BR-7）；`ReviewInfo` = `{batchParamVersion: int, latestChange: {versionNo, changedAt, changedByName, sourceType: "SINGLE"|"IMPORT", importFileName: string|null, importRowNo: int|null}, currentSameAsBatch: boolean}`（R10；`currentSameAsBatch=true` 时悬停说明注明“仍算修改过”）。

**`POST /api/exports`**：请求体新增可选 `reviewNeeded`（JSON 布尔，缺省 `false`）。非布尔 → 400 `VALIDATION_FAILED`（`fieldErrors[0].field = reviewNeeded`，沿用本接口现有的请求体校验写法）；`true` 而批次不是最近成功批次 → 400 `VALIDATION_FAILED`（同上，“较早的批次没有复核标记”）。`true` 时导出行只含带复核标记的建议（同时符合其他条件），筛选条件文字末尾加“参数已变，建议复核”（与其他条件用“，”连接；只有它时就是这几个字），写入文件第 3 行与响应 `filtersText`；文件名、列与格式不变，各行不加标记（FR-028、FR-029、AC-110）。没有符合条件的建议时仍 400 `EMPTY_RESULT`（现状）。

### 3.8 不变的接口

`/api/params`、`/api/params/summary`、`/api/batches*`、`/api/schedule`（响应不变，内部改为调用 `ScheduleService`）、`/api/suggestions/{id}/*`、`/api/exports/{id}*`、`/api/auth/*`、`/api/admin/*` 不变。服务之间（RabbitMQ 消息、PowerJob）不变。

### 3.9 只在测试环境开放的造数入口（新增三个）

沿用现状 1.9 的规则（请求头 `X-Test-Support-Token`；没有注入令牌时 404；不要求登录、不检查 CSRF）。三个开关都按计划员登录名生效，避免影响同时运行的冒烟用例：

| 入口 | 请求体 | 作用 | 对应 |
|---|---|---|---|
| `PUT /api/test-support/schedule-unavailable` | `{loginName: string, unavailable: boolean}` | 设置或解除：该计划员读定时规则时按“读不到”处理（`/api/schedule` 返回 `registered=false`，`EffectTiming.schedule.available=false`）；Redis 键 `invplan:test:schedule-unavailable:{loginName}`，最长 35 分钟 | AC9、ERR-6 |
| `PUT /api/test-support/impact-estimate-failure` | `{loginName: string, failing: boolean}` | 设置或解除：该计划员的影响估算抛出失败（单条 503 `IMPACT_ESTIMATE_FAILED`，导入 `estimateFailed=true`）；Redis 键 `invplan:test:impact-estimate-failure:{loginName}`，最长 35 分钟 | AC-101、FR-008、FR-017 |
| `PUT /api/test-support/no-successful-batch` | `{loginName: string, enabled: boolean}` | 设置或解除：该计划员的影响估算按“还没有成功批次”处理（对比批次取不到，`compareBatch=null`、`impact=null`，各条目 `inBatch=false`、估算列为空）；只影响该计划员的预览估算，不影响补货建议页、批次页、修改历史与确认保存；Redis 键 `invplan:test:no-successful-batch:{loginName}`，最长 35 分钟 | AC7、ERR-4 |

三个入口都返回 204；`loginName` 不是已有账号时 400 `VALIDATION_FAILED`。没有注入测试令牌时，读取这些键的代码不生效（同现状计算暂停开关的做法）。

## 4. 数据模型（`V3__param_impact.sql`，新增迁移）

沿用现状约定：utf8mb4 / `utf8mb4_bin`；时间列 `DATETIME(3)` 存 UTC，由应用写入，不用数据库时间函数与列默认值（`NoDatabaseTimeFunctionsTest` 会检查新迁移）。

**`param_import`**：`status` 改为 `ENUM('APPLIED','NO_CHANGE','REJECTED','PENDING_CONFIRM','CANCELLED') NOT NULL`（只增加取值，已有记录不变）。`PENDING_CONFIRM` 记录的 `created_count`、`updated_count`、`unchanged_count` 写预览时的条数，`version_after` 为空；确认后改为 `APPLIED` 并写 `version_after`。

**`param_preview`**（每份影响预览一行）：

| 列 | 类型 | 约束 / 含义 |
|---|---|---|
| `id` | CHAR(36) | 主键，UUID |
| `kind` | ENUM('SINGLE','IMPORT') | NOT NULL |
| `status` | ENUM('PENDING','CONFIRMED','CANCELLED','SUPERSEDED') | NOT NULL |
| `planner_id` | BIGINT | NOT NULL，发起的计划员 |
| `planner_name` | VARCHAR(32) | NOT NULL，显示名（写修改历史用） |
| `session_key` | CHAR(64) | NOT NULL，发起时会话标识的 SHA-256 十六进制摘要（不存会话标识本身） |
| `base_version` | INT | NOT NULL，打开预览时的当前参数版本 |
| `import_id` | BIGINT NULL | 导入预览所属的导入记录；外键到 `param_import(id)` |
| `store_code`、`product_code` | VARCHAR(16) NULL | 单条预览的门店商品 |
| `compare_batch_id` | BIGINT NULL | 对比批次；外键到 `calc_batch(id)`；没有成功批次时为空 |
| `created_at` | DATETIME(3) | NOT NULL |
| `decided_at` | DATETIME(3) NULL | 确认、取消或被替代的时间 |
| `version_after` | INT NULL | 确认后生成的版本 |
| `result_json` | MEDIUMTEXT NULL | 确认结果（`ConfirmResult` 的 JSON），重复确认时原样返回 |

索引：`KEY idx_pp_import (import_id)`、`KEY idx_pp_planner (planner_id, created_at)`。

**`param_preview_item`**（预览中的每个门店商品；单条一行，导入为与现值不同的每个门店商品一行）：

| 列 | 类型 | 约束 / 含义 |
|---|---|---|
| `preview_id` | CHAR(36) | NOT NULL，外键到 `param_preview(id)` |
| `store_code`、`product_code` | VARCHAR(16) | NOT NULL |
| `row_no` | INT NULL | 导入文件行号 |
| `before_safety_days`、`before_cycle_days`、`before_moq` | SMALLINT / SMALLINT / INT NULL | 预览时现值；全空表示原来缺少参数 |
| `safety_days`、`cycle_days`、`moq` | SMALLINT / SMALLINT / INT | NOT NULL，新值（确认时写入的就是这三列） |
| `in_batch` | BOOLEAN | NOT NULL |
| `batch_safety_days`、`batch_cycle_days`、`batch_moq` | SMALLINT / SMALLINT / INT NULL | 对比批次所用参数 |
| `current_stock` | INT NULL | 估算用库存 |
| `suggested_stock_before`、`suggested_stock_after` | INT NULL | 建议库存改前、改后 |
| `qty_before`、`qty_after` | INT NULL | 建议补货量改前、改后 |
| `qty_changed` | BOOLEAN | NOT NULL |
| `suggestion_status` | VARCHAR(16) NULL | 预览时该建议的状态 |

主键 `(preview_id, store_code, product_code)`（明细按这个顺序分页）。一份导入预览最多 300 行（预置门店商品共 300 个，文件中重复的门店商品按现有规则是错误）。

**不改的表**：`param_revision`、`param_current`、`param_version`、`param_head`、`calc_batch`、`suggestion`、`export_file` 结构不变。“首次用上的批次”与复核标记由现有列推出（第 5.4、5.5 节）。预览记录与明细不清理（与现状导入记录、导出记录一致，现状 1.12），数据量按每次预览 ≤ 300 行计。

## 5. 关键机制

### 5.1 单条预览（FR-001～FR-005、FR-008）

`PreviewService.previewSingle` 先在事务外读定时规则（`ScheduleService.read`，第 5.7 节），再在一个事务中（MySQL 缺省可重复读，第一条读取建立快照，因此版本号、现值、批次、建议互相一致）：
1. 门店商品存在（否则 404）→ `ParamService.validate`（不变）。
2. 读 `param_head.current_version`（不加锁）为 `baseVersion`；读 `param_current` 现值；三项相同 → 返回 `changed=false`，不写任何数据。
3. `ImpactEstimator.estimate(List<变更>)` → `ImpactItem`；抛错时整个事务回滚、返回 503 `IMPACT_ESTIMATE_FAILED`，日志只记异常类名（SEC-3）。
4. 插入 `param_preview`（`PENDING`）与 1 行 `param_preview_item`；组装 `EffectTiming`；返回。

### 5.2 估算（BR-1～BR-3、AC6、AC16、A-1）

`ImpactEstimator`：
1. 对比批次 = `BatchRepository#latestSuccessful`（现状“最近成功批次”的同一取法）；没有则所有条目 `inBatch=false`、估算列为空，`impact=null`（ERR-4）。
2. 一次读出该批全部建议（`suggestion` 按 `batch_id`，≤ 300 行）：`current_stock`、`suggested_stock`、`suggested_qty`、`status`、三项参数。
3. 一次读出 `demand_forecast` 中 `[calc_date, calc_date + 29]` 的预测（补货周期最大 30，现状规则）；`ForecastSeeder` 只补不删，批次计算日期起的预测一直在库中（现状 1.7）。
4. 每个条目：库存 = 在批中取该批 `current_stock`，否则取 `store_product.current_stock`；预测之和 = 计算日期起“新补货周期”天之和（缺任何一天 → 估算失败，与计算失败同一口径）；`Calculator.calculate(新值, 库存, 和)` 得改后建议库存与补货量；改前取该批的 `suggested_stock`、`suggested_qty`。
5. 测试开关（`EstimateTestSwitches`，第 3.9 节）：“影响估算失败”存在时，对该计划员直接抛出估算失败；“视为没有成功批次”存在时，第 1 步对该计划员按没有对比批次处理（之后的写入与确认流程不变，因此 AC7 的“仍可确认保存”走的是真实路径）。

因为“改后”与真实计算调用同一个 `Calculator.calculate`、同一输入口径，AC16 成立（库存与预测不变、计算日期相同时，新批次的建议补货量等于“改后”）。

### 5.3 确认、取消与版本检查（FR-006、FR-007、FR-013～FR-016、BR-5、ERR-8、ROLE-3）

锁顺序（全部写路径一致，避免死锁）：`param_head` → `param_import` → `param_preview` → `param_current`。导入记录在预览之前锁：同一导入的预览只在持有这条导入记录锁时才会新建或改状态，所以先锁导入记录后，按导入编号查到的预览行就是全部，不会有别的事务同时插入。

隔离级别：会加锁或写预览行的事务——确认（单条与导入）、取消预览、取消导入、重新查看影响 / 重试、上传的事务 B——用 `PreviewService` 中单独的 `TransactionTemplate`，隔离级别读已提交（`Isolation.READ_COMMITTED`）；其他事务（单条预览第 5.1 节、上传的事务 A、现有的批次与建议事务）不变。理由：在数据库缺省的可重复读级别下，按 `import_id` 的加锁查询没有命中行时会锁住 `idx_pp_import` 上的一段空隙，空隙锁之间互不排斥，却挡住别的事务往这段空隙插入；估算失败后同时“重试”和“取消导入”，或两个不同导入同时重试（空隙相邻），都可能各持空隙锁再等对方，数据库回滚一方，那一方看到 500（计划审查意见，第 16 节第 6 条）。读已提交下加锁查询只锁命中的行，不锁空隙。

读已提交对读取的影响：确认在版本头写锁下读当前版本与现值，不受影响；重新查看影响的事务按“先读 `param_head.current_version` 作 `baseVersion`、再读现值”的顺序读——两次读取之间若别人确认了保存，`baseVersion` 是旧版本，这份预览确认时必然 409 `PARAM_VERSION_CHANGED`，不会按混杂的现值保存；估算读的批次建议按批次编号读、需求预测只补不改，结果不变。前提见第 10 节 H-4。

`confirm(previewId, planner, session)`：
0. **事务外**先读定时规则 `ScheduleService.read(planner)`（经 PowerJob，网络读取）。这一步不开事务、不占数据库连接、不持有任何锁；PowerJob 慢或连不上时只拖慢这一次确认的响应，不拖住批次创建与别人的保存（计划审查意见，第 16 节第 1 条）。读不到按 `available=false`（现有逻辑）。

然后开一个事务：
1. `ParamVersionService.lockForWrite()`（版本头写锁，现状做法，与批次创建的共享锁互斥）。
2. 不加锁读预览行的 `kind`、`import_id`（创建后不变）；不存在 → 404。导入预览：`SELECT … FROM param_import WHERE id=? FOR UPDATE`（按主键锁导入记录）。
3. `SELECT … FROM param_preview WHERE id=? FOR UPDATE`；`planner_id` 不同、`session_key` 不等于当前会话摘要 → 404。
4. `CONFIRMED` → 返回 `result_json`（`duplicate=true`）；`CANCELLED` / `SUPERSEDED` → 409。导入预览的导入记录已不是 `PENDING_CONFIRM` 时（正常不会出现，取消导入会在同一导入记录锁下把预览一并置为已取消）按 409 `PREVIEW_CANCELLED` 处理。
5. 当前版本 ≠ `base_version` → 409 `PARAM_VERSION_CHANGED`（附两个版本号），不写数据；预览保持 `PENDING`（之后再确认仍是 409，因为版本只增不减）。
6. 版本相同：按 `param_preview_item` 写入。由于版本未变，现值必定等于预览时记下的 `before_*`，所以写入内容就是计划员看到的那份。共用方法 `ParamRepository`/`ParamService.applyRevisions`（由原 `save` 与 `ImportService.apply` 抽出，规则不变）：插入 `param_revision`（单条 `SINGLE`；导入 `IMPORT` + 导入编号 + 文件名 + 行号）、`upsertCurrent`、`createVersion`（来源摘要与现状相同）；导入再把导入记录改为 `APPLIED`、写 `version_after`。
7. 在同一事务内读活动批次（`BatchRepository#active`，同库单行查询，走 `active_slot` 唯一索引，不涉及网络），与第 0 步读好的定时规则一起组装 `EffectTiming`（`currentVersion = versionAfter`，A-3）与 `ConfirmResult`，预览置 `CONFIRMED` 并写 `decided_at`、`version_after`、`result_json`，然后提交。活动批次留在锁内读的理由：持有写锁期间不可能新建批次，读到的正是“保存这一刻”的活动批次；放到加锁前读会漏掉其间新建、仍用旧版本的批次，放到提交后读则可能把已用上新版本的批次说成“新参数不影响这一批”（第 16 节第 1 条）。
8. 第 0 步读到的定时规则与提交时刻相差的只是等锁与写入的时间（通常为毫秒级），满足 A-3“按保存那一刻”；AC10 的新版本号取自第 6 步的确认结果，与读取时机无关。

`cancel`（取消预览，`/api/param-previews/{id}/cancellation`）：不加锁读 `kind`、`import_id`；导入预览先锁导入记录，再锁预览行 → 预览置 `CANCELLED`，导入记录仍为 `PENDING_CONFIRM` 时改 `CANCELLED`；单条预览只锁预览行。不碰版本头与参数。

`cancelImport`（取消导入，`/api/param-imports/{id}/cancellation`）：`SELECT … FROM param_import WHERE id=? FOR UPDATE`（按主键）→ 检查归属与状态 → `SELECT … FROM param_preview WHERE import_id=? FOR UPDATE`（读已提交，只锁命中的行；估算失败时没有预览行，也不锁空隙）→ 未确认的预览置 `CANCELLED`、记录置 `CANCELLED`。

“重新查看影响 / 重试”（第 5.6 节第 3 步）同样先锁导入记录、再锁预览行，然后插入新预览。

三条路径与确认（版本头 → 导入记录 → 预览）的锁顺序一致，同一导入上的任意两个操作同时到达时，后到的一方在导入记录锁上排队，拿到锁后看到先到一方已提交的结果（第 3.3 节写明各种先后的结果），不会互相等待。由于预览行只在持有导入记录锁时新建，取消导入拿到导入记录锁后查到的就是这次导入的全部预览，不会漏掉重试刚生成的那份。（计划审查意见，第 16 节第 2、6 条）

### 5.4 首次用上的批次（BR-6、FR-022、FR-023、AC12、AC13、AC-105、AC-106）

`ParamRepository#history` 在现有查询上为每条修订 `r`（门店 s、商品 p、版本 v）求：
- `next_v` = 同一门店商品 `version_no > v` 的最小修订版本（任何来源，含测试恢复 `TEST_RESET`，因为它同样改变了现行参数）；
- 首次用上的批次 = `calc_batch` 中 `status <> 'SKIPPED'`、`param_version_no >= v`、且（`next_v` 为空或 `param_version_no < next_v`）的 `id` 最小的一行（`id` 按创建顺序递增，批次创建在触发锁内，现状 1.7；不用 `started_at`，因为测试入口会改它）。
- 有 → `USED` + 批次号 + 当前状态；没有且 `next_v` 不为空 → `SUPERSEDED`；否则 `NOT_YET_USED`。
批次状态变化（计算中 → 成功 / 失败）后下次查询即显示新状态。历史记录条数、顺序、来源不变（EX-3）。

### 5.5 复核标记（BR-7、BR-8、FR-025～FR-029、AC14、AC15、AC-103、AC-104）

- 只在所查批次 = 当前最近成功批次时计算；`V` = 该批 `param_version_no`。
- 条件：`s.status = 'CONFIRMED' AND EXISTS (SELECT 1 FROM param_revision r WHERE r.store_code = s.store_code AND r.product_code = s.product_code AND r.version_no > V AND r.source_type IN ('SINGLE','IMPORT'))`（使用现有索引 `idx_pr_sp_ver`）。与建议何时确认无关（AC-104）；改回原值也算（意图假设 7）。
- `reviewCount`：同一条件在该批上 `COUNT(*)`。
- 列表：`reviewNeeded=true` 时把条件加进现有 `where`（列表与导出共用 `SuggestionFilter`，现状做法）；页内每条带标记的建议另用一次查询取 `version_no > V` 的最新一条 `SINGLE`/`IMPORT` 修订（版本、时间、修改人、来源、文件名、行号），并与 `param_current` 比较是否与该批所用参数相同（`currentSameAsBatch`）。
- 新的批次成功后，“最近成功批次”随之改变，原批次自动不再显示（BR-8），不需要任何写入。
- 导出：`ExportService.create` 读 `reviewNeeded`，同一 `SuggestionFilter` 取行；`SuggestionFilter.describe` 末尾追加“参数已变，建议复核”；`ExportWorkbook` 不改（FR-028）。

### 5.6 导入（FR-009～FR-017、BR-4、BR-9、A-4～A-6）

`ImportService.importFile`：类型、大小、存 MinIO、解析、逐行校验与现状相同；全部通过后：
1. 事务 A（快照读）：读 `baseVersion` 与现值，算出与现值不同的行（与现状 `apply` 同一比较）；没有 → 插入导入记录 `NO_CHANGE`（现状结果，`version_after` 为空，与现状一致）。有 → 插入导入记录 `PENDING_CONFIRM`（导入时间、导入人沿用上传时，A-6）并提交（这样估算失败时记录仍是“未确认，未生效”）。
2. 事务外读定时规则（第 5.7 节）；事务 B（读已提交，第 5.3 节）：先按主键锁导入记录，记录已不是 `PENDING_CONFIRM`（其间经接口取消）时不插入预览、按记录现状返回；否则估算（同 5.2）并插入 `param_preview`（`IMPORT`）与各条 `param_preview_item`；估算失败 → 返回 `estimateFailed=true`，记录保持 `PENDING_CONFIRM`。
3. “重新查看影响 / 重试”（`/api/param-imports/{id}/impact-preview`）：先在事务外检查归属与状态、从 MinIO 读回 `object_key` 的文件并解析校验、读定时规则（网络读取都不在锁内）；再开一个读已提交的事务，按第 5.3 节顺序先锁导入记录、再锁本次导入的预览行，复查记录仍为 `PENDING_CONFIRM`（否则 409 `IMPORT_NOT_PENDING`），把 `PENDING` 预览置 `SUPERSEDED`，先读 `baseVersion`、再读现值（第 5.3 节“读已提交对读取的影响”），重复第 1、2 步的比较与估算（第 1 步改为更新同一导入记录的条数与 `version_before`，不新建记录，A-5），插入新预览。
4. 确认、取消见 5.3；离开页面不发请求，记录保持 `PENDING_CONFIRM`（“未确认，未生效”）。
5. 日志：只记条数与结果代码（沿用现状写法），不记文件内容与参数值（SEC-3）。

### 5.7 与计算的先后（FR-018～FR-020、AC8～AC10、R11、A-3）

- `EffectTimingService.build(currentVersion, nextVersion, schedule)`：在调用方事务内读 `BatchRepository#active()`；`schedule` 由调用方在开启事务之前用 `ScheduleService.read(planner)` 读好传入（即现 `ScheduleController` 的读取逻辑，含 `registered`、`enabled`、`nextTriggerAt`，任务未启用或没有下一次时间都按不可用，A-11；异常时按读不到，现有逻辑）。`EffectTimingService` 本身不访问 PowerJob，因此预览、确认、重新查看影响的事务里都没有网络读取。不为这次读取另设超时：它已不在事务和锁内，`/api/schedule` 的现有行为也不变。
- 页面写法（`EffectTiming.tsx`，标题预览中“与计算的先后”，保存后“新参数什么时候生效”，LF-008）：
  1. 有 `activeBatch`：“批次 {batchNo} 正在{排队/计算}，使用参数版本 v{paramVersionNo}。**新参数不影响这一批，从之后新建的批次开始生效。**”；没有：“当前没有批次在排队或计算中。”
  2. 预览：“确认后生成参数版本 v{nextVersion}（当前 v{currentVersion}），从保存之后新建的第一个计算批次开始生效（定时或手动触发都算）。”；保存后：“新参数版本 v{currentVersion} 从之后新建的第一个计算批次开始生效（定时或手动触发都算）。”
  3. 下一次定时计算：`Intl.DateTimeFormat('zh-CN')`（现有 `formatDateTime`）+ `description`；不可用时警示色“暂时无法获取下一次定时计算时间”。
  4. 有 `activeBatch` 且有下一次时间时补：“如果到时批次 {batchNo} 仍在计算，这次定时计算会被跳过。”
  5. “保存参数不会自动开始计算。” + 链接“去计算批次”（`/batches`）。
- 批次锁定版本的现有规则不改（FR-020）：批次创建时的共享锁与确认时的写锁互斥，现状机制保证。

### 5.8 前端流程

- **单条**（`ParamEditDialog` 内部状态：`edit` → `estimating` → `preview` / `failed`）：提交按钮“下一步：查看影响”，上方说明“提交后先显示这次修改的影响，此时还没有保存。”（LF-001）；`changed=false` 时关闭并提示“没有改动，未保存。参数版本不变。”（FR-002）；预览弹窗按 LF-002、LF-004 排布；“返回修改”回到 `edit` 并保留输入；“取消”与关闭调用取消接口（失败也照样关闭，参数本来就没改）并提示“已取消，参数没有保存，参数版本仍为 v{baseVersion}”；“确认保存”成功 → 关闭弹窗，`ParamsPage` 顶部常驻成功提示（`StickyNotice`，`role="status"`，带“关闭提示”按钮）写明门店商品、“v{before} → v{after}”、“修改历史新增 1 条”与 `EffectTiming`（保存后），被保存行高亮，刷新统计与顶栏版本（`setVersion`）；409 `PARAM_VERSION_CHANGED` → 回到 `edit`，保留输入，顶部 `role="alert"`“参数已被他人修改，请重新查看影响后再保存。”及“打开预览时为 v{previewVersion}，现在为 v{currentVersion}”，提交按钮文字改为“重新查看影响”（LF-006）；503 `IMPACT_ESTIMATE_FAILED` → 预览弹窗顶部错误提示，底部只有“取消”“重试”（LF-005）。
- **导入**（`ImportPage` 阶段增加 `preview`、`confirming`、`conflict`、`estimate-failed`、`applied`、`cancelled`）：步骤条“1 上传文件 › 2 整体校验 › 3 查看影响 › 4 确认生效”（LF-010）；`ImportImpactPreview` 按 LF-011 排布，明细表调用 `/api/param-previews/{id}/items`（门店下拉取自 `preview.stores`，勾选“只看建议数量会变化的”，`Pager` 每页 50）；冲突、取消、成功、离开后的画面按 LF-012、LF-013 与原型；成功提示常驻（FR-019）。
- **离开询问**（FR-015）：导入记录在页面上处于 `PENDING_CONFIRM`（预览、冲突、估算失败三种画面）时：`useBlocker` 拦下站内跳转，用 `window.confirm('离开将放弃本次导入，参数不会生效')`，确定则放行、取消则留在本页且预览不变；同时注册 `beforeunload`（`preventDefault()` 并设 `returnValue`），关闭、刷新、地址栏跳转时由浏览器弹出自带的离开询问。离开后不发请求，记录保持“未确认，未生效”。确认、取消或成功后解除拦截。
- **修改历史**：新增列“首次用上的批次”与表上方口径说明（LF-009）；`USED` 显示批次号链接（`/batches`）与 `BatchStatusTag`，失败另注“该批失败，没有产生补货建议”。
- **补货建议页**：概要卡“参数已变，建议复核”（数字警示色、“只看这些”）、参数版本卡下注明当前参数版本（取顶栏同一来源 `me.currentParamVersion`）；筛选区勾选“只看参数已变、建议复核的”，并入现有 URL 筛选参数（`review=1`）；标记 `ReviewMark` 显示在状态标签右侧，悬停或键盘聚焦时显示说明（`role="tooltip"`，`aria-describedby` 关联）；带标记行的操作列为“参数历史”，打开 `ParamHistoryDrawer`；较早批次不显示这些（LF-015、LF-016）；导出弹窗把勾选状态作为 `reviewNeeded` 提交并显示返回的 `filtersText`。

## 6. 依赖与部署声明

- **外部依赖**：不新增。`docs/dependencies.json` 不改：MySQL（新表）、Redis（三个测试开关键，前缀 `invplan:` 不变）、MinIO（重新查看影响时读回已上传文件，现有读写权限）、PowerJob（读定时规则，现有）、RabbitMQ（不变）。探测脚本 `scripts/probes/*.sh` 不改。
- **应用机密与配置**：不新增。测试开关沿用已声明为 `testOnly` 的 `TEST_SUPPORT_TOKEN`（现状 1.4）。
- **部署声明** `docs/deployment.json`：不改。服务（`web`、`api`）、端口、健康检查、`testEnvironmentSetupCommands`（`bash e2e/scripts/setup-test-env.sh`，建 `e2e-planner-a`、`e2e-planner-b`）、`testIdentities`（`E2E_PLANNER_A_PASSWORD`、`E2E_PLANNER_B_PASSWORD`、`TEST_SUPPORT_TOKEN`）、`externalDomains` 都够用。
- **错误日志规则** `operations.errorLogRules`：不改。本次新增的日志只有 INFO（预览生成、确认、取消，只记条数与结果代码）与 WARN（估算失败、读回导入文件失败，只记异常类名），不新增 ERROR 写法；现有 `api-error-level`（`level=ERROR`）与 `web-nginx-error` 规则照旧覆盖。
- **数据库迁移**：`V3__param_impact.sql` 由应用启动时的 Flyway 执行（现状做法），不需要人工步骤。

## 7. 可测性约定

### 7.1 接口契约的位置

`api/src/main/resources/static/openapi.yaml`（`GET /api/openapi.yaml`），按第 3 节更新。

### 7.2 关键控件的无障碍角色与可见名称

| 位置 | 控件 | 角色与名称 |
|---|---|---|
| 参数编辑框 | 对话框 | `dialog`“编辑参数” / “设置参数（新建）”（现状） |
| 参数编辑框 | 提交 | `button`“下一步：查看影响”；版本冲突后为“重新查看影响” |
| 参数编辑框 | 冲突提示 | `alert`，文字以“参数已被他人修改，请重新查看影响后再保存。”开头 |
| 单条影响预览 | 对话框 | `dialog`“保存前确认：这次修改的影响” |
| 单条影响预览 | 按钮 | `button`“返回修改”“取消”“确认保存”；估算失败时只有“取消”“重试” |
| 单条影响预览 | 明细 | `table`“影响明细”（列：门店、商品、当前库存、建议库存改前、改后、建议补货量改前、改后（估算）、差值、该批建议状态） |
| 单条影响预览 | 要保存的修改 | `table`“要保存的修改”（参数、现值、新值、是否修改） |
| 预览与成功提示 | 与计算的先后 | `region`“与计算的先后”（预览）/ “新参数什么时候生效”（保存后），内为列表 |
| 计划参数页、导入页 | 成功提示 | `status`，含“v{原版本} → v{新版本}”；关闭按钮 `button`“关闭提示” |
| 修改历史 | 表格 | `table`“修改历史”（现状），新增列头“首次用上的批次” |
| 导入页 | 步骤条 | “导入进度”（现状）：“1 上传文件”“2 整体校验”“3 查看影响”“4 确认生效” |
| 导入影响预览 | 区域 | `region`“导入影响预览” |
| 导入影响预览 | 按钮 | `button`“确认导入”“取消导入”；冲突时“重新查看影响”“取消导入”；估算失败时“重试”“取消导入” |
| 导入影响预览 | 涉及的门店 / 商品 | `list`“涉及的门店”、`list`“涉及的商品” |
| 导入影响预览 | 明细 | `table`“导入影响明细”；筛选 `combobox`“按门店筛选”、`checkbox`“只看建议数量会变化的”；分页沿用 `Pager` |
| 导入页 | 最近导入 | `table`“最近导入”（现状），结果列文字“未确认，未生效”“已取消，未生效” |
| 补货建议页 | 复核条数 | 概要中“参数已变，建议复核”统计卡，`button`“只看这些” |
| 补货建议页 | 筛选 | `checkbox`“只看参数已变、建议复核的” |
| 补货建议页 | 标记 | 文字“参数已变，建议复核”，可聚焦，悬停 / 聚焦时 `tooltip` |
| 补货建议页 | 行操作 | `button`“参数历史 {门店编码}-{商品编码}” |

离开询问：站内跳转为浏览器 `confirm` 对话框，文字“离开将放弃本次导入，参数不会生效”；关闭、刷新、地址栏跳转为浏览器 `beforeunload` 对话框（文字为浏览器固定文字，按产品负责人的决定出现该对话框即达标，第 15 节）。

### 7.3 造数与清理

- 默认用应用公开接口：单条修改 = `POST …/impact-preview` + `POST /api/param-previews/{id}/confirmation`；导入 = `POST /api/param-imports` + 确认；触发批次、确认建议、导出沿用现有接口。端到端用例用完把参数改回原值（同样经预览 + 确认）。
- 只在测试环境开放的入口（令牌 `TEST_SUPPORT_TOKEN`，依赖声明中已为 `testOnly`）：现有的计算暂停开关（AC8、AC-106 的“计算中”）、批次开始时间提前（让批次超时失败，AC-106）、恢复为缺少参数；本次新增的“定时规则读不到”（AC9）、“影响估算失败”（AC-101）与“视为没有成功批次”（AC7），见第 3.9 节，都按登录名生效、最长 35 分钟，用后解除。
- 不为测试另加业务端点。“没有任何成功批次”（AC7）在已有批次的测试环境中无法经公开接口造出，因此用“视为没有成功批次”开关（按计划员乙的登录名）让独立核验在测试环境的页面上看到“还没有已完成的计算批次，无法估算建议变化”，并确认这种情况下仍可保存；集成测试另在库中真实没有成功批次时再证明一次（第 13 节）。

### 7.4 测试身份与核验账号

沿用部署声明的 `testEnvironmentSetupCommands` 建好的两个账号（本次不改）：

| 身份 | 固定登录名 | 显示名 | 口令的 `testIdentities` 机密名 | 用途 |
|---|---|---|---|---|
| 计划员 | `e2e-planner-a` | 测试计划员甲 | `E2E_PLANNER_A_PASSWORD` | 预览、确认、取消、复核等主流程 |
| 计划员 | `e2e-planner-b` | 测试计划员乙 | `E2E_PLANNER_B_PASSWORD` | AC17（乙在甲预览期间保存）、AC-108（乙不能确认甲的预览）、按登录名生效的测试开关场景（估算失败 AC-101、读不到定时规则 AC9、视为没有成功批次 AC7） |

造数令牌 `TEST_SUPPORT_TOKEN` 沿用。

### 7.5 公开观察点

| 状态 | 从哪里读 | 取值 |
|---|---|---|
| 当前参数版本 | `GET /api/params/summary` → `currentVersion.versionNo`；`GET /api/auth/me` → `currentParamVersion`；顶栏 `status`“当前参数版本” | 整数 |
| 预览是否已保存 | 确认响应 `versionBefore`、`versionAfter`、`duplicate` | — |
| 导入记录结果 | `GET /api/param-imports` → `status` | `APPLIED`、`NO_CHANGE`、`REJECTED`、`PENDING_CONFIRM`（未确认，未生效）、`CANCELLED`（已取消，未生效） |
| 首次用上的批次 | `GET /api/params/{s}/{p}/history` → `firstUse` | `USED`（+ `batchNo`、`batchStatus`）、`NOT_YET_USED`、`SUPERSEDED` |
| 复核标记 | `GET /api/suggestions/overview` → `batch.reviewCount`；`GET /api/suggestions?…&reviewNeeded=true` → `review` | 整数 / `null`；对象 / `null` |
| 与计算的先后 | 预览与确认响应 `timing` | 见第 3.1 节 |
| 预览明细 | `GET /api/param-previews/{id}/items` | 见第 3.5 节 |

### 7.6 端到端用例怎么运行

`bash e2e/run.sh`（现状入口，需要 `AIDH_SERVICE_WEB_URL`、`AIDH_SECRET_E2E_PLANNER_A_PASSWORD`、`AIDH_SECRET_E2E_PLANNER_B_PASSWORD`、`AIDH_SECRET_TEST_SUPPORT_TOKEN`）。新增用例文件：

| 文件 | 覆盖 |
|---|---|
| `e2e/tests/param-preview.spec.ts` | AC1、AC2、AC4（单条）、AC5（单条）、AC6、AC7、AC8、AC9、AC10、AC16、AC17（单条）、AC-101（单条）、AC-107、AC-108，R1“返回修改” |
| `e2e/tests/import-preview.spec.ts` | AC3、AC4（导入）、AC5（导入）、AC6、AC17（导入）、AC-101（导入）、AC-102、AC-109（明细筛选） |
| `e2e/tests/param-trace.spec.ts` | AC11、AC12、AC13、AC-105、AC-106 |
| `e2e/tests/review-mark.spec.ts` | AC14、AC15、AC-103、AC-104、AC-109（`reviewNeeded`）、AC-110 |

用例自造自清、互不依赖、可重复执行。

**用哪些门店商品**（按现有用例实际使用的情况选定）：现有用例与冒烟修改或确认的门店是 S001、S002、S004～S009，以及缺少参数的 S003-P017（SMK-001 的 `calculation.spec.ts` 取第一个缺少参数的门店商品设参数后恢复）；其中 SMK-001 的重复送达用例（`calculation.spec.ts` 第 108～125 行）会在最近成功批次里确认一条 S006 的建议、调整另一条，并新建成功批次。门店 S010 没有被任何现有用例或冒烟使用。因此新用例只用 S010 的门店商品，各文件分开使用，互不重叠：

| 文件 | 修改或确认的门店商品 |
|---|---|
| `param-preview.spec.ts` | S010-P001～P005 |
| `import-preview.spec.ts` | S010-P006～P010（导入文件另含同一门店商品现值相同的行，用于“与现值相同”条数） |
| `param-trace.spec.ts` | S010-P021～P025 |
| `review-mark.spec.ts` | S010-P011～P020 |
| 只预览、不确认 | S010-P030（缺少参数，用于“该批未参与计算 / 新增参与计算”；不确认，避免改变 SMK-001 依赖的缺少参数数） |

导入预览只涉及一个门店，AC3 的“门店列表”在端到端中为 1 个门店；多门店的列表、按门店筛选由集成测试 `ImportPreviewIT` 与前端单元测试覆盖（第 8 节）。

**复核标记用例只对自己造的建议断言**（AC14、AC15、AC-103、AC-104）：只对本用例在最近成功批次中自己确认、自己调整、自己保留待确认、自己改过参数的 S010-P011～P020 断言有无标记；`reviewCount` 与“只看这些”只断言“包含本用例的带标记建议、不包含本用例的无标记建议”，不断言总数等于某个固定值（冒烟同时执行时别处可能也有带标记的建议）。导出（AC-110）同样按 `storeCode=S010` 加复核筛选导出，只断言文件中包含 / 不包含本用例的那几行。

每条用例结束前把参数改回原值、解除测试开关。冒烟与本次用例都会新建成功批次，“最近成功批次”可能在用例中途被换掉：依赖它的用例在断言前检查所看的批次仍是最近成功批次，被换掉时重做本场景（最多 3 次，见第 9 节 K-3）。

## 8. 怎么证明做对：开发者命令

本 Feature 的开发者命令写入 `.ai-delivery/features/002-v1/runtime/deployment.json`，与现状相同（不新增命令，新测试放在现有命令覆盖的位置）：

| 类别 | 命令 | 全量运行一次的大致用时 |
|---|---|---|
| `developerSetupCommands` | `npm ci --prefix web`；`npm ci --prefix e2e` | 约 1～2 分钟 |
| `staticAnalysis` | `npm --prefix web run lint`；`npm --prefix web run typecheck`；`npm --prefix e2e run typecheck`；`mvn -B -q -f api/pom.xml -Plint -DskipTests compile` | 约 2 分钟 |
| `build` | `mvn -B -q -f api/pom.xml -DskipTests package`；`npm --prefix web run build` | 约 2～3 分钟 |
| `developerTests`（单元） | `mvn -B -f api/pom.xml test`；`npm --prefix web run test` | 约 2 分钟 + 约 1 分钟 |
| `integrationTests` | `mvn -B -f api/pom.xml -Pintegration verify`（连接 dev 依赖，清空并重建本项目的库） | 约 10～12 分钟（现有约 8 分钟，新增约 3 分钟） |
| `functionalTests`（端到端） | `bash e2e/run.sh` | 约 25～30 分钟（现有约 15 分钟，新增约 12 分钟，含等待批次完成） |

新增测试：
- 单元：`ImpactEstimatorTest`（改前改后、新增参与计算、缺预测失败、没有对比批次，与 `Calculator` 同口径）、`FirstUseResolverTest`（BR-6 各分支：用上、失败批次、跳过不算、替代、尚未使用）、`SuggestionFilterTest`（筛选文字加“参数已变，建议复核”）、`SessionKeyTest`；前端 `ParamEditDialog.test.tsx`（预览、返回修改、冲突、估算失败）、`EffectTiming.test.tsx`（有 / 无活动批次、读不到定时规则、R11 补句）、`ImportImpactPreview.test.tsx`（统计、没有对比批次的写法、筛选参数）。
- 集成（`{it}`）：`ImpactPreviewIT`（预览不改数据、确认 +1、重复确认只一次、他人或其他会话 404、版本变化 409、取消、没有成功批次时的预览与保存（AC7：测试中经 `JdbcTemplate` 暂时把库中已有的成功批次改为失败，结束时改回；集成测试库在每次运行前清空重建，现状 1.3；另测“视为没有成功批次”开关只影响该计划员）、估算与新批次一致（AC16）、定时规则读取变慢时不拖住批次创建（把 `ScheduleService` 换成延迟 5 秒返回的测试替身，确认进行中并发创建批次应在 1 秒内完成，且确认结果中的 `timing.schedule` 仍有值））、`ImportPreviewIT`（`PENDING_CONFIRM`、确认 / 取消 / 重新查看影响 / 估算失败后重试、离开后记录为未确认、明细分页与查询参数 400、多门店的门店列表与按门店筛选、同一导入并发“确认导入”与“取消导入”各 20 次：每次恰有一方成功、另一方 409，没有死锁或 500；估算失败后同时“重试”与“取消导入”（打开估算失败开关造出没有预览行的导入，解除开关后两个线程同时发出）各 20 次：每次要么重试在先、取消随后成功且重试生成的预览也为已取消，要么取消在先、重试 409 `IMPORT_NOT_PENDING`，没有死锁或 500、没有遗留 `PENDING` 预览；两个不同导入在估算失败后同时重试 20 次：都成功、没有死锁）、`FirstUseIT`、`ReviewMarkIT`（含导出 `reviewNeeded`）。

## 9. 风险

规格本身的问题：

| 编号 | 问题 | 证据 | 影响与处理 |
|---|---|---|---|
| K-1 | FR-015 / AC-102 要求关闭、刷新导入页时“浏览器先询问‘离开将放弃本次导入，参数不会生效’”，但浏览器自带的离开询问（`beforeunload`）不显示页面给的文字，只显示浏览器自己的固定文字；页面也无法在关闭 / 刷新时用自己的对话框拦下。 | 本会话在仓库外用 Playwright 1.65.1 实测（脚本已删）：页面在 `beforeunload` 中设置 `returnValue = "CUSTOM-TEXT"` 后跳转，Chromium 弹出的 `beforeunload` 对话框 `message` 为空字符串（显示浏览器固定文字），Firefox 为 “This page is asking you to confirm that you want to leave — information you’ve entered may not be saved.”；同一环境中 `window.confirm('离开将放弃本次导入，参数不会生效')` 两种浏览器都原样显示该文字。另：浏览器只在用户与页面有过交互后才弹出离开询问（实测中先点击输入后才出现）。 | 站内跳转（顶栏导航、页面内链接、浏览器后退到站内页面）能显示规定文字；关闭、刷新、在地址栏输入别的地址只能显示浏览器固定文字。已由产品负责人决定（第 15 节第 1、2 条）：按推荐做法实现；AC-102 中关闭、刷新一项以出现浏览器自带的离开询问为达标，不要求显示规定文字。规格不回退（DC-HT-DLV-20261221-BB2517EB95F2-0003）：FR-015 / AC-102 的字面文字保留，其中关闭、刷新、地址栏跳转一项的文字要求由决定 DC-HT-DLV-20261221-BB2517EB95F2-0002 取代；实现报告的自定事项中列出这一条，核验与验收按该决定判定。 |

其他风险：

| 编号 | 风险 | 处理 |
|---|---|---|
| K-2 | 删除 `PUT /api/params/{s}/{p}` 是对外接口的不兼容变更；仓库内只有 web 前端与测试调用它（`grep` 结果：`ParamEditDialog.tsx`、`e2e/support/app.ts#setParam`、`ParamIT`、`BatchIT`、`LogSecretsIT`），没有其他服务。 | 规格要求“确认后才保存”（FR-001、SEC-1），保留它就留下绕过预览的保存入口；同一次改动更新前端与全部测试（第 14 节）。 |
| K-3 | 端到端用例与冒烟同时对同一测试环境执行；计算暂停开关、最近成功批次、参数版本是全局状态，可能互相干扰（例如别的用例新建的批次成功后，本用例所看的批次不再是最近成功批次）。 | 本次用例只改门店 S010 的门店商品（现有用例与冒烟都不用它，分配见第 7.6 节），复核标记用例只对自己确认、自己改过参数的门店商品断言；版本断言用确认响应中的 `versionBefore`/`versionAfter`，不假设全局版本只被自己改；依赖最近成功批次的场景检测到被换掉时重做（最多 3 次）；新增测试开关按登录名生效；缺少参数的门店商品只预览不确认。 |
| K-4 | “改后”是估算；当前库存或需求预测在对比批次之后变化时，新批次的结果会与“改后”不同。 | 规格已限定 AC16 的前提（库存与预测不变、计算日期相同）；现状中库存为预置数据、预测只补不改（现状 2.3），没有业务功能会改它们。估算方法说明写在预览中（FR-003 第 7 项）。 |
| K-5 | 下一次定时计算时间取自 PowerJob 的 `nextTriggerTime`；PowerJob 未及时刷新时可能是已过去的时间。 | 与计算批次页同一来源（AC9 要求一致）；不另行推算。 |
| K-6 | 预览记录与明细不清理，长期累积。 | 每次预览 ≤ 300 行明细；与现状导入、导出记录同样不清理（现状 1.12）；如需清理另提需求。 |
| K-7 | 前端从 `BrowserRouter` 换成 `createBrowserRouter`，可能影响现有的登录跳转、返回原页面等导航行为。 | 路由表与页面组件不变，只换外层；现有端到端用例（登录、过期、导出下载链接）照旧通过即证明未破坏。 |
| K-8 | 多个写路径加锁，存在死锁或长时间持锁的可能。 | 统一锁顺序 `param_head` → `param_import` → `param_preview` → `param_current`，确认导入、取消预览、取消导入、重新查看影响 / 重试都先按主键锁导入记录再锁预览行；这些事务用读已提交，加锁查询不锁空隙（第 5.3 节）；PowerJob 与 MinIO 的网络读取都放在事务之外（第 5.3、5.6、5.7 节）；`ImpactPreviewIT` 并发确认同一预览、并发确认两份不同预览、定时规则读取变慢时并发建批次，`ImportPreviewIT` 并发确认与取消同一导入、估算失败后并发重试与取消、两个导入并发重试，各验证一次。 |
| K-9 | 修改受影响的已有测试（第 14 节），其中 `e2e/tests/calculation.spec.ts` 是冒烟 SMK-001 的用例文件。 | 只把其中“导入后直接为 `APPLIED`”改为“导入预览后确认，结果为 `APPLIED`”，断言的含义（计算中导入不影响该批）与命令不变，因此不提交冒烟用例更新。 |

## 10. 待验证假设与后备做法

| 编号 | 假设 | 怎么验证 | 验证失败时 |
|---|---|---|---|
| H-1 | Spring Boot 3.5.16 所带的 Flyway 缺省 `ignoreMigrationPatterns = *:future`：回退到旧代码时，库中已执行、旧代码里没有的 V3 被当作“未来的迁移”忽略，旧代码能正常启动（回退方式依赖它）。 | 实现时在 `mvn dependency:tree` 中确认 Flyway 版本，并在集成测试环境用旧提交的 jar 对已执行 V3 的库启动一次。 | 回退方式改为：回退合并提交前，先由运维在库中删除 `flyway_schema_history` 中 V3 那一行（表与数据保留），并把这一步写进回退方式；同时在本次的 `application.yml` 显式写出 `spring.flyway.ignore-migration-patterns: "*:future"`，使以后的回退不再依赖缺省值。 |
| H-2 | react-router 7.18 的 `useBlocker` 在 `createBrowserRouter` 下、页面内仍用 `<Routes>` 声明子路由时可用，能拦下顶栏导航与浏览器后退。 | 实现第 11 步后，用前端单元测试（内存路由）与端到端用例 AC-102 验证。 | 把 `App.tsx` 的路由改为路由对象数组交给 `createBrowserRouter`（页面组件不变）。 |
| H-3 | 浏览器只在用户与页面交互过之后才弹出 `beforeunload` 询问；导入页出现预览前计划员已点过“选择文件”与上传，满足条件。 | 端到端用例 AC-102 在真实上传后执行 `page.reload()` 与 `page.close({runBeforeUnload: true})`，断言出现 `beforeunload` 对话框。 | 无更好的办法（浏览器规则）；如用例中断言失败，在实现报告中如实记录，由验收判断。 |
| H-4 | 测试环境与生产的 MySQL（`mysql:8.4`）的 `binlog_format` 为缺省的 `ROW`（或未开二进制日志），读已提交级别的写事务可以执行（`STATEMENT` 格式下 MySQL 拒绝读已提交的写入，报错 1665）；读已提交下按 `import_id` 的加锁查询不加空隙锁（MySQL 文档“InnoDB Locking”中读已提交的说明）。 | 集成测试连接 dev 依赖执行第 8 节的三组并发用例；实现时在集成测试中读一次 `@@binlog_format` 并记入实现报告。 | 改回缺省的可重复读，在这五条路径上遇到死锁（`DeadlockLoserDataAccessException`）时整笔事务自动重试一次（事务内只有数据库操作，网络读取都在事务外，重试安全），再失败才返回 500；并发用例照样要求没有 500。 |

## 11. 自行决定的技术做法与理由

| 编号 | 做法 | 理由 |
|---|---|---|
| D-1 | 预览存在服务端（`param_preview` / `param_preview_item`），确认只带预览编号。 | 要同时满足：确认的必须是看过的那份（SEC-1）、重复确认只保存一次并返回第一次的结果（A-10）、只能确认自己的预览（ROLE-3）、导入明细按门店筛选与分页并对不合要求的筛选返回 400（R6、AC-109）。只在请求中回传参数值的无状态做法满足不了后三条。 |
| D-2 | 删除 `PUT /api/params/{s}/{p}`，不保留直接保存。 | “计划员确认后才保存”（原文第 1 条、FR-001）；见 K-2。 |
| D-3 | 预览绑定发起时的会话（存会话标识的 SHA-256 摘要）。 | A-9“预览期间登录过期的，这份预览作废”；不存会话标识本身，避免库中留可用的会话凭据（宪章“凭据保留在服务端”“绝不记录 secret”）。 |
| D-4 | 首次用上的批次、复核标记在查询时推出，不新建表或写入。 | 本次上线前的历史记录同样要显示（FR-023）；批次状态变化要随之显示（BR-6）；最近成功批次变化时标记随之改变（BR-8）。查询时推出天然满足，且没有需要同步的冗余数据。 |
| D-5 | 导入确认时按预览明细写入，不重新解析文件；“重新查看影响”才读回文件。 | 确认的内容就是预览所列的内容（SEC-1）；确认时不依赖 MinIO 可用。 |
| D-6 | 导入预览出现时导入记录即为 `PENDING_CONFIRM`，离开页面不发任何请求。 | A-4（直接关闭浏览器、系统无法得知离开的情况也显示“未确认，未生效”）；不需要 `sendBeacon` 之类在关闭时不可靠的做法。 |
| D-7 | “与计算的先后”由服务端在预览与确认响应中给出（`EffectTiming`），页面只负责写成文字。 | 保存后的提示要按确认那一刻（A-3），且新版本号必须与确认结果一致（AC10）；与计算批次页共用 `ScheduleService`（AC9“与计算批次页显示的定时规则一致”）。 |
| D-8 | 三个新测试开关按登录名生效。 | 端到端用例与冒烟同时执行（第 9 节 K-3）；全局开关会让同时运行的冒烟与其他用例在“估算失败”“读不到定时规则”“没有成功批次”下失败。 |
| D-9 | `reviewNeeded=true` 用于较早批次时返回 400，而不是空列表。 | 组织约定“不把不合要求的取值当作没有传、不返回默认结果”；较早批次没有复核标记（FR-025），该条件对它没有意义。 |
| D-10 | 导出请求体中的 `reviewNeeded` 取值不对时返回 400 `VALIDATION_FAILED`（`fieldErrors`），不是 `INVALID_QUERY_PARAM`。 | 它在请求体里，沿用 `POST /api/exports` 现有的请求体校验写法（`batchNo`、`storeCode`、`status` 同样如此）。 |
| D-11 | 估算失败时单条预览什么都不写（返回 503）；导入预览的记录先写 `PENDING_CONFIRM` 再估算。 | 单条没有需要保留的东西；导入的“重试”要用同一份已上传文件、同一条导入记录（R3、R5、A-5）。 |
| D-12 | 前端离开询问：站内跳转用 `window.confirm`，关闭 / 刷新用 `beforeunload`。 | `window.confirm` 是浏览器自带对话框（LF-014）且能显示规定文字；`beforeunload` 是关闭 / 刷新时唯一可用的办法（K-1）；产品负责人已按此决定（第 15 节）。 |
| D-13 | 增加“视为没有成功批次”测试开关，只作用于该计划员的影响估算。 | 宪章“测试与质量”要求每项用户可见能力都有可独立执行的验收场景；AC7 在已有批次的测试环境中经公开接口造不出来（计划审查意见，第 16 节第 4 条）。只换掉对比批次的取法，其余（明细、写入、确认）走真实代码路径，不另加业务端点，也不改补货建议、批次等页面的数据。 |
| D-14 | 确认、取消预览、取消导入、重新查看影响 / 重试、上传的事务 B 在读已提交级别下执行，锁顺序为版本头 → 导入记录 → 预览行。 | 同一导入上的操作同时到达时不互相等待、不出 500，取消导入不漏掉并发生成的预览（ERR-8 的并发结果要可预期；计划审查意见，第 16 节第 6 条）；只改这几个事务的隔离级别，不改全局配置，现有批次、建议事务的行为不变。 |

## 12. 拆分建议

建议不拆，作为一个交付实现：五项范围共用同一套预览与版本机制，后端改动集中在 `param`、`paramimport`、`suggestion` 与新的 `impact` 包，前端在现有四个页面上增加内容。

如技术负责人认为一次过大，可按下列先后拆成两个交付（A 先做；B 不依赖 A 的预览机制，但 B 的端到端用例经 A 之后的保存方式造数，所以排在 A 之后）：
1. 交付 A（意图范围 1～3）：单条与导入的影响预览、确认与取消、版本冲突、与计算的先后、导入记录新状态、离开询问；AC1～AC10、AC16、AC17、AC-101、AC-102、AC-107～AC-109（明细筛选部分）。
2. 交付 B（意图范围 4～5）：修改历史“首次用上的批次”、复核标记、条数、筛选与按复核筛选导出；AC11～AC15、AC-103～AC-106、AC-109（`reviewNeeded`）、AC-110。

## 13. 验收标准与证明方式

“端到端”指第 7.6 节的用例文件（对着测试环境、真实依赖执行）；“集成”“单元”见第 8 节。

| 验收标准 | 证明 |
|---|---|
| AC1、AC1（细化） | 端到端 `param-preview`：编辑后点“下一步：查看影响”出现预览对话框，含门店、商品、对比批次号、参数版本、计算日期、会变化条数、改前 / 改后 / 差值、该批状态；“返回修改”后输入仍在、版本不变 |
| AC2 | 端到端：预览显示期间与取消后，顶栏版本、参数值、历史条数、补货建议页该批数量与状态不变；集成 `ImpactPreviewIT` 对全部表计数前后一致 |
| AC3、AC3（细化） | 端到端 `import-preview`：上传含改动的 CSV 出现“导入影响预览”，统计、门店 / 商品列表只含有改动的、明细排序与分页、按门店筛选、只看会变化的 |
| AC4、AC4（细化） | 端到端：确认后版本 +1、历史条数（单条 1；导入每个改动 1，来源文件名与行号）、常驻成功提示“v{a} → v{a+1}”直到点关闭；取消后版本与参数不变、最近导入为“已取消，未生效” |
| AC5 | 端到端：逐行错误文件仍显示错误清单无预览；全部相同文件仍“没有改动”；单条三项相同仍提示原文字（集成 `ImportIT` 现有用例改造后照样覆盖其余整体不生效情况） |
| AC6、AC6（细化） | 端到端：预览“改前”等于补货建议页该批建议补货量、差值 = 改后 − 改前；S010-P030（缺少参数）只预览显示“该批未参与计算”与新增参与计算 1 条；单元 `ImpactEstimatorTest` |
| AC7 | 端到端 `param-preview`：打开“视为没有成功批次”开关（计划员乙）→ 乙编辑 S010-P005 并提交，预览列出门店、商品，写明“还没有已完成的计算批次，无法估算建议变化”，没有改前 / 改后 / 差值；点“确认保存”后版本 +1、成功提示出现；解除开关并改回原值。独立核验可按同一做法在测试环境页面上执行（第 7.3 节）。集成 `ImpactPreviewIT` 另在库中真实没有成功批次时证明（经 `JdbcTemplate` 暂时把成功批次改为失败，结束时改回）；前端单元测试覆盖该文字 |
| AC8、AC8（细化） | 端到端：开启计算暂停 → 触发批次至“计算中” → 预览与保存后提示含该批批次号、参数版本、“新参数不影响这一批……”与跳过补句；解除后该批完成，批次页参数版本仍为保存前版本 |
| AC9 | 端到端：没有活动批次时提示含下一次定时计算时间，与计算批次页一致；打开“定时规则读不到”开关（计划员乙）后提示“暂时无法获取下一次定时计算时间” |
| AC10 | 端到端：保存后触发批次，批次页参数版本等于提示中的新版本（期间被同时运行的用例改过版本时重做） |
| AC11 | 端到端 `param-trace`：批次页与补货建议概要显示参数版本（现有用例同时覆盖） |
| AC12、AC-105 | 端到端：保存后历史显示“尚未被计算批次使用”，触发批次后显示该批批次号与状态；本次上线前就有的记录（预置后已有的修订）同样有值；单元 `FirstUseResolverTest` |
| AC13 | 端到端：两次批次之间连续修改两次，较早那条显示“未被任何批次使用（已被后续修改替代）”，较晚那条显示首次用上的批次 |
| AC-106 | 端到端：计算暂停中显示“计算中”；用“批次开始时间提前”让它超时失败后显示“失败”与“该批失败，没有产生补货建议”；跳过的定时记录不作为首次用上（单元 + 集成 `FirstUseIT`） |
| AC14、AC14（细化） | 端到端 `review-mark`：确认建议 → 保存该门店商品新参数 → 标记出现、确认数量与状态不变；概要条数与“只看这些”/勾选后的列表包含本用例带标记的建议、不包含本用例无标记的建议（只对 S010-P011～P020 断言，第 7.6 节）；悬停说明含版本、时间、人、来源；“参数历史”打开历史；不勾选复核筛选的导出与修改参数前的导出对比：前后两次都指定同一批次号、都按门店 S010 筛选（`storeCode=S010`，第 7.6 节），除导出时间、导出人行外逐格比较一致，且各行无标记。只按 S010 导出，避免同时运行的冒烟在同一批次里确认或调整别的门店的建议（如 SMK-001 重复送达用例处理 S006）使两份文件不同 |
| AC15、AC-103 | 端到端：同批中本用例自己确认但参数没改过的、自己保留待确认的、自己调整过的建议（都在 S010-P011～P020 中）无标记；较早批次无标记、无条数与勾选项；新批次成功后原批次不再显示 |
| AC16 | 端到端：预览“改后”等于确认后新建批次中该门店商品的建议补货量（同一业务日期内）；集成 `ImpactPreviewIT` 同样断言 |
| AC17、AC17（细化） | 端到端：甲打开预览、乙经接口保存，甲确认出现冲突提示与两个版本号、回到编辑框保留输入、按钮为“重新查看影响”，重新提交后出现新预览；导入同样，“重新查看影响”不重新选文件 |
| AC-101 | 端到端：计划员乙打开“影响估算失败”开关后，单条预览只有“重试”“取消”，导入只有“重试”“取消导入”，版本与参数不变 |
| AC-102 | 端到端：导入预览时点顶栏导航出现 `confirm`“离开将放弃本次导入，参数不会生效”，选取消预览不变，选确定后最近导入为“未确认，未生效”；`page.reload()` 与 `page.close({runBeforeUnload: true})` 出现 `beforeunload` 对话框即达标（不断言文字，第 15 节决定），在对话框中选离开后最近导入为“未确认，未生效”、参数版本不变；页面警示条含“离开本页视为取消” |
| AC-104 | 端到端：先保存参数再确认该建议，确认后显示标记 |
| AC-107 | 端到端（接口）与集成：同一预览连续两次确认，版本只 +1、历史只新增一次，第二次 `duplicate=true` |
| AC-108 | 端到端（接口）与集成：乙确认 / 取消甲的预览得到 404，甲的预览仍可确认 |
| AC-109 | 端到端（接口）与集成：`/api/param-previews/{id}/items?changedOnly=yes`、`storeCode=S999`、`/api/suggestions?reviewNeeded=1`、较早批次 `reviewNeeded=true` 都是 400 并给出 `param` |
| AC-110 | 端到端：按门店 S010 并勾选复核筛选后导出，文件数据行与同一时刻 `GET /api/suggestions?storeCode=S010&reviewNeeded=true` 的列表一致、包含本用例带标记的建议、不含本用例无标记的建议，第 3 行含“参数已变，建议复核”，表头与列不变、各行无标记；不勾选时与现状一致 |

观感检查点 LF-001～LF-016 按已批准原型实现，由核验对照原型判断；端到端用例按第 7.2 节的名称定位控件。

## 14. 要修改的已有测试与理由

本次改变了“提交即保存 / 校验通过即生效”的现有行为（规格 EX-1、EX-2），并删除了直接保存接口，下列已有测试要改；除这里写明的改动外不改其断言：

| 文件 | 改动与理由 |
|---|---|
| `api/src/test/java/com/storeplanning/invplan/it/IntegrationTestBase.java` | 增加共用方法 `saveParam`（预览 + 确认）与 `importAndConfirm`，供下列测试使用 |
| `api/src/test/java/com/storeplanning/invplan/it/ParamIT.java` | `PUT` 保存改为预览 + 确认；校验失败、404、没有改动、并发保存（改为并发确认各自的预览，只有一份成功、其余 409）的断言含义不变 |
| `api/src/test/java/com/storeplanning/invplan/it/ImportIT.java` | 校验通过且有改动的导入先断言 `PENDING_CONFIRM` 与参数未变，再确认后断言原有的 `APPLIED`、版本、历史；拒绝、没有改动的用例不变 |
| `api/src/test/java/com/storeplanning/invplan/it/BatchIT.java` | 计算中单条保存与导入改为预览 + 确认（断言该批仍用锁定版本，含义不变） |
| `api/src/test/java/com/storeplanning/invplan/it/LogSecretsIT.java` | 不合规参数的请求从 `PUT` 改为预览入口（仍检查日志中无参数值与机密） |
| `web/src/__tests__/ParamEditDialog.test.tsx` | 按钮名“保存”改为“下一步：查看影响”，请求地址改为预览入口；字段错误显示的断言不变 |
| `e2e/support/app.ts` | `setParam` 改为预览 + 确认；新增 `importAndConfirm`、三个测试开关的辅助函数 |
| `e2e/tests/params.spec.ts` | 保存流程改为“下一步：查看影响”→“确认保存”，成功提示改为常驻提示中的“v{a} → v{b}”；校验失败、没有改动、历史、筛选的断言不变 |
| `e2e/tests/import.spec.ts` | 成功导入改为出现影响预览后点“确认导入”；步骤条文字改为四步；错误清单、模板、整体不生效、没有改动的断言不变 |
| `e2e/tests/calculation.spec.ts` | 计算中导入改为上传 + 确认（见 K-9；冒烟 SMK-001 的命令与断言含义不变） |

## 15. 已决定的事项

1. **离开导入页的询问（K-1）**：产品负责人已按推荐决定——站内跳转（顶栏导航、页面内链接、后退到站内页面）时用浏览器自带的确认框（`window.confirm`）原样显示“离开将放弃本次导入，参数不会生效”；关闭、刷新、在地址栏输入别的地址时由浏览器弹出它自带的离开询问（`beforeunload`，文字为浏览器固定文字），页面警示条照旧写明“离开本页视为取消”；两种情况选择离开后都按取消处理，导入记录显示“未确认，未生效”。AC-102 中关闭、刷新一项按此验收：出现浏览器自带的离开询问即达标，不要求显示规定文字。实现见第 5.8 节“离开询问”与 D-12，证明见第 13 节 AC-102。（DC-HT-DLV-20261221-BB2517EB95F2-0002）
2. **规格不回退（K-1）**：产品负责人决定不回退规格（DC-HT-DLV-20261221-BB2517EB95F2-0003）。处理：规格 FR-015 / AC-102 中“关闭、刷新导入页时浏览器先询问‘离开将放弃本次导入，参数不会生效’”这一项的文字要求，由上条决定取代——站内跳转显示规定文字；关闭、刷新、地址栏跳转时出现浏览器自带的离开询问即算 AC-102 达标。实现阶段在实现报告的自定事项中列出：“离开导入页的询问以 DC-HT-DLV-20261221-BB2517EB95F2-0002 为准，取代 FR-015 / AC-102 中关闭、刷新一项的文字要求”，并引用本节，供独立核验与验收参照。端到端用例 AC-102 的关闭、刷新断言只检查出现 `beforeunload` 对话框，不检查文字（第 13 节）。
3. **导出时勾选复核筛选**（DC-HT-DLV-20261221-BB2517EB95F2-0001）：按包括该筛选在内的当前条件导出，第 3 行写“参数已变，建议复核”，各行不加标记（第 3.7、5.5 节）。

本次没有待决定的事项。

## 16. 计划审查意见的处理

第 1～5 条为上一轮计划审查意见，全部采纳；第 1 条中“活动批次也移到锁外读取”这一部分不采纳，理由见下。第 6、7 条为本轮计划审查意见，全部采纳。

| 序 | 意见 | 处理 | 改动位置 |
|---|---|---|---|
| 1 | 确认保存时在持有参数版本写锁的事务里经 PowerJob 读定时规则，PowerJob 慢时拖住批次创建与别人的保存 | 采纳：定时规则一律在开事务、加锁之前读好再传入（确认、单条预览、导入预览、重新查看影响都如此），`EffectTimingService` 不再访问 PowerJob；新增集成测试“定时规则读取变慢时不拖住批次创建”。**不采纳**把活动批次也移到锁外：它是同库按唯一索引的单行查询，不涉及网络；放在写锁内读才能保证就是保存那一刻的活动批次——加锁前读会漏掉其间新建、仍用旧版本的批次，提交后读可能把已用上新版本的批次说成“新参数不影响这一批”，违反 AC8 | 第 1 节第 4 项、5.1、5.3、5.6、5.7、8、K-8 |
| 2 | 单独“取消导入”接口没有写明先锁哪一行，可能与确认相互等待 | 采纳：写明加锁顺序（本版按第 6 条改为先锁导入记录、再锁预览行，确认导入也先锁导入记录，顺序仍一致）；写明与确认同时到达时双方各自的结果；新增并发确认与取消的集成测试 | 3.3、5.3、5.6、8、K-8 |
| 3 | “S006 没有被现有用例与冒烟使用”与代码不符 | 采纳：改正说明（S006 由 SMK-001 重复送达用例使用，S003-P017 由 SMK-001 缺少参数用例使用）；新用例只用现有用例都不用的门店 S010，并按文件分配门店商品；复核标记用例只对自己确认、自己改过参数的门店商品断言，条数与导出不断言固定总数 | 7.6、9 K-3、13 AC14 / AC15 / AC-110 |
| 4 | AC7 在测试环境没有可执行的验收场景 | 采纳：新增只在测试环境开放、按登录名生效的“视为没有成功批次”开关；端到端用例与独立核验都可在测试环境页面上看到 AC7 的文字并确认仍可保存 | 2（第 3、9 步）、3.9、5.2、7.3、7.4、7.6、11 D-8 / D-13、13 AC7 |
| 5 | 规格中离开导入页询问的文字要求没有按人的决定同步修订 | 按产品负责人决定 DC-HT-DLV-20261221-BB2517EB95F2-0003 处理：不回退规格，写明 DC-HT-DLV-20261221-BB2517EB95F2-0002 取代 FR-015 / AC-102 中关闭、刷新一项的文字要求，实现报告的自定事项中列出 | 9 K-1、15 第 2 条 |
| 6 | 估算失败时“重试”和“取消导入”同时到达仍可能互相等待：取消按导入编号的加锁查询没有命中行时在可重复读下锁住空隙，与重试插入新预览互相阻塞，一方被回滚看到 500 | 采纳，两处一起改：(1) 会加锁或写预览行的事务（确认、取消预览、取消导入、重新查看影响 / 重试、上传的事务 B）改在读已提交级别下执行，加锁查询只锁命中的行、不锁空隙；(2) 锁顺序改为 `param_head` → `param_import` → `param_preview`：涉及导入的路径都先按主键锁导入记录、再锁预览行——预览行只在持有导入记录锁时新建，取消导入拿到锁后不会漏掉重试刚生成的预览（原来“先锁预览、后锁导入记录”时，取消先扫到没有预览、重试随后生成预览并提交，取消再改导入记录，会留下一份仍可确认的预览）。新增并发集成测试“估算失败后同时重试和取消”“两个导入同时重试”；`binlog_format` 的前提与后备做法（死锁时整笔事务自动重试一次）见 H-4 | 3.3、5.3、5.6、8、9 K-8、10 H-4 |
| 7 | AC14 不勾选导出的逐格比较没有限定门店 S010，同时运行的冒烟可能使前后两份文件不同 | 采纳：AC14 写明前后两次导出都指定同一批次号、都按门店 S010 筛选 | 13 AC14 |
