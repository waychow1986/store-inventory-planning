# 编码计划：库存计划与补货系统（第一期：参数、计算、补货主链路）

## 0. 目标与依据

- 目标：按已接受的意图（第 2 版，AC1～AC21）与已接受的规格 `spec.md`（FR-001～FR-101、BR、ER、SP、QB、AC 细化与 AC-101～AC-110、LF-001～LF-019），从零建成一个网页系统：React 前端 + Spring Boot 后端，MySQL、Redis、RabbitMQ、PowerJob、MinIO 按客户约束使用。
- 依据：意图、规格、已批准原型 `prototype/`（提交 0b0a459）、人的决定 R1～R24（GR-d130e6ece1cd478a914af8766091918e:1）、人的答案 Q-1、Q-2、技术负责人对计划审查问题的决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0003、-0004 与 -0005、技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1（平台新能力：服务 `additionalPorts`、依赖容器回连服务端口、依赖 `env` 引用其他依赖、依赖容器 `command`/`args`）、计划审查意见（含第三轮审查的观察项“依赖声明不能传启动参数的说法已过时”，处理见第 14 节）、项目宪章（`AGENTS.md`）、组织约定（`/etc/claude-code/CLAUDE.md`）。仓库中没有系统现状文件，也没有已有代码；本计划写的全部是新增。
- 本计划不改变规格中的任何产品行为；规格中发现的问题写在第 9 节风险中，由技术负责人决定。

回退方式：本次是首次上线，没有旧版本可回到。出问题时按以下顺序撤回：① 在 PowerJob 控制台停用（不删除）任务 `daily-inventory-plan`，避免 02:00 继续触发；② 下线 `web`、`api` 两个服务（或回退合并提交后重新部署）；③ 依赖中的数据留下不删：MySQL 库 `inventory_planning`（账号、参数、版本、历史、批次、建议、导入与导出记录）、MinIO 桶中的导入原始文件与导出文件、RabbitMQ 中未消费的消息、Redis 中的缓存与会话（可随时清除）。重新上线时 Flyway 按已执行的版本继续，不重建数据。已经被下载的导出文件撤不回（文件已离开系统）。

## 1. 总体做法

```
浏览器 ──HTTPS──> web（nginx，静态 React + 反向代理 /api/）──HTTP──> api（Spring Boot :8080）
                                                                   │  ├─ MySQL：业务数据（Flyway 建表与预置数据）
                                                                   │  ├─ Redis：按版本号的参数缓存、登录会话、测试用计算暂停开关
                                                                   │  ├─ RabbitMQ：invplan.calc.request（批次计算请求）/ invplan.calc.result（计算结果）
                                                                   │  ├─ MinIO：导入原始文件、导出 .xlsx
                                                                   │  └─ PowerJob：内嵌 worker（:27777，HTTP 协议），处理器触发定时计算
PowerJob server ──定时 02:00 派发（回连 api:27777，部署声明 additionalPorts）──> api 内嵌 worker ──> 创建定时批次
```

- 两个服务：`web`（对外）只放前端静态文件并把 `/api/` 同源转发给 `api`，前后端分离走 REST（客户约束）；同源后登录会话用 Cookie，不需要跨域配置。`api` 不对外。
- 计算在 `api` 内以 RabbitMQ 消息驱动后台运行：触发（手动或定时）只建批次并发出计算请求，接口立即返回（AC8）；计算消费者算完把结果作为消息发出（需求原文第 6 条“计算结果通过消息异步回来”），结果消费者幂等写入（AC13）。
- 参数版本：每次生效的保存或导入在一个事务里把版本号加 1，并把变化写成“参数修订”记录；任何版本 N 的完整参数都能从修订记录还原。批次创建时在同一把锁下读取当时的最新版本号并记在批次上，整批只按这一版计算（AC11、AC12）。
- 参数缓存：Redis 按版本号缓存“版本 N 的全部参数”（键 `invplan:params:v{N}`）。版本内容不可变，缓存永远不会过时；新保存产生新版本号，下一批锁定新版本号，必然读到新值（需求原文第 5 条、AC11）。最新版本号本身只从 MySQL 读，不缓存。

## 2. 改哪些文件与顺序

全部为新增文件（仓库目前只有 `README.md`、`AGENTS.md` 与 `.ai-delivery/`）。实现按下表顺序推进，每一步完成后本地提交（提交信息写对应的 AC 编号）。

| 序 | 内容 | 主要文件 | 对应 |
|---|---|---|---|
| 1 | 工程骨架：Maven 工程、Spring Boot 主类、配置、结构化日志、统一错误体与查询参数校验、`/actuator/health`；Vite + React + TS 工程、路由、顶栏、样式（由原型 `style.css` 改写）；nginx 配置与两个 Dockerfile；`.gitignore` | `api/pom.xml`、`api/Dockerfile`、`api/src/main/resources/application.yml`、`api/src/main/java/com/storeplanning/invplan/InvplanApplication.java`、`.../common/**`、`web/package.json`、`web/vite.config.ts`、`web/Dockerfile`、`web/nginx/default.conf.template`、`web/src/main.tsx`、`web/src/App.tsx`、`web/src/styles.css`、`web/src/components/TopBar.tsx`、`.gitignore` | 基础 |
| 2 | 数据库：建表迁移与预置数据（10 门店 × 30 商品、库存、296 条预置参数 = 版本 v1，4 个缺少参数）；滚动需求预测生成器 | `api/src/main/resources/db/migration/V1__schema.sql`、`api/src/main/java/db/migration/V2__SeedReferenceData.java`、`.../reference/PresetDataFormula.java`、`.../reference/ForecastSeeder.java` | AC20、FR-100 |
| 3 | 登录与会话：账号表、管理员预置账号接口、登录/退出/当前用户、2 小时无操作过期、CSRF；前端登录页、未登录跳转与回跳 | `.../auth/**`、`.../admin/PlannerAdminController.java`、`web/src/pages/LoginPage.tsx`、`web/src/api/client.ts`、`web/src/auth/**` | AC19、FR-001～FR-005、AC-107 |
| 4 | 参数维护：列表/查找/统计、单条保存与校验、没有改动、版本、修改历史；前端参数页、编辑弹框、历史抽屉 | `.../param/**`、`web/src/pages/ParamsPage.tsx`、`web/src/components/ParamEditDialog.tsx`、`web/src/components/ParamHistoryDrawer.tsx` | AC1～AC3、FR-010～FR-022、FR-040 |
| 5 | 参数导入：上传到 MinIO、整体校验、逐行错误、一次生效、错误清单下载、模板、最近导入；前端导入页 | `.../paramimport/**`、`.../storage/ObjectStorage.java`、`web/src/pages/ImportPage.tsx` | AC4～AC6、FR-030～FR-038、AC-105、AC-106 |
| 6 | 批次与计算：手动触发与确认框信息、单批互斥、计算请求/计算/结果消息、幂等写入、30 分钟超时、参数缓存；前端批次页与 10 秒刷新 | `.../batch/**`、`.../calc/**`、`.../cache/ParamVersionCache.java`、`.../messaging/**`、`web/src/pages/BatchesPage.tsx` | AC8～AC13、AC17、AC18、AC-101、AC-102、FR-041、FR-050～FR-062 |
| 7 | 定时调度：PowerJob 应用注册、任务创建/更新、内嵌 worker（27777）、处理器、定时“已跳过”；调度信息接口。开发环境只自测注册、建任务、`nextTriggerTime`、worker 在线；server 派发回连 worker 在第 8 步测试环境证明（R-1、H-1），开发环境连不通不改设计、不删 PowerJob | `.../schedule/**` | AC7、AC18 |
| 8 | 补货建议：批次下拉、统计、列表/筛选、调整、确认、批量确认、调整记录、较早批次只读；前端建议页 | `.../suggestion/**`、`web/src/pages/SuggestionsPage.tsx`、`web/src/components/AdjustDialog.tsx`、`ConfirmDialog.tsx`、`AdjustmentLogDrawer.tsx` | AC14、AC15、AC21、AC-103、AC-104、AC-108、AC-109、FR-070～FR-082 |
| 9 | 导出：生成 .xlsx 存 MinIO、下载链接、登录后继续下载、1 小时失效页；前端导出弹框与下载页 | `.../export/**`、`web/src/pages/ExportDownloadPage.tsx`、`web/src/components/ExportDialog.tsx` | AC16、FR-090～FR-093 |
| 10 | 测试环境造数入口（令牌门控）与测试环境准备脚本 | `.../testsupport/**`、`e2e/scripts/setup-test-env.sh` | 第 7 节 |
| 11 | 端到端用例与运行脚本 | `e2e/package.json`、`e2e/playwright.config.ts`、`e2e/run.sh`、`e2e/tests/*.spec.ts`、`e2e/support/**` | 第 7、8 节 |
| 12 | `README.md` 补本地运行说明 | `README.md` | — |

本计划同时写出（已在本次提交中）：`docs/dependencies.json`、`scripts/probes/{mysql,redis,rabbitmq,minio,powerjob}.sh`、`docs/deployment.json`、`.ai-delivery/features/001-v1/runtime/deployment.json`。实现中需要改动它们属于实质变化，按平台规则以 `replan` 结束。

没有要修改或删除的已有测试文件。

## 3. 接口契约

契约的位置：本节即接口契约；实现时同时在 `api/src/main/resources/static/openapi.yaml`（与本节一致）留一份机读版本，经 `GET /api/openapi.yaml`（需登录）可读。

### 3.1 通用约定

- 前缀 `/api`，JSON（UTF-8），时间为带时区偏移的 ISO-8601 字符串（例如 `2026-12-20T10:32:05+08:00`），日期为 `YYYY-MM-DD`。前端显示统一用 `Intl.DateTimeFormat('zh-CN', …)`（组织决策），精确到秒，摘要处精确到分钟（BR-4）。
- 认证：会话 Cookie `SESSION`（HttpOnly、SameSite=Lax；测试与正式环境经 HTTPS 时加 Secure）。除 `POST /api/auth/login`、`GET /api/auth/csrf`、`/api/admin/**`（Bearer 令牌）、`/api/test-support/**`（令牌头）、`/actuator/health` 外，全部要求已登录。
- CSRF：会改变数据的请求（POST/PUT/DELETE，含登录）须带请求头 `X-XSRF-TOKEN`，值取 Cookie `XSRF-TOKEN`（`GET /api/auth/csrf` 下发）。`/api/admin/**` 与 `/api/test-support/**` 不用 CSRF（不靠 Cookie 认证）。
- 后台刷新：批次页每 10 秒的自动刷新请求带请求头 `X-Background-Refresh: 1`，这类请求不计为“操作”，不延长 2 小时无操作计时（FR-003、FR-061；技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0004：自动刷新不算操作，停在批次页 2 小时不操作也过期）。
- 时间口径：应用以 UTC 的 `Instant`（统一取自注入的 `Clock`）读写所有时间列，所有时间比较的“当前时间”都由应用作为参数传入 SQL；SQL 中不使用 `NOW()`、`CURRENT_TIMESTAMP`、`SYSDATE()` 及列默认值 `CURRENT_TIMESTAMP`。JDBC 连接串带 `connectionTimeZone=UTC&preserveInstants=true`，使存取不随 MySQL 服务器或会话时区变化（第 5.4 节）。
- 错误体（所有 4xx/5xx）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `code` | string | 机器可读错误码（下表各接口列出） |
| `message` | string | 给计划员看的中文说明，不含技术细节（SP-6） |
| `param` | string? | 查询参数错误时的参数名 |
| `fieldErrors` | array? | 字段错误：每项 `field`、`code`（`REQUIRED` / `NOT_INTEGER` / `OUT_OF_RANGE` / `NEGATIVE` / `BELOW_MOQ`）、`message`（含字段名、原因与允许范围） |

- 通用错误码：`401 UNAUTHENTICATED`（没有会话）、`401 SESSION_EXPIRED`（请求带了会话 Cookie，但该会话已因 2 小时无操作被作废、或已不在 Redis 中，message“登录已过期，请重新登录”；判定见 5.7）、`403 CSRF_REJECTED`、`500 INTERNAL_ERROR`（message“系统暂时无法完成操作，请稍后重试”）、`503 DEPENDENCY_UNAVAILABLE`（MinIO/RabbitMQ 等不可用，message 同上）。
- 查询参数（组织约定）：每个列表接口只接受下面写明的参数。取值不合要求（类型不对、超出范围、空值、不在允许的取值里）、同一参数出现不止一次、或出现未列出的参数名，一律 `400 INVALID_QUERY_PARAM`，`param` 为参数名，`message` 写原因（例如“参数 batchNo：批次不存在”“参数 page：必须是不小于 1 的整数”“参数 foo：不支持的参数”），不回显参数原值。未识别的参数名在本服务所有接口一律拒绝。
- 分页参数（所有分页接口相同）：`page` 整数 ≥ 1，缺省 1；`size` 整数 1～200，缺省 50。分页响应：`{ items: [...], total, page, size }`。

### 3.2 登录与账号

| 方法与路径 | 请求 | 成功响应 | 错误 |
|---|---|---|---|
| `GET /api/auth/csrf` | — | `204`，下发 Cookie `XSRF-TOKEN` | — |
| `POST /api/auth/login` | `{ loginName: string, password: string }` | `200 { loginName, displayName }`，建立会话 | `400 CREDENTIALS_REQUIRED`（任一为空，message“请输入账号和密码”）；`401 INVALID_CREDENTIALS`（账号不存在与密码错误相同，message“账号或密码错误，请重新输入”），不锁定、不限次（FR-002） |
| `POST /api/auth/logout` | — | `204`，会话作废、Cookie 清除 | — |
| `GET /api/auth/me` | — | `200 { loginName, displayName, role: "PLANNER", currentParamVersion: int }`（顶栏用） | `401 UNAUTHENTICATED` / `401 SESSION_EXPIRED` |
| `PUT /api/admin/planners/{loginName}` | 头 `Authorization: Bearer <ADMIN_API_TOKEN>`；`{ displayName: string(1..32), password: string(8..128) }`；`loginName` 匹配 `^[a-z0-9][a-z0-9._-]{2,31}$` | `200 { loginName, displayName, created: boolean }`（不存在则建，存在则更新显示名与口令；可重复执行） | `401 ADMIN_TOKEN_INVALID`；`404`（未配置 `ADMIN_API_TOKEN` 时整个路径不存在）；`400 VALIDATION_FAILED` |

管理员预置账号的方式（意图范围第 9 条“账号由管理员预置”）：管理员用 `ADMIN_API_TOKEN` 调上面的接口。口令以 BCrypt 存储，不进日志、不回显（SP-5）。令牌校验：取请求头中 `Bearer ` 之后的值，与 `AIDH_SECRET_ADMIN_API_TOKEN` 各自做 SHA-256 后用 `MessageDigest.isEqual` 比较（常量时间，长度不同也不提前返回）；令牌错误不写入日志原值，只记“管理员令牌不正确”WARN。该路径经 `web` 转发对外可达（理由见 D-8：测试环境准备命令只能访问对外服务的地址），因此只靠令牌保护；令牌由人在机密区提供（依赖声明 `ADMIN_API_TOKEN` 的说明要求不少于 32 个随机字符），应用启动时发现已配置但短于 32 个字符即拒绝启用该路径（返回 404）并记 WARN。

### 3.3 预置数据（只读）

| 方法与路径 | 参数 | 响应 |
|---|---|---|
| `GET /api/stores` | — | `200 [ { code, name } ]`，按 code 升序（门店下拉） |
| `GET /api/store-products/{storeCode}/{productCode}/inputs` | 查询参数 `from`（日期，必填）、`days`（1～60，必填） | `200 { storeCode, productCode, currentStock: int, forecast: [ { date, quantity: int } ] }`；`404 STORE_PRODUCT_NOT_FOUND` |

`inputs` 是 AC10 的公开观察点：核验据此独立手算建议库存与补货量（理由见第 11 节 D-9）。

### 3.4 计划参数

| 方法与路径 | 参数 / 请求 | 响应 |
|---|---|---|
| `GET /api/params/summary` | — | `200 { currentVersion: { versionNo: int, createdAt, createdByName: string（预置版本为“系统预置”）, sourceType: "SEED"\|"SINGLE"\|"IMPORT"\|"TEST_RESET", sourceSummary: string }, totalCount: int, configuredCount: int, missingCount: int }`（FR-011） |
| `GET /api/params` | `storeCode`（须为已有门店编码，缺省全部）、`keyword`（1～64 字符，在商品编码或名称中包含即命中，缺省不过滤）、`paramStatus`（`ALL`\|`CONFIGURED`\|`MISSING`，缺省 `ALL`）、`page`、`size` | `200` 分页，`items[]`：`{ storeCode, storeName, productCode, productName, missing: boolean, safetyDays: int\|null, cycleDays: int\|null, moq: int\|null, lastVersionNo: int\|null, updatedByName: string\|null, updatedAt: string\|null }`；按 storeCode、productCode 升序（FR-010、FR-012） |
| `PUT /api/params/{storeCode}/{productCode}` | `{ safetyDays, cycleDays, moq }`，各为 JSON 值，原样校验 | 生效：`200 { changed: true, versionBefore: int, versionAfter: int, item: <同列表项> }`；三项都与现值相同：`200 { changed: false, versionBefore, versionAfter: versionBefore, item }`，前端提示“没有改动”（FR-016） |
| `GET /api/params/{storeCode}/{productCode}/history` | — | `200 [ { changedAt, changedByName, sourceType: "SINGLE"\|"IMPORT", importFileName: string\|null, importRowNo: int\|null, versionNo: int, before: { safetyDays, cycleDays, moq }\|null, after: { safetyDays, cycleDays, moq } } ]`，按 changedAt 倒序、同一时刻按 id 倒序；预置与测试造数产生的修订不在其中（A-5） |

单条保存的校验与错误（FR-013、FR-014、AC2；SP-3）：

- 每个字段分别校验，全部错误一次返回：`400 VALIDATION_FAILED`，`message`“保存不成功，请修改标红的字段。参数保持原值。”，`fieldErrors[]` 每项 `field`（`safetyDays`/`cycleDays`/`moq`）、`code`、`message`：
  - 缺失、`null`、空字符串 → `REQUIRED`：“安全库存天数不能为空”“补货周期不能为空”“最小起订量不能为空”；
  - 不是整数（字符串、小数如 7.5、布尔）→ `NOT_INTEGER`：“安全库存天数必须是整数（允许 0～60 的整数）”等；JSON 数字 `10.0` 视为整数 10（与导入 A-3 口径一致）；
  - 超范围 → `OUT_OF_RANGE`：“安全库存天数需在 0～60 之间（允许 0～60 的整数）”“补货周期需在 1～30 之间（允许 1～30 的整数）”“最小起订量不能为负数（允许不小于 0 的整数）”；最小起订量上限按 `int` 范围（2147483647）。
- `404 STORE_PRODUCT_NOT_FOUND`（门店商品不在预置数据中，FR-018）。
- 校验不通过时参数、版本、历史都不变。

### 3.5 参数导入

| 方法与路径 | 参数 / 请求 | 响应 |
|---|---|---|
| `POST /api/param-imports` | `multipart/form-data`，字段 `file` | `200 ImportResult`（无论生效与否；导入记录都会写入，FR-038、ER-2） |
| `GET /api/param-imports` | `limit`（1～50，缺省 10） | `200 [ { id, importedAt, importedByName, fileName, status, versionAfter: int\|null, errorRowCount: int\|null, rejectCode: string\|null } ]`，按导入时间倒序（AC-105） |
| `GET /api/param-imports/{id}/errors.xlsx` | — | `200` .xlsx，列：行号、列、原因、原值（FR-036）；`404 IMPORT_NOT_FOUND`；`409 NO_ERRORS`（该次导入没有行级错误） |
| `GET /api/param-imports/templates/{format}` | `format` 为 `xlsx` 或 `csv` | `200` 模板文件，表头只有 5 列（FR-032）；.csv 为 UTF-8 带 BOM |

`ImportResult` 字段：

| 字段 | 说明 |
|---|---|
| `id` | 导入记录编号 |
| `fileName` | 上传的原始文件名 |
| `status` | `APPLIED`（已一次生效）\| `NO_CHANGE`（全部与现值相同，没有新版本）\| `REJECTED`（未生效） |
| `rejectCode` | `REJECTED` 时：`UNSUPPORTED_TYPE` \| `EMPTY` \| `MISSING_COLUMNS` \| `TOO_LARGE` \| `TOO_MANY_ROWS` \| `UNREADABLE` \| `ROW_ERRORS` |
| `message` | 给计划员看的提示：`UNSUPPORTED_TYPE`“文件类型不支持。只能上传 .xlsx 或 .csv 文件”；`EMPTY`“文件中没有数据行”；`MISSING_COLUMNS`“缺少必需的列：{缺少的列名，顿号分隔}。必需的列为：门店编码、商品编码、安全库存天数、补货周期、最小起订量”；`TOO_LARGE`“文件超过上限：文件大小不能超过 10 MB”；`TOO_MANY_ROWS`“文件超过上限：数据行数不能超过 5,000 行”；`UNREADABLE`“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”（技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0003）；`ROW_ERRORS`“导入未生效”（FR-033、FR-035） |
| `missingColumns` | `MISSING_COLUMNS` 时缺少的列名数组 |
| `limit` | `TOO_LARGE`/`TOO_MANY_ROWS` 时 `{ name: "文件大小"\|"数据行数", max: "10 MB"\|"5,000 行" }` |
| `dataRowCount`、`errorRowCount`、`errorCount` | 数据行总数、出错行数、错误总数（FR-035） |
| `errors[]` | 全部错误：`{ rowNo, storeCode, productCode, column, reason, rawValue }`，按行号、列序；`rawValue` 是用户原始输入（不在脱敏范围，SP-7） |
| `createdCount`、`updatedCount`、`unchangedCount` | 新建、修改、与现值相同的行数（FR-037） |
| `versionBefore`、`versionAfter` | 导入前版本；生效后版本（未生效或没有改动时等于 `versionBefore`） |

导入规则（FR-030～FR-037、A-3、R8～R10）：

1. 扩展名（不区分大小写）不是 `.xlsx`/`.csv` → `UNSUPPORTED_TYPE`；大小超过 10 MB（10,485,760 字节）→ `TOO_LARGE`。这两项在读文件内容之前判断。
2. 文件原样存入 MinIO（键 `imports/{yyyy}/{MM}/{importUuid}/{原文件名}`），存失败则 `503 DEPENDENCY_UNAVAILABLE`，不写导入记录、参数不变。
3. 内容的判断顺序（FR-033；“完全为空”先于“读不了”和“缺列”判断）：
   1. 文件为 0 字节 → `EMPTY`（“文件中没有数据行”），.xlsx 与 .csv 相同，不再尝试解析。
   2. 读第一个工作表（.xlsx）或按 UTF-8（可带 BOM）读 .csv；不是有效的 .xlsx 压缩包、工作表无法解析、.csv 不是合法 UTF-8 → `UNREADABLE`（技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0003：按计划处理，提示“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”）。
   3. 第一个工作表／.csv 中没有任何非空行（“非空行”= 至少一个单元格去掉首尾空格后不为空；只含 BOM、空白、换行或空分隔符 `,,,,` 的行都算空行；没有任何行的空工作表也属此类）→ `EMPTY`。
   4. 第一个非空行为表头（行号按文件实际行），列名去掉首尾空格后匹配 5 个必需中文列名，顺序不限，多余列忽略；缺列 → `MISSING_COLUMNS`。
   5. 表头之后整行为空的行跳过、不计数据行，但行号按文件实际行；没有数据行（只有表头）→ `EMPTY`；数据行超过 5,000 → `TOO_MANY_ROWS`。
4. 逐行逐列校验，全部收集：门店编码不存在、商品编码不存在（精确匹配，去首尾空格）、三项参数为空/不是整数/超范围（同 3.4，xlsx 数字单元格 10.0 算整数）、同一门店商品出现多次（每处重复行各一条错误，原因写“与第 a、b 行重复”）。有任一错误 → `ROW_ERRORS`。
5. 全部通过：在参数版本锁下（第 5.1 节）比较现值，值有变化的行写修订与历史、更新现值；至少一行有变化则版本号加 1（全文件一个版本），否则 `NO_CHANGE`。
6. 前端在选择文件时先在本地检查扩展名与 10 MB，给出同样的提示；nginx 与 Spring 的请求体上限设为 12 MB，保证 10 MB 多一点的文件仍能到达后端得到规定提示（含导入记录）。超过 12 MB 且不经页面直接提交的请求在 `web` 处被拒绝：nginx 对 `/api/param-imports` 的 413 用 `error_page 413` 返回与后端同格式的 JSON 错误体 `413 { code: "TOO_LARGE", message: "文件超过上限：文件大小不能超过 10 MB", limit: { name: "文件大小", max: "10 MB" } }`（SP-3：结果与页面一致，参数不变）；这类请求不写导入记录（后端收不到文件，见 narrowings）；这处收窄已由技术负责人接受（DC-HT-DLV-20261220-8BA81CA6EAF3-0005：只影响绕过页面直接提交超过 12 MB 文件的调用，结果仍整体不生效、提示一致、参数不变），实现步骤须在实现报告中写明这一点。前端对 413 同样显示这句提示。

### 3.6 计算批次

批次对象 `Batch`：

| 字段 | 说明 |
|---|---|
| `batchNo` | `YYYYMMDD-NN`：业务时区（Asia/Shanghai）下开始日期 + 当天序号（两位，超过 99 用三位）；“已跳过”记录也占序号 |
| `triggerType` | `SCHEDULED`（定时）\| `MANUAL`（手动） |
| `triggeredByName` | 手动触发人显示名；定时为 null |
| `status` | `QUEUED`（排队中）\| `RUNNING`（计算中）\| `SUCCEEDED`（成功）\| `FAILED`（失败）\| `SKIPPED`（已跳过） |
| `startedAt` | 开始计算时间（批次创建即开始，参数版本在此刻锁定；30 分钟时限从此刻算，A-7） |
| `completedAt` | 成功或判为失败的时间；未完成与已跳过为 null |
| `paramVersionNo`、`missingParamCount` | 锁定的参数版本、锁定时缺少参数的门店商品数；已跳过为 null |
| `suggestionCount` | 成功时建议条数，否则 null |
| `failureReason` | 失败时：`TIMEOUT` →“计算超时未完成，本批没有产生补货建议，请重新触发计算”；其他 →“计算未完成，本批没有产生补货建议，请重新触发计算”（FR-056、FR-057） |
| `skippedNote` | 已跳过时：“批次 {activeBatchNo} 仍在计算，本次定时计算未执行” |

| 方法与路径 | 参数 / 请求 | 响应与错误 |
|---|---|---|
| `GET /api/batches` | `page`、`size` | `200 { items: Batch[], total, page, size, active: Batch\|null }`，按 startedAt 倒序（FR-059、FR-060）；`active` 为排队中或计算中的那一批（FR-052 顶部提示） |
| `GET /api/batches/trigger-preview` | — | `200 { currentParamVersion: int, participatingCount: int, missingParamCount: int, active: Batch\|null }`（FR-051 确认框） |
| `POST /api/batches` | `{}`（手动触发） | `201 Batch`（状态 `QUEUED`）；`409 BATCH_IN_PROGRESS`，message“已有批次在计算”，附 `activeBatchNo`，不新建批次（FR-052） |
| `GET /api/batches/successful` | — | `200 [ { batchNo, triggerType, triggeredByName, startedAt, completedAt, paramVersionNo, latest: boolean } ]`，按 startedAt 倒序，只含成功批次（FR-070） |
| `GET /api/schedule` | — | `200 { registered: boolean, enabled: boolean, cron: string, nextTriggerAt: string\|null, description: string }`；`cron` 与 `nextTriggerAt` 都从 PowerJob 读出（OpenAPI `fetchJob` 返回的任务表达式与 `nextTriggerTime`，后者是 PowerJob server 按其自身时区算出的下一次触发时刻，毫秒时间戳），`nextTriggerAt` 以业务时区带偏移输出（如 `2026-12-21T02:00:00+08:00`）；`description` 由 `nextTriggerAt` 的业务时区时分生成，如“每天 02:00 自动计算”，不写死。PowerJob 不可达时 `registered: false`、`nextTriggerAt: null`，页面显示“定时规则暂时无法读取”（批次页“定时规则”文字与 AC7 的观察点） |

### 3.7 补货建议

建议对象 `Suggestion`：`{ id, batchNo, storeCode, storeName, productCode, productName, currentStock: int, forecastFrom: date, forecastTo: date, forecastSum: int, avgDailyDemand: string（保留 2 位小数，四舍五入）, safetyDays, cycleDays, moq, suggestedStock: int, suggestedQty: int, moqApplied: boolean, adjustedQty: int|null, status: "PENDING"|"ADJUSTED"|"CONFIRMED", confirmedQty: int|null, confirmedByName: string|null, confirmedAt: string|null }`。三项参数是该批锁定版本中的值（BR-2）。

| 方法与路径 | 参数 / 请求 | 响应与错误 |
|---|---|---|
| `GET /api/suggestions/overview` | `batchNo`（可缺省 = 最近一个成功批次） | `200 { batch: { batchNo, triggerType, triggeredByName, startedAt, completedAt, paramVersionNo, missingParamCount, suggestionCount, needReplenishCount, pendingCount, adjustedCount, confirmedCount }\|null, editable: boolean, latestBatchNo: string\|null }`；还没有成功批次时 `batch: null`（FR-082）；`400 INVALID_QUERY_PARAM`：`batchNo` 不存在（“批次不存在”）或不是成功批次（“该批次没有补货建议”）（AC-109、ER-5） |
| `GET /api/suggestions` | `batchNo`（必填，须为成功批次）、`storeCode`（已有门店）、`keyword`（1～64）、`status`（`PENDING`\|`ADJUSTED`\|`CONFIRMED`）、`page`、`size` | `200` 分页 `Suggestion`，按 storeCode、productCode 升序（FR-073、FR-074）；`400 INVALID_QUERY_PARAM` |
| `PUT /api/suggestions/{id}/adjustment` | `{ quantity }` | `200 { changed: true, suggestion }`；与当前数量相同：`200 { changed: false, suggestion }`，前端提示“数量没有变化，未保存”；`400 VALIDATION_FAILED`（`fieldErrors[0].field = "quantity"`，`code`/`message`：`REQUIRED`“请输入调整后数量”、`NOT_INTEGER`“调整后数量必须是整数”、`NEGATIVE`“调整后数量不能为负数”、`BELOW_MOQ`“调整后数量需为 0 或不小于最小起订量 N”）；`409 SUGGESTION_CONFIRMED`“这条建议已确认，不能再调整”；`409 BATCH_NOT_LATEST`“这是较早的批次，只能查看和导出，不能确认或调整”；`404 SUGGESTION_NOT_FOUND` |
| `POST /api/suggestions/{id}/confirmation` | `{}` | `200 { suggestion }`（确认数量 = 调整后数量，没调整过 = 建议补货量，BR-3）；`409 SUGGESTION_CONFIRMED`；`409 BATCH_NOT_LATEST`；`404` |
| `POST /api/suggestions/confirmations` | `{ ids: int[] }`（1～200 个，同一批次） | `200 { confirmedCount, alreadyConfirmedCount }`；已被确认的保持原样（ER-4、A-10）；`409 BATCH_NOT_LATEST`；`400 VALIDATION_FAILED`（为空、超过 200、跨批次、含不存在的 id） |
| `GET /api/suggestions/{id}/adjustments` | — | `200 { adjustments: [ { adjustedAt, adjustedByName, beforeQty, afterQty } ]（倒序）, confirmedByName, confirmedAt }`（FR-078） |

并发口径：调整与确认用条件更新（`WHERE id=? AND status<>'CONFIRMED'`，并校验所属批次仍是最近成功批次），更新 0 行即按当前状态返回 409；先到者生效（AC-108）。

### 3.8 导出

| 方法与路径 | 参数 / 请求 | 响应与错误 |
|---|---|---|
| `POST /api/exports` | `{ batchNo: string, storeCode?: string, keyword?: string, status?: "PENDING"\|"ADJUSTED"\|"CONFIRMED" }` | `201 { exportId: uuid, fileName, rowCount, batchNo, paramVersionNo, filtersText, createdAt, expiresAt, downloadPath: "/exports/{exportId}" }`；`400 EMPTY_RESULT`“当前条件下没有可导出的建议”；`400 VALIDATION_FAILED`（批次不存在或不是成功批次、门店不存在等） |
| `GET /api/exports/{exportId}` | — | `200 { exportId, fileName, rowCount, createdAt, expiresAt, expired: boolean }`；`404 EXPORT_NOT_FOUND` |
| `GET /api/exports/{exportId}/file` | — | `200` 文件流（`Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`，`Content-Disposition: attachment; filename*=UTF-8''…`）；过期 `410 EXPORT_EXPIRED`“下载链接已失效”；`401`（未登录）；`404` |

- 下载链接 = `{页面所在源}/exports/{exportId}`（前端路由）。打开时：未登录 → 登录页，登录后回到该地址（FR-001、Q-1）；已登录 → 读元数据，过期显示“下载链接已失效”页（LF-019，含失效时间与“去补货建议页”）；未过期 → 浏览器跳到 `/api/exports/{exportId}/file` 下载。`exportId` 是随机 UUID。
- `expiresAt` = 生成时刻 + 1 小时；判定以服务端时间为准（QB-4）。
- 文件名：`补货建议_{batchNo}.xlsx`，筛选了门店时 `补货建议_{batchNo}_{storeCode}.xlsx`（FR-091）。文件内容见第 5.8 节。

### 3.9 测试环境造数入口（只在测试环境开放）

全部在 `/api/test-support/` 下，请求头 `X-Test-Support-Token` 必须等于 `AIDH_SECRET_TEST_SUPPORT_TOKEN`（常量时间比较）；服务没有注入该值时（模拟运行环境与正式环境）整个路径返回 404。令牌不对返回 `403 TEST_SUPPORT_TOKEN_INVALID`。用途与理由见第 7 节。

| 方法与路径 | 请求 | 作用 | 响应 |
|---|---|---|---|
| `POST /api/test-support/scheduled-trigger` | — | 经 PowerJob OpenAPI `runJob` 立即运行任务 `daily-inventory-plan`，由 PowerJob 派发给 worker，走与 02:00 完全相同的处理器 | `202 { powerJobInstanceId }` |
| `PUT /api/test-support/calc-hold` | `{ held: boolean }` | 置/清 Redis 键 `invplan:test:calc-hold`；置位时计算消费者把批次置为“计算中”后等待，直到清除或 35 分钟 | `200 { held }` |
| `POST /api/test-support/batches/{batchNo}/age` | `{ minutes: int(1..1440) }` | 把该批 `started_at` 设为“原值 − 指定分钟”（由应用按 UTC 计算后作为参数写入，不用数据库时间函数）；超时判定随后在 30 秒内生效 | `200 Batch` |
| `POST /api/test-support/batches/{batchNo}/redeliver-result` | — | 按该批锁定版本重新算出同一份结果，以相同 `messageId` 再投递到 `invplan.calc.result`（模拟重复送达） | `202 {}` |
| `POST /api/test-support/exports/{exportId}/expire` | — | 把该导出的 `expires_at` 设为当前时刻前 1 秒 | `200 {}` |
| `POST /api/test-support/session/expire` | （带计划员会话 Cookie）`{ mode: "IDLE" \| "PURGED" }` | `IDLE`：把当前会话的“最后操作时间”提前 2 小时 1 分钟（会话仍在 Redis 中）；`PURGED`：从 Redis 删除当前会话（等同 Redis 已按保留期清除，覆盖“离开很久后回来”的真实情形）。两种模式下浏览器原 Cookie 都不动，下一次请求即为 `SESSION_EXPIRED` | `200 {}` |
| `POST /api/test-support/store-products/{storeCode}/{productCode}/clear-parameter` | — | 把该门店商品恢复为缺少参数：在参数版本锁下删除现值、写一条 `TEST_RESET` 修订、版本号加 1（不进修改历史） | `200 { versionAfter }` |

### 3.10 服务之间：RabbitMQ 消息

交换机 `invplan.calc`（direct，持久化）。队列均持久化，消息 `deliveryMode=2`，内容 JSON（UTF-8），头 `messageId`。

| 队列（路由键） | 生产者 → 消费者 | 内容 |
|---|---|---|
| `invplan.calc.request`（`request`） | 触发服务 → 计算消费者 | `{ batchId: long, batchNo, paramVersionNo: int, calcDate: date }`；`messageId = "request-{batchNo}"` |
| `invplan.calc.result`（`result`） | 计算消费者 → 结果消费者 | `{ batchId, batchNo, paramVersionNo, outcome: "SUCCEEDED"\|"FAILED", failureCode: "CALC_ERROR"\|null, items: [ { storeCode, productCode, currentStock, forecastFrom, forecastTo, forecastSum, avgDailyDemand(字符串，4 位小数), safetyDays, cycleDays, moq, suggestedStock, suggestedQty, moqApplied } ] }`；`messageId = "result-{batchNo}"` |
| `invplan.calc.result.dlq` | 结果消费者处理抛异常时拒收进入（死信交换机 `invplan.calc.dlx`） | 原消息；结果消费者同时尝试把批次直接置为 `FAILED/CALC_ERROR`（见 5.3），仅当这一步也失败（例如数据库不可用）时才由 30 分钟超时兜底 |
| `invplan.calc.request.dlq` | 计算消费者在“出错处理”（5.3）本身也失败时拒收进入（同一死信交换机） | 原消息；批次由 30 分钟超时兜底 |

两个消费者并发度均为 1、手动确认（处理完成后 ack）。

### 3.11 服务与 PowerJob

- 应用名 `inventory-planning`，口令 `AIDH_SECRET_POWERJOB_APP_PASSWORD`。启动后（异步，失败每 30 秒重试，不影响健康检查）：用 OpenAPI 断言应用；应用不存在时以 `ADMIN_USERNAME`/`ADMIN_PASSWORD` 经 `POST /auth/thirdPartyLoginDirect`（`loginType=PWJB`）登录后调 `POST /appInfo/save` 创建应用。
- 任务 `daily-inventory-plan`：`timeExpressionType=CRON`，`timeExpression` = `AIDH_CONFIG_CALC_SCHEDULE_CRON`（缺省 `0 0 2 * * ?`），`executeType=STANDALONE`，`processorType=BUILT_IN`，`processorInfo` = 处理器类全名，`maxInstanceNum=1`，`instanceRetryNum=0`，`taskRetryNum=0`，启用。按名称查找，不存在则建，cron 不一致则更新。
- worker：`protocol=HTTP`，端口 27777（监听全部网卡；部署声明 `api` 的 `additionalPorts: [27777]`，平台放行依赖容器回连），`serverAddress=[AIDH_DEP_POWERJOB_ADDRESS]`，`storeStrategy=MEMORY`，`allowLazyConnectServer=true`。worker 向 server 上报的地址取 PowerJob 自动探测的本机地址（容器 IP）+ 27777；server 按这个地址派发。
- 处理器 `ScheduledCalcProcessor`：调用触发服务 `triggerScheduled(powerJobInstanceId)`；返回 `ProcessResult(true, "created {batchNo}" | "skipped, active {batchNo}")`。同一 `powerJobInstanceId` 重复派发只产生一条记录（唯一键）。

## 4. 数据模型（MySQL，`V1__schema.sql`）

字符集 `utf8mb4`，引擎 InnoDB，时间列 `DATETIME(3)` 存 UTC（值一律由应用按 3.1“时间口径”写入，不用列默认值或数据库时间函数；应用层转为业务时区显示），`DATE` 列为业务时区日期。全部长期保留，没有删除入口（BR-1）。

| 表 | 字段（类型，约束） | 说明 |
|---|---|---|
| `planner` | `id` BIGINT PK AI；`login_name` VARCHAR(32) UNIQUE NOT NULL；`display_name` VARCHAR(32) NOT NULL；`password_hash` VARCHAR(100) NOT NULL；`created_at`、`updated_at` DATETIME(3) NOT NULL | 计划员账号（BCrypt） |
| `store` | `code` VARCHAR(16) PK；`name` VARCHAR(64) NOT NULL | 预置门店 |
| `product` | `code` VARCHAR(16) PK；`name` VARCHAR(128) NOT NULL | 预置商品 |
| `store_product` | `store_code`、`product_code` 联合 PK（FK）；`current_stock` INT NOT NULL ≥0 | 预置门店商品与当前库存 |
| `demand_forecast` | `store_code`、`product_code`、`forecast_date` DATE 联合 PK；`quantity` INT NOT NULL ≥0 | 预置需求预测（第 5.6 节） |
| `param_head` | `id` TINYINT PK（固定 1）；`current_version` INT NOT NULL | 参数版本锁与当前版本号（`SELECT … FOR UPDATE`） |
| `param_version` | `version_no` INT PK；`created_at` DATETIME(3)；`created_by_id` BIGINT NULL；`created_by_name` VARCHAR(32) NOT NULL；`source_type` ENUM('SEED','SINGLE','IMPORT','TEST_RESET')；`import_id` BIGINT NULL；`source_summary` VARCHAR(255) | 每个版本一行 |
| `param_current` | `store_code`、`product_code` 联合 PK；`safety_days` SMALLINT NOT NULL；`cycle_days` SMALLINT NOT NULL；`moq` INT NOT NULL；`last_version_no` INT NOT NULL；`updated_by_name` VARCHAR(32) NULL；`updated_at` DATETIME(3) NULL | 现值；没有行 = 缺少参数；预置行 `updated_by_name`/`updated_at` 为 NULL（页面显示“—”） |
| `param_revision` | `id` BIGINT PK AI；`store_code`、`product_code`；`version_no` INT NOT NULL；`safety_days`、`cycle_days`、`moq` NULL（全 NULL 表示恢复为缺少参数）；`before_safety_days`、`before_cycle_days`、`before_moq` NULL；`changed_by_id` NULL、`changed_by_name` VARCHAR(32)；`changed_at` DATETIME(3)；`source_type` ENUM 同上；`import_id` NULL；`import_file_name` VARCHAR(255) NULL；`import_row_no` INT NULL；索引 (`store_code`,`product_code`,`version_no`) | 修订（既是还原任意版本的依据，也是修改历史的来源；历史只显示 SINGLE/IMPORT） |
| `param_import` | `id` BIGINT PK AI；`file_name` VARCHAR(255)；`object_key` VARCHAR(512) NULL；`imported_by_id`、`imported_by_name`；`imported_at`；`status` ENUM('APPLIED','NO_CHANGE','REJECTED')；`reject_code` VARCHAR(32) NULL；`data_row_count`、`error_row_count`、`error_count`、`created_count`、`updated_count`、`unchanged_count` INT NULL；`version_before` INT；`version_after` INT NULL | 导入记录 |
| `param_import_error` | `id` PK；`import_id` FK；`row_no` INT；`store_code` VARCHAR(64) NULL；`product_code` VARCHAR(64) NULL；`column_name` VARCHAR(32)；`reason` VARCHAR(255)；`raw_value` VARCHAR(255) NULL（截断到 255） | 行级错误（错误清单下载用） |
| `calc_trigger_lock` | `id` TINYINT PK（固定 1） | 触发互斥与批次号序号的锁 |
| `calc_batch` | `id` BIGINT PK AI；`batch_no` VARCHAR(16) UNIQUE；`trigger_type` ENUM('SCHEDULED','MANUAL')；`triggered_by_id` NULL、`triggered_by_name` NULL；`powerjob_instance_id` BIGINT NULL UNIQUE；`status` ENUM('QUEUED','RUNNING','SUCCEEDED','FAILED','SKIPPED')；`started_at` DATETIME(3)；`completed_at` NULL；`calc_date` DATE NULL；`param_version_no` INT NULL；`missing_param_count` INT NULL；`participating_count` INT NULL；`suggestion_count` INT NULL；`failure_code` ENUM('TIMEOUT','CALC_ERROR') NULL；`skipped_because_batch_no` VARCHAR(16) NULL；`active_slot` TINYINT GENERATED ALWAYS AS (IF(`status` IN ('QUEUED','RUNNING'),1,NULL)) STORED UNIQUE | `active_slot` 唯一索引在数据库层保证同一时间最多一批在排队或计算（FR-052） |
| `suggestion` | `id` BIGINT PK AI；`batch_id` FK；`store_code`、`product_code`；`current_stock` INT；`forecast_from`、`forecast_to` DATE；`forecast_sum` INT；`avg_daily_demand` DECIMAL(12,4)；`safety_days`、`cycle_days` SMALLINT；`moq` INT；`suggested_stock` INT；`suggested_qty` INT；`moq_applied` BOOLEAN；`adjusted_qty` INT NULL；`status` ENUM('PENDING','ADJUSTED','CONFIRMED')；`confirmed_qty` INT NULL；`confirmed_by_id`、`confirmed_by_name` NULL；`confirmed_at` NULL；UNIQUE(`batch_id`,`store_code`,`product_code`) | 唯一键是重复送达不重复写入的第二道保证（AC13） |
| `suggestion_adjustment` | `id` PK；`suggestion_id` FK；`before_qty`、`after_qty` INT；`adjusted_by_id`、`adjusted_by_name`；`adjusted_at` | 调整记录（AC21） |
| `export_file` | `id` CHAR(36) PK（UUID）；`batch_id` FK；`store_code`、`keyword`、`status_filter` NULL；`filters_text` VARCHAR(255)；`row_count` INT；`file_name` VARCHAR(128)；`object_key` VARCHAR(512)；`created_by_id`、`created_by_name`；`created_at`；`expires_at` | 导出记录 |

预置数据（`V2__SeedReferenceData.java`，Java 迁移，确定性公式与原型 `data.js` 同口径）：门店 S001～S010、商品 P001～P030（名称取原型）；300 个门店商品与当前库存；296 条参数（缺少参数：S003-P017、S005-P022、S008-P009、S010-P030）写入 `param_current` 与 `SEED` 修订，`param_version` v1（`created_by_name`“系统预置”），`param_head.current_version = 1`。

Redis 键：`invplan:params:v{N}`（版本 N 的全部参数，JSON，TTL 30 天，内容不可变）；`invplan:session:*`（Spring Session）；`invplan:test:calc-hold`（只在测试入口开放时使用）。

MinIO 对象：`imports/{yyyy}/{MM}/{importUuid}/{原文件名}`；`exports/{exportId}.xlsx`。桶名取 `AIDH_DEP_MINIO_BUCKET`，启动时不存在则创建。

## 5. 关键机制

### 5.1 参数版本与一致性（FR-040、FR-041、AC11、AC12、A-4）

- 单条保存、导入生效、测试造数恢复：同一个事务内 `SELECT current_version FROM param_head WHERE id=1 FOR UPDATE` → 读现值并比较 → 有变化才写 `param_revision`、更新 `param_current`、插入 `param_version(N+1)`、更新 `param_head`。没有变化则回滚、不产生版本（FR-016、R10）。
- 批次创建：同一事务内先锁 `calc_trigger_lock`，再 `SELECT … FROM param_head … LOCK IN SHARE MODE` 读当前版本 N 写入批次；参数写入与批次创建因此串行，批次记下的 N 必然是创建时刻最新且已提交的版本。
- 计算时取“版本 N 的参数”：先读 Redis `invplan:params:v{N}`；没有则从 MySQL 还原——每个门店商品取 `version_no ≤ N` 的最新一条修订，值全为 NULL 的视为缺少参数——再写入 Redis。之后的保存只会产生 N+1 及以后的修订，不影响版本 N 的还原结果，所以整批都按 N 计算，不会一半新一半旧。
- 缺少参数数 = `store_product` 表的实际行数 − 版本 N 中有参数的门店商品数，批次创建时写入（FR-054、AC17）。不写死 300：参数页统计（`/api/params/summary` 的 `totalCount`/`missingCount`）、触发确认框（`trigger-preview`）与批次创建共用同一个统计查询（`ParamStats.countFor(versionNo)`，以 `store_product` 为全集、左连接版本 N 的参数），预置数据的门店商品数变化时三处一致。

### 5.2 触发与单批互斥（FR-051、FR-052、AC8、AC18）

- 手动：事务内锁 `calc_trigger_lock` → 先执行一次超时判定（5.4）→ 有 `QUEUED/RUNNING` 批次则 `409 BATCH_IN_PROGRESS` → 否则锁定版本、生成批次号、插入 `QUEUED` 批次 → 提交后发 `request` 消息 → `201`。消息发送失败时把该批置为失败（`CALC_ERROR`）并返回 `503`。
- 定时（PowerJob 处理器）：同上，但有活动批次时插入一条 `SKIPPED` 记录（`skipped_because_batch_no` = 活动批次号），不发消息。
- `active_slot` 唯一索引兜底：并发插入第二个活动批次时数据库拒绝，按“已有批次在计算”处理。

### 5.3 计算与结果（FR-053、FR-058、AC10、AC13）

- 计算消费者：收到 `request` → 条件更新 `QUEUED→RUNNING`（更新 0 行则 ack 丢弃）→（测试入口开放且暂停键存在时等待，见 3.9）→ 补齐预测（5.6）→ 按版本 N 的参数逐个算：
  - 窗口 = `calc_date` 起连续 `cycle_days` 天（含当天，A-1）；`forecast_sum` = 窗口内预测之和；任一天缺预测 → 整批 `FAILED/CALC_ERROR`（A-2）；
  - `suggested_stock = ceil(forecast_sum × (safety_days + cycle_days) / cycle_days)`，用整数运算 `(forecast_sum × (s + c) + c − 1) ÷ c`，避免浮点误差；
  - `raw = suggested_stock − current_stock`；`suggested_qty = raw ≤ 0 ? 0 : (raw < moq ? moq : raw)`；`moq_applied = raw > 0 && raw < moq`（前端据此注明“按起订量补足”）；
  - `avg_daily_demand = forecast_sum ÷ cycle_days`，4 位小数存储，接口与导出给 2 位（四舍五入）。
  然后发 `result` 消息。当前库存取计算时的预置值（静态数据，等于批次开始时的值）。
- 计算消费者出错（FR-057）：从置为 `RUNNING` 之后到发出结果之前，任何异常（读参数、Redis/数据库短暂不可用、缺预测、发消息失败等）都被捕获：记 ERROR 日志（只含批次号与异常类型，不含参数值）→ 发出 `outcome=FAILED, failureCode=CALC_ERROR, items=[]` 的结果消息（同一 `messageId`）→ ack。发这条失败结果也失败时，直接在数据库中执行条件更新 `UPDATE calc_batch SET status='FAILED', failure_code='CALC_ERROR', completed_at=? WHERE id=? AND status IN ('QUEUED','RUNNING')` → ack；两者都失败才拒收进入 `invplan.calc.request.dlq`，由 30 分钟超时兜底。因此只要数据库或 RabbitMQ 之一可用，批次就立即失败并显示“计算未完成，本批没有产生补货建议，请重新触发计算”，不会挡住后续计算 30 分钟、也不会显示超时原因。不自动重试（FR-057）。
- 结果消费者出错：处理事务抛异常（非唯一键冲突）时回滚，再用独立事务执行上面同一条件更新把批次置为 `FAILED/CALC_ERROR`，然后拒收进入 `invplan.calc.result.dlq`。
- 结果消费者（一个事务）：`SELECT … FROM calc_batch WHERE id=? FOR UPDATE` → 状态不是 `RUNNING` → ack 丢弃（已成功的重复送达、已失败的迟到结果都在这里被丢弃，记 INFO 日志）→ 当前时间超过 `started_at + 30 分钟` → 置 `FAILED/TIMEOUT` 并丢弃结果（Q-2）→ `outcome=FAILED` → 置 `FAILED/CALC_ERROR` → 否则批量插入建议（唯一键冲突视为重复，整事务回滚后按“已处理”ack）→ 置 `SUCCEEDED`、`completed_at`、`suggestion_count`。已有建议的确认与调整从不被结果消息改写（AC13）。

### 5.4 30 分钟超时（FR-056、AC-101、AC-102、QB-2）

- `api` 内每 30 秒执行一次：`UPDATE calc_batch SET status='FAILED', failure_code='TIMEOUT', completed_at=:nowUtc WHERE status IN ('QUEUED','RUNNING') AND started_at < :deadlineUtc`，其中 `nowUtc = Instant.now(clock)`、`deadlineUtc = nowUtc − 30 分钟`，都由应用传入；`started_at` 同样由应用按 UTC 写入。比较两边都是应用给出的 UTC 值，与 MySQL 服务器或会话的 `time_zone` 无关（客户 MySQL 设为东八区时，新批次不会被立即判为超时；比 UTC 慢的时区下超时也照常生效）。手动/定时触发前、结果消费者处理前也各做一次同样的判定，所以判定不依赖轮询的时机。
- 证明：集成测试 `BatchTimeoutIT` 以连接初始化语句 `SET time_zone='+08:00'`（以及另一组 `'-05:00'`）运行：新建批次后立即执行判定，批次仍为排队中/计算中；把 `started_at` 设为 31 分钟前后判定为 `FAILED/TIMEOUT`，29 分钟前不判定。另有静态检查测试扫描 `src/main` 下的 SQL 与 `db/migration`，出现 `NOW(`、`CURRENT_TIMESTAMP`、`SYSDATE(`、`UTC_TIMESTAMP(` 即失败，防止日后回退到数据库时间。
- 判为失败后，计算消费者稍后发出的结果被 5.3 的状态检查丢弃，批次保持失败。

### 5.5 定时调度（FR-050、AC7）

见 3.11。PowerJob 按 server 进程的 JVM 默认时区解释 cron；依赖声明中 PowerJob 容器显式设置 `TZ=Asia/Shanghai` 与 `-Duser.timezone=Asia/Shanghai`（不依赖镜像内置值，待验证假设 H-6）。是否真的按北京时间 02:00 触发，以 PowerJob 算出的“下一次触发时刻”为证据：集成测试 `PowerJobScheduleIT` 与端到端 `batches.spec.ts` 读取 `nextTriggerTime`（经 `/api/schedule` 的 `nextTriggerAt`），断言它等于当前时刻之后的下一个 Asia/Shanghai 02:00:00（换算为 UTC 即 18:00:00），按北京时间 10:00 触发的错误配置会因此失败；`api` 业务时区缺省 Asia/Shanghai（`AIDH_CONFIG_APP_TIMEZONE` 可改），`api` 镜像同时设 `TZ=Asia/Shanghai`。02:00 时 `api` 未运行导致错过的不补算、不记“已跳过”（A-6）——PowerJob 派发不到 worker 时实例失败，`api` 不生成记录。

### 5.6 预置需求预测（FR-100、A-2）

预测按“业务日期”存。为让系统任何时候计算都有“未来至少 30 天”的预测，`ForecastSeeder` 在 `api` 启动时与每次计算开始前，为 `store_product` 中的全部门店商品补齐 `[今天, 今天+59]` 中缺少的日期（`INSERT IGNORE`），数量由确定性公式 `f(门店序号, 商品序号, 日期)` 得出；已存在的行不改写。这样同一日期的预测在任何时候读到的都相同，核验可经 3.3 的 `inputs` 接口读取。

### 5.7 登录会话（FR-001～FR-005、R1～R3、AC19）

- Spring Security + Spring Session（Redis，命名空间 `invplan:session`），Redis 中会话最长保留 2 小时 5 分钟，只作清理；过期与否不靠 Redis 是否还留着会话判定。
- “连续 2 小时没有操作”：会话属性 `lastActivityAt`；每个已认证请求先检查 `now − lastActivityAt > 2 小时` → 作废会话并返回 `401 SESSION_EXPIRED`；否则，不带 `X-Background-Refresh: 1` 的请求把 `lastActivityAt` 更新为当前时间。批次页 10 秒自动刷新因此不会让会话永不过期（技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0004）。
- 判定“未登录”还是“登录已过期”（FR-003）：请求没有 `SESSION` Cookie → `401 UNAUTHENTICATED`；请求带了 `SESSION` Cookie 但 Redis 中找不到该会话（已被 2 小时 5 分钟清理、Redis 被清空或已被作废）→ `401 SESSION_EXPIRED`，并在响应中清除该 Cookie（`Max-Age=0`），之后不再重复提示。退出时服务端作废会话并清除 Cookie，所以退出后的访问得到的是“未登录”，不会误报过期；登录成功时换发新的会话 Cookie。计划员中午离开 3 小时后回来，或隔天再打开页面，都看到“登录已过期，请重新登录”。由一个在 Spring Session 过滤器之前读取原始 Cookie 的过滤器实现（Spring Session 对找不到的会话不报错，只当作没有会话）。这一判定只用于需要登录的接口；`POST /api/auth/login`、`GET /api/auth/csrf` 带着旧 Cookie 也照常处理。
- 未登录 `401 UNAUTHENTICATED`、带失效会话 `401 SESSION_EXPIRED`：前端分别跳到 `/login?returnTo=…` 与 `/login?reason=expired&returnTo=…`，登录页对后者显示“登录已过期，请重新登录”；登录成功跳回 `returnTo`（只接受以 `/` 开头的站内路径）。
- 退出：作废会话、清 Cookie，回登录页（AC-107）。

### 5.8 导出文件内容（FR-092、R20、R21、R24、SP-7）

- 用 fastexcel 写一个工作表“补货建议”。第 1～5 行：批次号、参数版本、筛选条件（没有条件写“无（全部建议）”）、导出人、导出时间（业务时区，精确到秒）；第 6 行空；第 7 行表头：门店编码、门店名称、商品编码、商品名称、当前库存、建议库存、建议补货量、调整后数量、状态、日均预测需求、安全库存天数、补货周期、最小起订量；之后每条建议一行，行与顺序与 `GET /api/suggestions` 同批同条件一致（同一查询代码）；调整后数量没有时为空单元格；状态为“待确认/已调整/已确认”；日均预测需求为保留 2 位小数的数值。
- 内容以生成时刻为准（A-9）。本期导出列中没有手机号、邮箱，因此不引入脱敏函数；今后导出加入这类列时按组织约定写公用脱敏函数。
- 导出的生成同步完成（最多约 300 行），弹框先显示“正在生成导出文件”，接口返回后显示结果（LF-018）。

### 5.9 前端页面

- 路由：`/login`、`/params`、`/imports`、`/batches`、`/suggestions`（查询参数 `batch`、`store`、`keyword`、`status` 与筛选同步）、`/exports/:exportId`；`/` 跳 `/params`。
- 画面与文案按原型（LF-001～LF-019）；原型的“原型导览”“已定 Rn”标记与“模拟校验”下拉不做。
- 通过地址带入的 `batch`/`store`/`status` 不合要求时（后端 400 `INVALID_QUERY_PARAM`），页面显示 `message`（如“批次不存在”），不改用默认结果（ER-5、AC-109）。
- 批次页：每 10 秒（带 `X-Background-Refresh: 1`）刷新列表；“刷新”按钮立即刷新；手动触发前取 `trigger-preview` 显示确认框；`409` 时提示“已有批次在计算”。

## 6. 依赖与部署声明

### 6.1 外部依赖（`docs/dependencies.json`，schemaVersion 3）

全部 `realInstance` dev/test 均为 true（宪章：外部集成针对真实测试服务验证，不用 Mock）。每项的约束只有一条，对应客户“新系统也按这套来”的技术约束。

| 依赖 | 推荐形态与镜像 | 接入字段（注入为 `AIDH_DEP_{N}_{FIELD}`） | 探测脚本 | 应用中的用法 |
|---|---|---|---|---|
| `mysql` | container `mysql:8.4`，非 root 999:999，存储 `/var/lib/mysql` 5Gi | `ADDRESS`（目标）、`DATABASE`、`USERNAME`、`PASSWORD`（机密） | `scripts/probes/mysql.sh`（握手 + 以应用账号登录 DATABASE） | `spring.datasource.url=jdbc:mysql://${ADDRESS}/${DATABASE}?…`，Flyway |
| `redis` | container `redis:7.4`，999:999，不挂存储；启动命令 `sh -c 'exec redis-server --requirepass "$REDIS_PASSWORD"'`，口令为平台生成的 `PASSWORD`，经容器变量 `REDIS_PASSWORD` 传入（D-21） | `ADDRESS`（目标）、`PASSWORD`（机密） | `scripts/probes/redis.sh`（AUTH、PING、INFO） | `spring.data.redis.host/port` 取 `ADDRESS`，`spring.data.redis.password` 取 `AIDH_DEP_REDIS_PASSWORD`；参数缓存、Spring Session、测试暂停键 |
| `rabbitmq` | container `rabbitmq:4.1`，999:999，存储 `/var/lib/rabbitmq` 2Gi | `ADDRESS`（目标）、`VHOST`、`USERNAME`、`PASSWORD`（机密） | `scripts/probes/rabbitmq.sh`（AMQP 握手、打开 VHOST） | 计算请求与结果消息 |
| `minio` | container `bitnamilegacy/minio:2025.7.23`，1001:1001，存储 `/bitnami/minio/data` 5Gi | `ADDRESS`（目标）、`BUCKET`、`ACCESS_KEY`、`SECRET_KEY`（机密） | `scripts/probes/minio.sh`（健康接口 + SigV4 访问桶） | 导入原始文件、导出文件 |
| `powerjob` | container `powerjob/powerjob-server:v5.1.7`，65534:65534，存储 `/data` 2Gi（H2 核心库与日志） | `ADDRESS`（目标，HTTP 7700）、`TRANSPORT_ADDRESS`（目标，10010）、`ADMIN_USERNAME`、`ADMIN_PASSWORD`（机密） | `scripts/probes/powerjob.sh`（5.x 登录接口 + 传输端口） | OpenAPI、内嵌 worker |

应用自身的值（顶层 `secrets`，注入为 `AIDH_SECRET_{NAME}` / `AIDH_CONFIG_{NAME}`）：

| 名称 | 类型 | 环境 | 说明 |
|---|---|---|---|
| `ADMIN_API_TOKEN` | 机密，必填，`requiredInProduction` | dev、test | 管理员预置账号接口令牌（3.2） |
| `POWERJOB_APP_PASSWORD` | 机密，必填，`requiredInProduction` | dev、test | PowerJob 应用口令（3.11） |
| `TEST_SUPPORT_TOKEN` | 机密，`testOnly` | dev、test | 造数入口令牌（3.9）；模拟运行环境与正式环境不带，入口即关闭 |
| `CALC_SCHEDULE_CRON` | 配置，可选 | dev、test | 缺省 `0 0 2 * * ?`（A：定时时间可在配置中调整） |
| `APP_TIMEZONE` | 配置，可选 | dev、test | 缺省 `Asia/Shanghai` |

应用只从上述变量读取依赖与配置，不硬编码地址；仓库中不写任何连接信息与密钥。日志不打印任何机密、口令、文件内容（SP-5、AC-110）。

### 6.2 部署声明（`docs/deployment.json`，schemaVersion 2）

- 服务 `web`：构建 `web/Dockerfile`（node:22 构建 → `nginxinc/nginx-unprivileged:1.27-alpine`，`USER 101`），端口 8080，`healthPath=/healthz`（nginx 直接返回 200），对外。nginx 用模板把 `/api/` 反向代理到 `${AIDH_SERVICE_API_URL}`，`client_max_body_size 12m`（超出时按 3.5 导入规则第 6 条返回 JSON 错误体），其余路径回落到 `index.html`。`/api/admin/` 仍然转发（测试环境准备命令只能访问 `web` 的对外地址，见 D-8），保护靠 3.2 的常量时间令牌比较。
- 服务 `api`：构建 `api/Dockerfile`（`mcr.microsoft.com/openjdk/jdk:21-ubuntu` 构建 → `mcr.microsoft.com/openjdk/jdk:21-distroless` 运行，`USER 10001`，`TZ=Asia/Shanghai`），端口 8080，`additionalPorts: [27777]`（内嵌 PowerJob worker，只供 PowerJob server 派发任务回连，不对外、不做健康检查），`healthPath=/actuator/health`（只暴露 health，不显示细节；包含 db、redis、rabbit），不对外。正式环境改用客户 PowerJob 时，客户网络需放通 PowerJob server 到 `api` 的 27777。
- `testEnvironmentSetupCommands`：`bash e2e/scripts/setup-test-env.sh`——用 `ADMIN_API_TOKEN` 经 `AIDH_SERVICE_WEB_URL` 调 `PUT /api/admin/planners/{loginName}` 建（或更新）两个核验账号，可重复执行、只建不清。
- `testIdentities`：`E2E_PLANNER_A_PASSWORD`、`E2E_PLANNER_B_PASSWORD`、`TEST_SUPPORT_TOKEN`（与依赖声明中 testOnly 机密同名同值，测试环境中服务与核验各自注入一份）。
- 不声明 `fullEndToEndCommands`：本交付的端到端用例即项目全部端到端用例，经 `functionalTests` 执行一次；两处都写会让两组用例同时操作同一测试环境，与“同一时间只允许一批计算”冲突。
- `externalDomains`：`repo.maven.apache.org`（build、test）、`registry.npmjs.org`（build、test）、`mcr.microsoft.com`、`registry-1.docker.io`、`auth.docker.io`、`production.cloudflare.docker.com`（build）。
- `operations.errorLogRules`：`api` 以 Spring Boot 内置结构化日志（logstash 格式 JSON）输出，规则 `api-error-level`（`structured`，`level` = `ERROR`，`messageField=message`，high）；`web` 的 nginx 错误日志规则 `web-nginx-error`（`pattern` `\[(emerg|alert|crit|error)\] (?<message>.*)`，medium）。应用只在真实出错时写 ERROR：未处理异常、结果消息进入死信、PowerJob 注册连续失败超过 10 分钟、MinIO/RabbitMQ 调用失败；校验失败、409 冲突、重复送达丢弃都不写 ERROR。

## 7. 可测性约定

### 7.1 关键控件的无障碍角色与可见名称

页面结构按原型；以下控件的角色与名称是端到端用例和核验的定位依据（`{key}` = `门店编码-商品编码`，如 `S001-P004`）。

| 页面 | 控件（角色：名称） |
|---|---|
| 登录 | textbox：账号；密码输入框（label：密码）；button：登录；alert：错误或过期提示 |
| 顶栏 | navigation：主导航，内含 link：计划参数 / 参数导入 / 计算批次 / 补货建议（当前页 `aria-current="page"`）；status（label：当前参数版本）文字“当前参数版本 vN”；button：退出 |
| 计划参数 | combobox：门店；textbox：商品；combobox：参数状态；button：查询 / 重置；button：查看缺少参数；table：计划参数；每行 button：编辑 {key} / 设置参数 {key} / 历史 {key}；dialog：编辑参数 或 设置参数（新建），内含 textbox：安全库存天数 / 补货周期 / 最小起订量（错误文字以 `aria-describedby` 关联，`aria-invalid=true`），button：保存 / 取消；dialog：修改历史，内含 table：修改历史；status：保存结果提示 |
| 参数导入 | 文件输入（label：选择文件）；button：开始校验并导入；button：下载 .xlsx 模板 / 下载 .csv 模板；alert：导入未生效（含原因）；status：导入成功，已一次生效；button：下载错误清单；table：错误清单；table：最近导入；button：重新选择文件 |
| 计算批次 | button：刷新；button：手动触发计算；dialog：手动触发计算，内含 button：开始计算 / 取消；status：活动批次提示条；alert：已有批次在计算；table：计算批次（每行状态单元格文字为 排队中 / 计算中 / 成功 / 失败 / 已跳过）；link：查看建议 {batchNo} |
| 补货建议 | combobox：批次；combobox：门店；textbox：商品；combobox：状态；button：查询 / 重置；button：批量确认（n）；button：导出 Excel；checkbox：全选本页；table：补货建议；每行 checkbox：选择 {key}，button：确认 {key} / 调整 {key} / 记录 {key}；alert：较早批次只读提示；dialog：调整数量（textbox：调整后数量，button：保存 / 取消）；dialog：确认补货建议（button：确认 / 取消）；dialog：调整记录；dialog：导出补货建议（link：下载文件，button：复制链接） |
| 下载页 | heading：下载链接已失效；link：去补货建议页 |

### 7.2 测试身份与核验账号

验收标准只涉及一种身份（计划员）；为核对“修改人显示为登录的计划员”和两人并发操作（AC19、AC-108），建两个计划员账号：

| 身份 | 固定登录名 | 显示名 | 口令（`testIdentities` 机密名） |
|---|---|---|---|
| 计划员 | `e2e-planner-a` | 测试计划员甲 | `E2E_PLANNER_A_PASSWORD` |
| 计划员 | `e2e-planner-b` | 测试计划员乙 | `E2E_PLANNER_B_PASSWORD` |

两个账号由 `testEnvironmentSetupCommands`（`e2e/scripts/setup-test-env.sh`）在每次部署后建好或更新口令。造数入口令牌为 `TEST_SUPPORT_TOKEN`。

### 7.3 造数与清理

- 默认用应用公开接口造数：参数经 `PUT /api/params/...` 与导入接口；批次经 `POST /api/batches`；确认、调整、导出经各自接口。用例修改预置参数后，结束时按原值保存回去（会再产生一个版本，这是产品规则，接受）。
- 只在测试环境开放的造数入口（3.9，令牌 `TEST_SUPPORT_TOKEN`，依赖声明中标 `testOnly`）及其理由：

| 入口 | 需要它的状态 | 对应 |
|---|---|---|
| `scheduled-trigger` | 要等到 02:00 的定时触发；经 PowerJob 真实派发，走与 02:00 相同的处理器 | AC7、AC18 |
| `calc-hold` | “计算中”只持续约 1 秒，无法在其间修改参数、手动触发或到定时时间 | AC12、AC18、AC-101、AC-102 |
| `batches/{batchNo}/age` | 30 分钟超时要等很久 | AC-101、AC-102 |
| `batches/{batchNo}/redeliver-result` | 正常运行中重复送达是罕见状态 | AC13 |
| `exports/{exportId}/expire` | 1 小时失效要等很久 | AC16 |
| `session/expire` | 2 小时无操作过期要等很久 | AC19（细化）、FR-003 |
| `store-products/{s}/{p}/clear-parameter` | 产品不允许删除参数（R6），预置的 4 个缺少参数的门店商品被用例“补上参数”后无法再造，AC17、AC20 不能重复执行 | AC17、AC20 |

- 用例结束时：解除 `calc-hold`；把用例补上参数的门店商品用 `clear-parameter` 恢复为缺少参数；改过的预置参数按原值保存回去。

### 7.4 公开观察点

| 产品有意改变的状态 | 从哪里读 | 取值 |
|---|---|---|
| 批次状态、触发方式、版本、缺少参数数、失败原因、已跳过说明 | `GET /api/batches`；批次页表格 | `status` ∈ QUEUED/RUNNING/SUCCEEDED/FAILED/SKIPPED（页面：排队中/计算中/成功/失败/已跳过）；`triggerType` ∈ SCHEDULED/MANUAL；`failureReason`、`skippedNote` 文案见 3.6 |
| 当前参数版本 | `GET /api/params/summary`、`GET /api/auth/me`；顶栏 | 整数，每次生效的保存/导入加 1 |
| 参数现值与历史 | `GET /api/params`、`GET /api/params/{s}/{p}/history` | 见 3.4 |
| 导入结果 | `POST /api/param-imports` 响应、`GET /api/param-imports` | `status` ∈ APPLIED/NO_CHANGE/REJECTED，`rejectCode` 见 3.5 |
| 建议、状态与计算依据 | `GET /api/suggestions`、`GET /api/suggestions/overview` | `status` ∈ PENDING/ADJUSTED/CONFIRMED（页面：待确认/已调整/已确认）；`forecastSum`、`forecastFrom/To`、`moqApplied` |
| 计算输入（手算依据） | `GET /api/store-products/{s}/{p}/inputs?from=&days=` | 当前库存与逐日预测 |
| 定时任务配置 | `GET /api/schedule` | `registered`、`enabled`、`cron`、`nextTriggerAt`（PowerJob 算出的下一次触发时刻，带偏移）、`description` |
| 下载链接有效性 | `GET /api/exports/{id}` 的 `expired`、`expiresAt`；`/file` 的 410 | — |
| 会话状态 | `GET /api/auth/me` 的 401 `code` | UNAUTHENTICATED（没有会话 Cookie）/ SESSION_EXPIRED（带 Cookie 但会话已因无操作作废或已不存在） |

### 7.5 端到端用例怎么运行

- 位置 `e2e/`（Playwright Test 1.65.1，与 Agent Pod 预装浏览器同版本，`PLAYWRIGHT_BROWSERS_PATH=/ms-playwright`），入口 `bash e2e/run.sh`：`npm ci` → `npx playwright test`，`workers=1` 串行执行，基址取 `AIDH_SERVICE_WEB_URL`，口令与令牌取 `AIDH_SECRET_E2E_PLANNER_A_PASSWORD`、`AIDH_SECRET_E2E_PLANNER_B_PASSWORD`、`AIDH_SECRET_TEST_SUPPORT_TOKEN`，缺任何一个即失败并写明缺的名称（不输出值）。
- 每个用例自造自清、互不依赖、可重复执行；需要触发批次的用例先等当前活动批次结束（最多 2 分钟）再触发，以免与同时执行的冒烟用例冲突。
- 用例文件：`auth.spec.ts`（AC19、AC-107、FR-003）、`params.spec.ts`（AC1～AC3、FR-016）、`import.spec.ts`（AC4～AC6、AC-105、AC-106）、`batches.spec.ts`（AC7～AC9、AC18、AC-101、AC-102）、`calculation.spec.ts`（AC10～AC13、AC17、AC20）、`suggestions.spec.ts`（AC14、AC15、AC21、AC-103、AC-104、AC-108、AC-109）、`export.spec.ts`（AC16）。导入用的 .xlsx/.csv 由用例在运行时生成（`exceljs` 仅作测试依赖）。

## 8. 怎么证明做对：开发者命令

写在 `.ai-delivery/features/001-v1/runtime/deployment.json`：

| 类别 | 命令 | 内容 | 全量一次大致用时 |
|---|---|---|---|
| `developerSetupCommands` | `npm ci --prefix web`；`npm ci --prefix e2e` | 安装前端与端到端依赖 | 约 1～2 分钟 |
| `staticAnalysis` | `npm --prefix web run lint`；`npm --prefix web run typecheck`；`npm --prefix e2e run typecheck`；`mvn -B -q -f api/pom.xml -Plint -DskipTests compile`（`-Xlint:all -Werror`） | ESLint、TypeScript 类型检查、Java 编译告警即失败 | 约 1～2 分钟 |
| `build` | `mvn -B -q -f api/pom.xml -DskipTests package`；`npm --prefix web run build` | 后端 jar、前端静态文件 | 约 2～3 分钟（首次含下载依赖） |
| `developerTests` | `mvn -B -f api/pom.xml test`；`npm --prefix web run test` | 单元测试（不连依赖）：计算公式与取整（含 AC10 边界：补货量 ≤0、介于 0 与起订量之间、起订量为 0）、参数与调整数量校验、导入解析（列顺序、多余列、空行、BOM、10.0、重复行、行号；空文件三种：0 字节 .csv、0 字节 .xlsx、只有空工作表的 .xlsx，以及只含空白/空分隔符行的 .csv，均得 `EMPTY`“文件中没有数据行”；损坏的 .xlsx 与非 UTF-8 的 .csv 得 `UNREADABLE`）、批次号、版本还原、导出单元格内容、会话无操作判定与“带 Cookie 但会话不存在 → 登录已过期”判定、查询参数校验、管理员令牌常量时间比较（含长度不同）、SQL 不含数据库时间函数的静态检查；前端 Vitest：表单错误显示、状态标签、日期格式、401 跳转 | 约 2 分钟 + 30 秒 |
| `integrationTests` | `mvn -B -f api/pom.xml -Pintegration verify` | `*IT`，连 dev 实例（真实 MySQL、Redis、RabbitMQ、MinIO、PowerJob），不用 Mock：Flyway 与预置数据、保存/导入的版本与历史事务、并发保存串行、批次互斥与 `active_slot`、请求→计算→结果全链路、计算出错立即失败（IT 内用测试配置让版本参数读取抛出异常，其余依赖仍为真实实例；批次在 10 秒内为 `FAILED/CALC_ERROR`、显示非超时原因，随后可立即手动触发新批次）、重复送达与迟到结果丢弃、超时判定（数据库会话时区 `+08:00` 与 `-05:00` 下各跑一遍，见 5.4）、缺少参数数等于 `store_product` 行数减有参数数（临时插入一个门店商品后加一）、Redis 版本缓存与回源、MinIO 存取、导出内容与 1 小时、会话过期（最后操作时间超过 2 小时；以及从 Redis 删除会话后带原 Cookie 请求，均得 `SESSION_EXPIRED`；退出后带原 Cookie 得 `UNAUTHENTICATED`）、PowerJob 应用注册与任务创建、任务的 `nextTriggerTime` 等于下一个 Asia/Shanghai 02:00（5.5） | 约 5～8 分钟 |
| `functionalTests` | `bash e2e/run.sh` | 7.5 的端到端用例，平台对着测试环境执行 | 约 10～15 分钟 |

集成测试只使用 dev 实例中本项目的库、键前缀、队列与桶；测试开始时对 `inventory_planning` 执行 Flyway clean + migrate（仅 `integration` 配置允许 clean），以得到确定的预置数据。

## 9. 风险

| 编号 | 风险 | 证据 | 处理 |
|---|---|---|---|
| R-1 | PowerJob server 派发任务要反向连到 `api` 内嵌 worker 的 27777 端口。部署声明已为 `api` 写 `additionalPorts: [27777]`，平台放行本交付依赖容器回连服务的 `port` 与 `additionalPorts`（测试环境与模拟运行环境）；剩余风险：① 这是平台新上线的能力，本交付尚未实际跑通；② worker 上报给 server 的是自动探测的容器地址，若探测到的地址不是可回连的那一个，派发仍会失败；③ 开发环境（编码会话自测）中依赖回连任务 Pod 暂不放行，派发在开发环境必然失败，只能在第 8 步测试环境证明。派发不通时 02:00 定时计算（AC7）与“已跳过”记录（AC18 后半）不会发生 | 技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1；PowerJob 5.1.7 `PowerJobWorkerConfig`：worker 监听端口（默认 27777），server 按 worker 上报的地址派发 | 待验证假设 H-1，后备做法见第 10 节。第 7 步在开发环境只证明不需要回连的部分（注册、建任务、`nextTriggerTime`、worker 心跳在线），派发不通不改设计、不删 PowerJob；派发由第 8 步测试环境的 `batches.spec.ts` 证明。定时触发逻辑与 PowerJob 适配层分离（处理器只调用触发服务） |
| R-2 | PowerJob 官方镜像以 root 运行、默认要求外部 MySQL；本计划用 65534 运行、`user.home=/data/home`、核心库用内置 H2 文件库（不改连 MySQL，理由见 D-19），未在本环境实测 | 官方 `powerjob-server/docker/Dockerfile` 无 `USER`、日志写 `~/powerjob`；`application-product.properties` 指向 MySQL；server 的 pom 含 H2 | 待验证假设 H-2，第 6 步探测会暴露启动失败；后备见第 10 节（含改用独立 MySQL 容器作 PowerJob 核心库） |
| R-3 | MySQL 官方镜像初始化要求数据目录为空，若平台存储卷根目录带 `lost+found`，首次启动失败 | MySQL 8 `--initialize` 对非空数据目录报错；平台说明“挂载路径根目录属主不是该用户” | 待验证假设 H-3 |
| R-4 | 推荐的 `bitnamilegacy/minio` 已停止更新，镜像标签存在性未在本环境确认（Docker Hub 不可达）。（更正：上一版写的“依赖声明不能传启动参数”已过时，依赖容器现在可写 `command`/`args`；重新评估后仍不改回官方 `minio/minio`，理由见 D-20） | MinIO 社区版已停止发布官方镜像与二进制，官方镜像同样不再更新；官方镜像默认以 root 运行 | 待验证假设 H-4；正式环境建议客户提供 MinIO |
| R-5 | Redis 口令经启动命令设置（`sh -c` 展开容器变量），依赖于平台新支持的依赖容器 `command`；`--requirepass` 出现在容器内的进程参数中（只在该容器内可见）。（更正：上一版“不设口令、依赖声明不能传启动参数”已过时，本版改为启用口令，D-21） | 技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1：依赖容器可写 `command` 与 `args`；官方镜像无口令环境变量 | 待验证假设 H-7；客户提供的 Redis 须启用口令，使用 ACL 用户名时回到编码计划增加用户名字段 |
| R-6 | 测试环境里同时执行的冒烟用例与端到端用例共用同一份数据，“同一时间只允许一批”会让并发触发得到 409 | `runtime/candidate.md`：端到端命令与整组冒烟同时执行 | 用例触发前先等活动批次结束（7.5）；断言用相对值（版本号“加一”、缺少参数“减一”） |
| R-7 | 规格未说明自动刷新是否算“操作”；若按请求计，停在批次页时会话永不过期，与 R2“连续 2 小时没有操作后过期”相悖 | FR-003 与 FR-061 同时成立时的冲突 | **已决定**（技术负责人 DC-HT-DLV-20261220-8BA81CA6EAF3-0004）：自动刷新不算操作，停在批次页 2 小时不操作也过期；按 5.7 实现 |
| R-8 | 规格 FR-033 没有列出扩展名正确但内容损坏、无法读取的文件（例如改了扩展名的 .xls、截断的 .xlsx）如何提示 | FR-033 只列类型、空、缺列、超限四种 | **已决定**（技术负责人 DC-HT-DLV-20261220-8BA81CA6EAF3-0003）：按计划处理，整体不生效、参数不变，提示“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”，不退回规格 |
| R-9 | 规格 FR-050“按服务器所在时区”：容器默认时区为 UTC，若照字面会在北京时间 10:00 触发 | 容器镜像默认 `TZ` 未设置 | 把服务器时区明确设为 Asia/Shanghai：PowerJob 容器在依赖声明中设 `TZ` 与 `-Duser.timezone`（H-6），`api` 镜像设 `TZ`；以 PowerJob 算出的下一次触发时刻证明（5.5），可经 `APP_TIMEZONE`、`CALC_SCHEDULE_CRON` 调整；如客户服务器在其他时区，在依赖与机密任务中改配置 |
| R-10 | 预置需求预测按“今天起 60 天”滚动补齐，不是一次性写死的数据；规格 A-2“缺少预测则整批失败”在正常运行中不会出现 | 5.6 | 这是让“未来至少 30 天的预测”在部署后任何时候都成立的最简单做法；失败路径由集成测试（删除某天预测）证明 |
| R-11 | 改动规模：整个系统从零建成（两个服务、五个依赖、7 个页面），单次实现会话完成不了 | 第 2 节 | 按第 2 节顺序分多个会话推进，实现报告的“进度”接续；拆分建议见第 12 节 |
| R-12 | 客户现有 MySQL 的服务器或会话时区可能是东八区；凡用数据库当前时间与按 UTC 存的时间比较，都会偏 8 小时（30 分钟超时会让每批立即失败） | 计划审查意见；MySQL `NOW()` 按会话 `time_zone` 返回 | 全部时间由应用按 UTC 传入，SQL 不用数据库时间函数，JDBC 固定 `connectionTimeZone=UTC`（3.1、5.4）；`+08:00`/`-05:00` 会话时区下的集成测试与静态检查证明 |
| R-13 | 直接提交超过 12 MB 文件的调用方在 `web` 处被拒绝，后端收不到文件，因此没有导入记录 | 计划审查意见；FR-038 | 返回与后端同格式、同提示的 JSON 错误体（3.5 第 6 条），参数不变；不写导入记录，列入 narrowings。**已决定**（技术负责人 DC-HT-DLV-20261220-8BA81CA6EAF3-0005）：接受这处收窄，写进实现报告 |

规格本身的问题：R-8（缺少规则，已由技术负责人决定按计划处理）；R-7（歧义，已决定）、R-9 是规格字面与实现条件之间的歧义，本计划按不改变已确认行为的方式解决。其他未发现与意图矛盾或做不到的地方。

## 10. 待验证假设与后备做法

| 编号 | 假设 | 何时验证 | 验证失败时的后备做法 |
|---|---|---|---|
| H-1 | 测试环境中 PowerJob 容器能按 worker 上报的地址（自动探测的 `api` 容器地址 + 27777）派发任务到 `api` 内嵌 worker | 第 8 步测试环境：端到端 `batches.spec.ts` 经 `scheduled-trigger`（OpenAPI `runJob`）后出现“定时”批次，以及活动批次存在时出现“已跳过”记录。第 7 步开发环境只验证注册、建任务、`nextTriggerTime` 与 worker 在 PowerJob 中显示在线（都是 `api` 主动外连）；开发环境派发失败是平台暂不放行回连任务 Pod 的已知情况，不算假设失败 | ① 测试环境派发失败且 PowerJob 实例日志显示连不上上报地址：worker 改为上报 `AIDH_SERVICE_API_URL` 的主机名 + 27777（PowerJob worker 的外部地址属性 `powerjob.network.external.address`，5.1.7 中的确切键名在实现第 7 步核对），只改 PowerJob 适配层，不改接口、依赖与部署声明；② 改后仍不通（平台网络未按 `additionalPorts` 放行）：实现会话提交已做的改动后以 `replan` 结束，回到编码计划以 `decide`（technical）交技术负责人，选项：平台排查放行；改用客户提供的 PowerJob 并由客户网络放通；02:00 定时改由应用内调度触发（偏离客户“PowerJob 做定时调度”的约束，需人同意）。不自行换调度方式 |
| H-2 | `powerjob/powerjob-server:v5.1.7` 镜像标签存在；以 65534 运行、`-Duser.home=/data/home`、H2 文件核心库（`MODE=MySQL`）能启动；环境变量 `OMS_AUTH_INITILIAZE_ADMIN_PASSWORD` 设定内置管理员 `ADMIN` 的口令；`/auth/thirdPartyLoginDirect` + `/appInfo/save` 能建应用 | 第 6 步探测（登录成功即证明前三项）；第 7 步实现 | 镜像不可用：在依赖与机密任务中改为客户提供的 PowerJob；H2 核心库不能启动：以 `replan` 回到编码计划，在依赖声明中新增独立的 MySQL 容器依赖 `powerjob-db`（`mysql:8.4`，库 `powerjob`，平台生成口令），PowerJob 容器的 `env` 经 `{{dependency.powerjob-db.ADDRESS}}`、`{{dependency.powerjob-db.PASSWORD}}` 等引用它（PowerJob 官方支持 MySQL），不与业务库 `inventory_planning` 共用；建应用接口不可用：由客户在 PowerJob 控制台预建应用 `inventory-planning`（口令同 `POWERJOB_APP_PASSWORD`），应用启动时只断言不创建 |
| H-3 | `mysql:8.4` 以 999 运行、存储挂在 `/var/lib/mysql` 时能完成首次初始化 | 第 6 步探测 | 在依赖与机密任务中改用客户提供的 MySQL；或回到编码计划把镜像换成数据目录可设在子目录的发行版 |
| H-4 | `bitnamilegacy/minio:2025.7.23` 存在，以 1001:1001 运行、`MINIO_DATA_DIR=/bitnami/minio/data` 可写并自动建桶 | 第 6 步探测 | 改为客户提供的 MinIO；或以 `replan` 回到编码计划改用官方 `minio/minio` 最后发布的镜像并以 `args: ["server", "<存储路径下子目录>", "--address", ":9000"]` 启动（需先确认镜像内可用的非 root UID）；应用启动时自行建桶，不依赖镜像建桶 |
| H-7 | 平台按依赖声明 `container.command` 启动 `redis:7.4`（覆盖镜像入口），`sh -c` 能展开平台注入的容器变量 `REDIS_PASSWORD`，Redis 以 999 运行、无配置文件时监听全部网卡并要求口令 | 第 6 步探测：AUTH 成功且 PING 返回 PONG 即证明；口令错误时探测报告 `authenticated: false` | 平台不接受 `command` 或启动失败：以 `replan` 回到编码计划，恢复上一版不设口令的声明（去掉 `PASSWORD` 字段，应用对空口令不发 AUTH），网络层只放行本项目服务；不影响任何验收标准 |
| H-5 | PowerJob worker 5.1.7 可在 Spring Boot 3 中手工装配（`PowerJobSpringWorker` Bean），不依赖 starter 的自动配置 | 实现第 7 步 | 改用 `powerjob-worker-spring-boot-starter` 5.1.7 并按其属性配置；行为不变 |
| H-6 | PowerJob 5.1.7 server 按 JVM 默认时区解释 CRON 表达式，容器设 `TZ=Asia/Shanghai` 与 `-Duser.timezone=Asia/Shanghai` 后，`0 0 2 * * ?` 的下一次触发时刻为北京时间 02:00；OpenAPI `fetchJob` 返回的任务信息带 `nextTriggerTime` | 实现第 7 步：`PowerJobScheduleIT` 读取 `nextTriggerTime` 断言（5.5）；测试环境由 `batches.spec.ts` 经 `/api/schedule` 再次断言 | 时区设置不生效：在依赖与机密任务中改用客户提供、时区为东八区的 PowerJob，或由应用在注册任务时按 PowerJob server 实际时区换算 cron（例如 server 为 UTC 时写 `0 0 18 * * ?`），仍以 `nextTriggerTime` 断言证明；`fetchJob` 不带 `nextTriggerTime`：改为读取任务实例列表中下一次计划实例的预期触发时间，仍不能取得时以 `replan` 回到编码计划 |

## 11. 自行决定的技术做法与理由

| 编号 | 决定 | 理由 |
|---|---|---|
| D-1 | 两个服务：`web`（nginx 静态 + 同源代理）与 `api` | 客户要求前后端分离走 REST；同源代理让会话 Cookie 与 CSRF 简单，不需要跨域 |
| D-2 | 参数版本用“版本头 + 修订记录”实现，批次只记版本号 | 一份修订记录同时支撑历史显示、任意版本还原与批次一致性，不需要每批复制 300 行快照 |
| D-3 | Redis 按版本号缓存全部参数，不缓存“最新版本号” | 版本内容不可变，缓存天然不过时；“改了以后下一次计算读到新值”由版本号保证，不依赖缓存失效 |
| D-4 | 计算在 `api` 内由 RabbitMQ 请求消息驱动，结果也经 RabbitMQ 回来 | 满足“后台运行、结果通过消息异步回来”；不单独拆计算服务（300 个门店商品计算量很小），最简单 |
| D-5 | 幂等写入靠“结果消费者锁批次行 + 只在 RUNNING 时写 + 建议唯一键” | 重复送达、迟到结果用同一条规则丢弃，不需要单独的消息去重表 |
| D-6 | 批次创建即“开始计算”并锁定版本 | 与 A-7（30 分钟含排队时间）和原型（排队中已显示参数版本）一致；单批互斥下排队时间极短 |
| D-7 | 超时判定用 `api` 内 30 秒一次的清理加各处理点的即时判定，不交给 PowerJob | 这是系统内部的状态维护，不是业务定时；PowerJob 不可用时超时仍须生效，否则活动批次会一直挡住后续计算 |
| D-8 | 管理员预置账号用令牌保护的 `PUT /api/admin/planners/{loginName}`，经 `web` 转发，令牌常量时间比较 | 意图要求“账号由管理员预置”、不做用户管理页面；一个可重复执行的接口是最简单的预置方式，也供测试环境准备命令建账号。准备命令只注入对外服务的地址（`runtime/candidate.md`），`api` 不对外，所以 `web` 必须转发 `/api/admin/`；nginx 按来源限制在平台网关之后无法区分管理员与普通用户，不采用；改用令牌常量时间比较与最短 32 个字符 |
| D-9 | 增加只读接口 `GET /api/store-products/{s}/{p}/inputs` | AC10 要求按预置预测与当前库存手工核算；核验只能经公开接口取得这些输入。它是对外暴露的观察点，不改变任何页面 |
| D-10 | `GET /api/schedule` 从 PowerJob 读实际任务配置 | 批次页“定时规则”文字（LF-010）与 AC7 的观察点用同一来源，避免页面写死与真实配置不一致 |
| D-11 | 下载链接指向前端路由 `/exports/{id}`，由页面判断登录与是否过期后再下载 | Q-1 要求未登录先登录再继续下载、过期显示失效页；纯接口地址做不到“转登录页后继续” |
| D-12 | Excel 读写用 fastexcel（`org.dhatim:fastexcel`、`fastexcel-reader`），CSV 用 Apache Commons CSV | 10 MB 的 .xlsx 用流式读取，内存占用小；两者满足 .xlsx 读写需要 |
| D-13 | 数据访问用 Spring `JdbcClient` + Flyway，不用 JPA | 版本锁、条件更新、生成列唯一索引等都需要明确的 SQL，直接写 SQL 最简单 |
| D-14 | 查询参数中未识别的参数名一律 400 | 组织约定要求写明并在同一服务内一致；拒绝能尽早暴露调用错误 |
| D-15 | 版本选择：Java 21、Spring Boot 3.5.x（最新补丁）、PowerJob client/worker 5.1.7、React 19、Vite 7、react-router 7、TypeScript 5、Vitest 3、Playwright 1.65.1 | 与 Agent Pod 预装的 JDK 21、Node、Playwright 1.65.1 匹配；PowerJob 客户端与 server 版本一致 |
| D-16 | 文件损坏时提示“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”（`UNREADABLE`）；0 字节或没有任何非空行的文件先于“读不了”“缺列”判为 `EMPTY` | 技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0003；FR-033“完全为空”的提示 |
| D-17 | 计算消费者与结果消费者出错时先发失败结果、再退到数据库条件更新，最后才进死信 | FR-057 要求非超时失败显示“计算未完成…”；只依赖 30 分钟超时会挡住后续计算并显示错误原因 |
| D-18 | “带 Cookie 但会话不存在”判为登录已过期，而不是把 Redis 会话保留期放长 | 覆盖任意长时间离开（含 Redis 被清空），不让过期会话长期占用 Redis；退出时清 Cookie，不会误报 |
| D-19 | PowerJob server 的核心库继续用容器自带的 H2 文件库，不改连 `mysql` 依赖 | 客户约束是“MySQL 存业务数据”，调度元数据不是业务数据；`mysql` 依赖的应用账号只对 `inventory_planning` 有权限（宪章最小权限），给 PowerJob 单独建库需要 root 口令，与业务库共用则会把 PowerJob 的表混进 Flyway 管理的库；这个 PowerJob 容器只用于开发与测试，正式环境建议用客户现有 PowerJob 集群（自带存储），“方便以后并入现有体系”由应用只用 PowerJob 标准 OpenAPI 与 worker 保证，与 server 用什么存储无关。H2 不可用时的后备见 H-2 |
| D-20 | MinIO 依赖仍推荐 `bitnamilegacy/minio:2025.7.23`，不改回官方 `minio/minio` | 上一版“依赖声明不能传启动参数”的理由已过时，已更正（R-4）。重新评估：官方镜像现在可用 `args` 传 `server` 参数启动，但 MinIO 社区版已停止发布官方镜像，改回去同样得不到更新；官方镜像默认以 root 运行，镜像内可供 `runAs` 使用的非 root UID 未经确认，而 bitnamilegacy 默认以 1001 运行并自带建桶。改换没有任何验收标准上的收益，反而新增一个待验证项；正式环境建议用客户现有 MinIO |
| D-21 | Redis 平台容器启用口令：`command` 为 `sh -c 'exec redis-server --requirepass "$REDIS_PASSWORD"'`，`REDIS_PASSWORD` 取平台生成的机密 `PASSWORD`，新增接入字段 `PASSWORD`（机密），探测先 AUTH | 宪章“安全与隐私”（最小权限、凭据留在服务端）；上一版不设口令只因“依赖声明不能传启动参数”，该限制已解除（技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1）。口令经容器变量传入，不写进声明与仓库；用 `exec` 让 redis-server 接收停止信号。客户现有 Redis 通常要求口令，正式环境改为客户提供时直接经 `PASSWORD` 字段接入。后备见 H-7 |

## 12. 拆分建议

建议**不拆分交付**：参数 → 计算 → 补货建议 → 导出是一条主链路，任何一段单独交付都无法让计划员完成意图要解决的问题，验收也必须整条跑通。实现按第 2 节 12 步顺序在多个会话中推进（每步本地提交，实现报告“进度”接续）。

如技术负责人仍希望拆成两个交付，可选的切法：

1. 交付 A（先）：第 2 节第 1～7 步与第 10、11 步中相应部分——登录、参数维护与导入、参数版本、批次与计算、定时调度（AC1～AC13、AC17～AC20、AC-101、AC-102、AC-105～AC-107、AC-110）。补货建议只能在批次上看到条数，计划员看不到明细。
2. 交付 B（后）：第 8、9 步——补货建议页、确认与调整、导出（AC14～AC16、AC21、AC-103、AC-104、AC-108、AC-109）。

## 13. 验收标准与证明方式

| 验收标准 | 端到端用例（`functionalTests`） | 开发者测试 / 集成测试 |
|---|---|---|
| AC1、AC2、AC3、AC1/2/3（细化） | `params.spec.ts` | 参数校验单元测试；保存事务与历史 IT |
| AC4、AC5、AC6、AC-105、AC-106 | `import.spec.ts`（运行时生成合规/不合规 .xlsx 与 .csv，含 10 MB 与 5,000 行上限；空文件三种：0 字节 .csv、0 字节 .xlsx、只有空工作表的 .xlsx，均提示“文件中没有数据行”；损坏的 .xlsx 提示“文件无法读取…”；直接以接口提交 13 MB 文件得到 413 与“文件超过上限：文件大小不能超过 10 MB”） | 导入解析单元测试（含上列空文件与损坏文件）；一次生效与回滚 IT |
| AC7 | `batches.spec.ts`：`/api/schedule` 显示已注册、启用，`nextTriggerAt` 等于下一个北京时间 02:00:00（`+08:00`）；`scheduled-trigger` 经 PowerJob 真实派发（server 回连 `api:27777`，只在测试环境可证明，H-1）后出现“定时”批次 | `PowerJobScheduleIT`：注册与任务创建，PowerJob 的 `nextTriggerTime` 等于下一个 Asia/Shanghai 02:00（H-6） |
| AC8、AC9、AC18 | `batches.spec.ts`（`calc-hold` 保持计算中，再手动触发与定时触发） | 互斥与 `active_slot` IT |
| AC10 | `calculation.spec.ts`：取若干建议，用 `inputs` 接口独立手算比对，覆盖补货量为 0、按起订量补足、正常三类 | 公式单元测试（含整数取整边界） |
| AC11、AC12 | `calculation.spec.ts`（AC12 用 `calc-hold` 在计算中修改与导入参数） | 版本还原与缓存 IT |
| AC13 | `calculation.spec.ts`：确认、调整后 `redeliver-result`，建议条数与数值、确认与调整都不变 | 重复送达 IT |
| AC14、AC15、AC21、AC-103、AC-104、AC-108、AC-109 | `suggestions.spec.ts`（AC-108 用两个账号的两个浏览器上下文） | 条件更新与并发 IT |
| AC16 | `export.spec.ts`：下载并解析 .xlsx 与页面比对；`expire` 后打开链接显示失效页；未登录打开先到登录页 | 导出内容单元测试 |
| AC17、AC20 | `calculation.spec.ts`（补上一个缺少参数后缺少数减一，结束时 `clear-parameter` 恢复） | 预置数据 IT |
| AC19、AC-107、FR-003 | `auth.spec.ts`：`session/expire` 的 `IDLE` 与 `PURGED` 两种模式下，再点任一按钮都转到登录页并显示“登录已过期，请重新登录”，重新登录后回到原页面；退出后再打开页面只转登录页、不显示过期提示 | 会话判定单元测试；会话过期 IT（含 Redis 中会话被删除） |
| AC-101、AC-102 | `batches.spec.ts`（`calc-hold` + `age` → 失败原因；解除暂停后结果迟到仍为失败） | 超时与迟到结果 IT |
| AC-110 | — | 日志检查测试：IT 运行期间捕获日志，断言不含已注入的口令与机密值（只比较，不打印）；需要读代码证明的部分由 AI 评审确认 |

## 14. 计划审查意见与处理

本版按计划审查（coding-plan.review）意见与技术负责人的三项决定修订，全部意见均已采纳，没有不同意的意见。第二轮计划审查没有新的阻断或观察意见，只把超过 12 MB 直接提交不留导入记录的收窄交人决定；技术负责人已接受（-0005）。上一版按技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1 修订 PowerJob 回连相关内容；本版按第三轮审查的观察项更正“依赖声明不能传启动参数”的说法，给 Redis 加口令，MinIO 镜像维持不变（见表末两行）。接口与数据模型未改动。

| 意见 | 处理 | 修订位置 |
|---|---|---|
| 交人决定：损坏文件的“文件无法读取”提示 | 按技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0003 按计划处理，不退回规格 | 3.5、R-8、D-16 |
| 交人决定：批次页自动刷新是否算操作 | 按技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0004：不算操作 | 3.1、5.7、R-7 |
| （要紧）完全为空的文件得不到“文件中没有数据行” | 采纳：0 字节与没有任何非空行的文件在读表头、判断读不了之前判为 `EMPTY`；单元测试与 `import.spec.ts` 加入 0 字节 .csv、0 字节 .xlsx、空工作表 .xlsx | 3.5 第 3 条、第 8 节、第 13 节 |
| （要紧）离开超过 2 小时 5 分钟后看不到“登录已过期” | 采纳第二种做法：带会话 Cookie 但会话已不存在也返回 `SESSION_EXPIRED`（退出清 Cookie，不误报）；测试入口加 `PURGED` 模式，集成测试覆盖 Redis 中会话被删除 | 3.1、3.9、5.7、D-18、第 8 节、第 13 节 |
| （要紧）超时判定受数据库时区影响 | 采纳并扩展到全部时间：应用按 UTC 传入当前时间，SQL 不用数据库时间函数，JDBC 固定 UTC；`+08:00`/`-05:00` 会话时区集成测试与静态检查 | 3.1、第 4 节、3.9、5.4、R-12 |
| AC7 未核对实际在北京时间 02:00 触发 | 采纳：`/api/schedule` 改为返回 PowerJob 算出的 `nextTriggerAt`（不再写死时区）；集成测试与端到端断言它等于下一个北京时间 02:00；依赖声明中 PowerJob 容器显式设 `TZ` 与 `-Duser.timezone`；新增待验证假设 H-6 | 3.6、5.5、7.4、R-9、H-6、第 13 节、`docs/dependencies.json` |
| 计算出错时批次要等 30 分钟并显示超时 | 采纳：计算消费者捕获异常后发失败结果（`CALC_ERROR`），失败再退到数据库条件更新；结果消费者出错同样立即置失败；集成测试覆盖 | 3.10、5.3、D-17、第 8 节 |
| 缺少参数数按固定 300 计算 | 采纳：按 `store_product` 实际行数，参数页统计、触发确认框、批次创建共用同一查询 | 5.1、5.6、第 8 节 |
| 管理员接口对外可达、比较方式未写 | 采纳常量时间比较与最短 32 个字符；仍经 `web` 转发，理由：测试环境准备命令只能访问对外地址 | 3.2、6.2、D-8、`docs/dependencies.json` |
| 超过 12 MB 直接提交得到通用拒绝 | 采纳：nginx 对 413 返回与后端同格式、同提示的 JSON 错误体；不写导入记录（列入 narrowings） | 3.5 第 6 条、6.2、R-13 |
| 交人决定：超过 12 MB 直接提交不留导入记录的收窄（第二轮审查） | 按技术负责人决定 DC-HT-DLV-20261220-8BA81CA6EAF3-0005 接受收窄；实现步骤在实现报告中写明 | 0、3.5 第 6 条、R-13 |
| 技术负责人退回意见 GR-7bff94f11d1e430587cc4011c22e2849:1：平台已支持服务 `additionalPorts` 与依赖容器回连 | 采纳：`docs/deployment.json` 的 `api` 加 `additionalPorts: [27777]`；R-1、H-1 与第 10 节后备做法改写为“开发环境不验证派发、第 8 步测试环境证明，上报地址不通时改报服务名”；PowerJob 核心库按客户约束判断继续用 H2（D-19），H2 不可用时改用独立 MySQL 容器并经 `{{dependency.…}}` 引用（H-2）。其余内容未改 | 0、1、2 第 7 步、3.11、6.2、R-1、R-2、H-1、H-2、D-19、第 13 节、`docs/deployment.json`、`docs/dependencies.json`（powerjob 推荐理由文字） |
| （观察，第三轮计划审查）R-4、R-5 与依赖声明中 minio、redis 推荐理由里“依赖声明不能传启动参数”已过时；建议重新评估是否改回官方 MinIO 镜像、是否给 Redis 加口令 | 采纳：更正这句说法。Redis 改为启用口令（D-21，新增 `PASSWORD` 接入字段与平台生成机密，探测脚本先 AUTH，新增待验证假设 H-7）；MinIO 重新评估后仍用 bitnamilegacy 镜像，理由改写（D-20，H-4 后备补上改用官方镜像的做法）。接口契约、数据模型、部署声明与验收证明方式均未改 | 0、6.1、R-4、R-5、H-4、H-7、D-20、D-21、`docs/dependencies.json`（redis、minio 两项）、`scripts/probes/redis.sh` |
| 准备依赖步骤退回（技术负责人或项目所有者）：PowerJob 镜像标签 `powerjob/powerjob-server:5.1.7` 在 Docker Hub 不存在（HTTP 404），5.1.x 的标签带 `v` 前缀 | 采纳：标签改为 `powerjob/powerjob-server:v5.1.7`。只改标签：版本仍为 5.1.7、镜像仓库不变、保留 PowerJob；Maven 中 PowerJob client/worker 的版本号 5.1.7 本来不带前缀，不变（D-15）。其余计划内容未改 | 6.1、H-2、`docs/dependencies.json`（powerjob 的 `container.image`） |
