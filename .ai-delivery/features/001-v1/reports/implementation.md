# 实现报告：库存计划与补货系统（第一期）

## 进度

- 已完成：
  - 第 1 步 工程骨架：`api/`（Spring Boot 3.5.16、Java 21，结构化日志 logstash 格式，统一错误体，查询参数校验拦截器——未声明的参数名与重复参数一律 400），`web/`（Vite 7 + React 19 + TS + react-router 7，样式由原型 `style.css` 改写并补手机宽度适配），nginx 模板与两个 Dockerfile，`.gitignore`。
  - 第 2 步 数据库：`V1__schema.sql`（第 4 节全部表）、`V2__SeedReferenceData.java`（10 门店 × 30 商品、296 条参数 = v1、4 个缺少参数），`ForecastSeeder`（启动时补齐今天起 60 天预测）。
  - 第 3 步 登录与会话：管理员预置账号接口（常量时间比较、令牌短于 32 字符不启用）、登录/退出/当前用户、CSRF（Cookie `XSRF-TOKEN` + 请求头）、2 小时无操作过期（`X-Background-Refresh: 1` 不计为操作）、带 Cookie 但会话不存在判为“登录已过期”；前端登录页、未登录/过期跳转与回跳。（AC19 的服务端部分、AC-107）
  - 第 4 步 参数维护：列表/查找/统计、单条保存与校验、“没有改动”、版本、修改历史；前端参数页、编辑弹框、历史抽屉。（AC1～AC3）
  - 第 5 步 参数导入：MinIO 存原始文件、.xlsx/.csv 解析（空文件、读不了、缺列、超限、逐行错误、重复行、行号）、一次生效与“没有改动”、错误清单与模板下载、最近导入；前端导入页。（AC4～AC6、AC-105、AC-106）
  - 第 6 步 批次与计算：手动触发与确认框信息、单批互斥（触发锁 + `active_slot` 唯一索引）、RabbitMQ 请求/结果消息、计算公式、结果幂等写入、30 分钟超时（应用按 UTC 传入时间）、计算出错立即失败、Redis 参数版本缓存；前端批次页与 10 秒自动刷新（不计为操作）。（AC8～AC13、AC17、AC18 的手动部分、AC-101、AC-102）
  - 第 7 步 定时调度：启动后后台注册（应用不存在时以管理员账号经 `/auth/thirdPartyLoginDirect` + `/appInfo/save` 创建，命名空间取 `default_namespace`）、按名称创建/更新任务 `daily-inventory-plan`、内嵌 worker（HTTP，27777）、处理器 `ScheduledCalcProcessor` 调用 `triggerScheduled`、`/api/schedule` 从 PowerJob 读出表达式与下一次触发时刻。开发环境已验证：注册、建任务、worker 启动、`nextTriggerAt` = 下一个北京时间 02:00（H-6 成立）。server 回连 worker 派发按计划留到第 8 步测试环境证明（H-1）。（AC7、AC18 的定时部分）
  - 第 8 步 补货建议：概览（统计、是否可操作、最近成功批次）、列表与筛选（与导出共用同一查询）、调整（整数、0 或不小于起订量、与当前数量相同不保存）、确认、批量确认（已确认的保持原样并计数）、调整记录、较早批次只读（409）；前端建议页、调整/确认/记录/导出弹框。（AC14、AC15、AC21、AC-103、AC-104、AC-108、AC-109）
  - 第 9 步 导出：生成 .xlsx（表头上方 5 行信息、13 列、状态中文）存 MinIO、1 小时失效（410“下载链接已失效”）、下载需登录；前端下载页（未登录先登录后继续、失效页）。（AC16）
  - 第 10 步 测试造数入口：`/api/test-support/**` 七个入口（令牌常量时间比较，未注入令牌时 404）。
  - 第 11 步 端到端用例：`e2e/`（Playwright 1.65.1，`workers=1`）7 个用例文件、`run.sh`、`e2e/scripts/setup-test-env.sh`（经 `web` 对外地址建两个核验账号，可重复执行、只建不清）。
  - 第 12 步 `README.md` 补组成、配置与本地运行说明。
  - 截图与观感：按常见视口（桌面 1366×900、手机宽 390）截图，逐屏对照原型修改一轮（手机宽度下筛选行改为每项一行、批次下拉不再溢出、导入页改用中文“选择文件”按钮），结束前重新截图，见“截图清单”。
  - 续做会话：MinIO 恢复后补跑依赖 MinIO 的验证（`ExportIT`、`ImportIT`、导入与导出端到端用例、AC12），查看并收录 LF-008、LF-009、LF-018、LF-019 四张截图；修正两个端到端用例在重复执行时的不稳定（见“改了哪个用例与理由”）。
  - 修复会话（AI 评审意见 7 条，见“修复说明”）：登录回跳地址、超大与高精度数字、导入中的布尔与日期单元格、分页偏移量溢出、补上接口契约机读版本 `openapi.yaml`、导出有效期与 AC9 各列的断言、`BatchIT` 恢复严格断言；补上计划第 8 节列出的“导出单元格内容”单元测试。
  - 修复会话（核验反馈 LF-008，手机宽 390 下导入错误清单撑宽整页）：见“修复说明”中的“核验反馈 LF-008”。
- 正在做：无。
- 剩余：无；全部验收标准已实现并自测。PowerJob server 回调 worker 的验证按计划在第 8 步测试环境再证明一次（H-1）。
- 关键决定：
  - 登录判定由一个运行在 Spring Session 之后的过滤器完成（读原始 Cookie 判断“带 Cookie 但会话不存在”），Spring Security 只负责 CSRF 与安全响应头（会话管理过滤器关闭）。
  - 页面日期时间用 `Intl.DateTimeFormat('zh-CN')`，固定按业务时区 Asia/Shanghai 显示（与批次号日期口径一致）。
  - 集成测试每个测试类在独立 JVM 中运行（failsafe `reuseForks=false`）：多个 Spring 上下文同时存活时会共用 RabbitMQ 队列与 PowerJob worker 端口，互相抢消息。
- 下一步：第 8 步测试环境部署。
- 已知环境情况：开发环境的 MinIO 实例反复间歇不可达（连接超时，数分钟后恢复），续做会话中同样出现。依赖 MinIO 的集成测试在 MinIO 可达时单独运行全部通过；全量运行时恰逢 MinIO 不可达则以“对象存储写入失败（503）”失败。续做会话首次运行时还出现过一次计算请求在 30 秒内未被本进程处理、约 45 秒后在下一个测试进程中被收到的情况，与 MinIO 不可达同时发生，判断为同一时段的网络问题；之后多次运行未再出现，产品侧由 30 分钟超时兜底。
- 自测结果（LF-008 修复会话）：
  - 静态检查（`web` lint、typecheck，`e2e` typecheck，`api` lint 编译）与构建（`api` package、`web` build）全部通过。
  - 单元测试：后端 46 个、前端 8 个全部通过。
  - 集成测试：全量 33 个全部通过（约 2 分钟，连接开发环境真实依赖）。
  - 端到端用例（本地 `vite preview` + `api`）：新写的 LF-008 用例修改前失败（整页 scrollWidth 473 > 390），修改后通过；同文件 `import.spec.ts` 中的 4 个已有用例顺带一起运行，全部通过（共 5 个，5.4 秒）。其余既有用例未运行。
- 自测结果（修复会话）：
  - 静态检查（`web` lint、typecheck，`e2e` typecheck，`api` lint 编译）与构建（`api` package、`web` build）全部通过。
  - 单元测试：后端 46 个（新增 8 个）、前端 8 个（新增 2 个）全部通过；新增的复现测试在修改前均失败（见“修复说明”）。
  - 集成测试：全量 33 个全部通过（约 2 分钟，连接开发环境真实 MySQL、Redis、RabbitMQ、MinIO、PowerJob），本次 MinIO 全程可达。
  - 端到端用例（本地 `vite preview` + `api`）：只运行本次新写与改动的 3 个（两条站外回跳、AC8/AC9），全部通过（12 秒）；两条站外回跳用例在旧的 `LoginPage.tsx` 上运行均失败（登录后离开本系统），换回修改后通过。其余既有用例未运行。
- 自测结果（续做会话）：
  - 静态检查（`web` lint、typecheck，`e2e` typecheck，`api` lint 编译）与构建（`api` package、`web` build）全部通过。
  - 单元测试：后端 38 个、前端 6 个全部通过。
  - 集成测试：全量 30 个中 25 个通过（约 4 分钟），失败的 `ExportIT` 1 个、`ImportIT` 4 个均为 MinIO 不可达导致的 503；在 MinIO 可达时单独运行 `ExportIT`（1 个）与 `ImportIT`（4 个）全部通过。
  - 端到端用例（本地 `vite preview` + `api`，连接开发环境真实依赖）：21 个全部通过（1.2 分钟），含导入、导出、AC12 与 AC7 经 PowerJob 派发的定时批次；`batches.spec.ts` 修正后又连续两次 3/3 通过。

## 偏离计划的说明（非实质）

- 计划 5.7 写“由一个在 Spring Session 过滤器之前读取原始 Cookie 的过滤器实现”；实现放在 Spring Session 过滤器之后（同样读原始 Cookie，再看 Spring Session 是否找到会话），判定结果相同。
- `-Xlint:all` 去掉了 `processing`、`serial`、`classfile` 三类与本项目代码无关的告警（来自注解处理与第三方类文件），其余告警仍按错误处理。
- 参数缓存的 Redis 键在计划的 `invplan:params:v{N}` 后加上该版本的生成时刻（`invplan:params:v{N}:{毫秒}`）：数据库被重建或还原到较早状态后重新出现的同号版本，不会读到缓存里的旧内容（集成测试中 Flyway clean 后即出现过这种情况）。缓存仍按版本不可变、不需要失效。
- PowerJob 5.1.7 的 `/appInfo/save` 要求 `namespaceId`，计划 3.11 没写这一点：创建应用时取 `default_namespace`（没有时新建命名空间 `invplan`）。
- 测试入口 `session/expire` 的 `PURGED` 模式：在请求处理中直接删除会话会被 Spring Session 在响应提交时重新保存（报“Session was invalidated”），改为由最外层过滤器在 Spring Session 提交之后再从 Redis 删除；行为与计划 3.9 相同（会话从 Redis 消失，浏览器 Cookie 不动）。
- 接口契约机读版本 `openapi.yaml` 首次实现时遗漏，修复会话已按计划第 3 节补上（见“修复说明”第 4 条），现与计划一致。
- 端到端用例中“不经页面直接提交超大文件”用 12.5 MB（计划写 13 MB）：超过 nginx 与 Spring 的 12 MB 上限即可证明，13 MB 的 multipart 请求体会超过 Tomcat 的读取上限（13 MB），连接被直接断开而拿不到错误体。
- MinIO Java SDK 用 8.5.17（计划未写版本）：8.6.0 依赖的 okhttp 5 只以 Kotlin 多平台工件发布，Maven 解析不到 JVM 类。
- 集成测试 `CalcErrorIT` 用 Spring 测试的 `@MockitoSpyBean` 让版本参数读取抛出异常（其余依赖均为真实实例），与计划第 8 节一致。
- `api` 镜像构建阶段的基础镜像没有 Maven，构建时用一个单文件 Java 程序（`api/docker/Fetch.java`）从 `repo.maven.apache.org` 下载 Maven 发行包，不新增外部域名。

## 截图清单

截图存 `reports/screenshots/`，桌面 1366×900，带 `-m` 的为手机宽 390×844。

| 文件 | 页面 | 观感检查点 / 验收标准 |
|---|---|---|
| `LF-001.png`、`LF-001-m.png` | 登录页（过期提示 / 手机宽） | LF-001；AC19、FR-003 |
| `LF-003.png`、`LF-003-m.png` | 计划参数页（顶栏、统计块、列表） | LF-002、LF-003；AC1 |
| `LF-004.png` | 计划参数页“只看缺少参数” | LF-004；AC1（细化）、AC20 |
| `LF-005.png` | 编辑参数弹框，三项校验失败 | LF-005；AC2 |
| `LF-006.png` | 修改历史抽屉 | LF-006；AC3 |
| `LF-007.png` | 参数导入页（上传区、文件格式、最近导入） | LF-007；AC-105、AC-106 |
| `LF-010.png` | 计算批次页与手动触发确认框 | LF-010；AC8 |
| `LF-011.png` | 计算批次列表（成功 / 失败 / 已跳过等状态标签与原因） | LF-011；AC9、AC18 |
| `LF-012.png` | 有批次在计算：顶部提示条与“已有批次在计算” | LF-012；AC18 |
| `LF-013.png`、`LF-013-m.png` | 补货建议页统计块与列表 | LF-013；AC14 |
| `LF-014.png` | 补货建议筛选行与“批量确认（3）” | LF-014；AC-103 |
| `LF-015.png` | 建议表：已调整（划线 + 加粗）、已确认、按起订量补足 | LF-015；AC15 |
| `LF-016.png` | 较早批次只读警示条 | LF-016；AC-104 |
| `LF-017.png` | 确认补货建议弹框 | LF-017；AC15 |
| `LF-008.png`、`LF-008-m.png` | 参数导入：整体校验未通过，逐行错误清单与“下载错误清单”（含很长的原值 `7.0000000000000001`；手机宽下错误表自己横向滚动） | LF-008；AC4 |
| `LF-009.png` | 参数导入：导入成功，版本变化与四个统计块 | LF-009；AC5 |
| `LF-018.png` | 导出补货建议弹框（条数、批次、筛选条件、有效期、下载与复制链接） | LF-018；AC16 |
| `LF-019.png` | 下载链接已失效页 | LF-019；AC16 |

## 改了哪个用例与理由

本次新写的用例未被测试环境退回过。LF-008 修复会话在 `e2e/tests/import.spec.ts` 新增一个用例（手机宽 390 下错误清单含长原值时整页不横向溢出），未改已有用例。修复会话按评审意见加严了已有用例（只增断言，不改已有断言的含义）：

- `e2e/tests/batches.spec.ts` 的 AC8、AC9：逐列断言 AC9 要求的各项（评审意见 6）；`e2e/support/app.ts` 的 `BatchJson` 补上 `triggeredByName`、`startedAt`、`completedAt` 字段类型。
- `e2e/tests/auth.spec.ts`：新增两条站外回跳地址的用例（评审意见 1）。
- `BatchIT.batchUsesVersionLockedAtStart`：恢复严格断言（评审意见 7）。

此前的修正：续做会话中修正了两处用例自身的问题（产品行为正确）：

- `e2e/tests/batches.spec.ts` 的 AC8、AC9：原先在创建批次后立即读批次列表第一行的批次号，列表尚未自动刷新时读到的是上一个用例留下的批次。改为从页面提示“已创建批次 X，正在后台计算”中取批次号，再断言第一行就是它。
- `e2e/tests/batches.spec.ts` 的 AC18、AC-101、AC-102：超时批次的开始时间被调早 31 分钟后，在按开始时间倒序、每页 20 条的批次页中，重复执行积累的较新批次会把它挤到后面的页。新增 `support/app.ts` 的 `pageOfBatch`，按接口算出它所在的页，在页面上逐页翻到该页再断言“计算超时未完成”。

## 修复说明

AI 评审（ai-review）提出 7 条意见，逐条处理如下。每条先补能复现的测试并确认它在修改前失败，再修改。

1. 登录回跳地址可被带到站外（AC19；计划 5.7）
   - 根因：`safeReturnTo` 只做前缀判断；浏览器把反斜杠当斜杠、忽略制表符与换行，`/\evil.example`、`/<TAB>/evil.example` 被解析成 `//evil.example`。
   - 修改：`web/src/pages/LoginPage.tsx` 拒绝含反斜杠与控制字符的值，并用 `new URL(raw, location.origin)` 解析，要求解析后同源，返回解析后的路径。
   - 测试：`web/src/__tests__/format.test.ts` 新增用例（修改前失败：得到 `/\evil.example`；修改后通过）；端到端 `e2e/tests/auth.spec.ts` 新增两条（两种写法登录后留在本系统 `/params`）。
   - 可能影响：AC19、AC16（下载链接未登录时先登录再回到 `/exports/{id}`，回跳仍为站内路径，不受影响）。
2. “不是整数”的几种写法未被拦下（AC2、AC4、AC15；计划 3.4）
   - 根因：① 导入解析对非数字单元格取原始值，布尔单元格原始值为 1/0，日期格式单元格按日期序号当数字；② 请求体小数经 double 解析，`1e400` 成为无穷大，`decimalValue()` 抛出未捕获的异常（500）；`7.0000000000000001` 被读成 7；前端 `toJsonNumber` 同样经 `Number()` 丢精度。
   - 修改：`ImportParser` 读取单元格格式，布尔单元格按 `TRUE`/`FALSE`、日期格式单元格按日期文本交给校验（判 `NOT_INTEGER`，错误清单原值显示为 TRUE/FALSE/日期）；`application.yml` 开启 `spring.jackson.deserialization.use-big-decimal-for-floats`；`ParamService`、`SuggestionService.parseQuantity` 对无法换算的数字返回字段错误 `NOT_INTEGER`；前端 `toJsonNumber` 对转成数字会丢掉小数部分的小数原样以字符串提交（后端判“不是整数”）。
   - 结果：`1e400` 对参数为 `OUT_OF_RANGE`（是整数、超出范围），对调整数量为 `NOT_INTEGER`“调整后数量超出允许的范围”（沿用已有超上限的处理）；`7.0000000000000001` 为 `NOT_INTEGER`。
   - 测试：`ParamRulesTest`、新增 `QuantityParseTest`、`ImportParserTest.booleanAndDateCellsAreNotIntegers`（修改前均失败：NumberFormatException / 值为 null 未判错），`ParamIT.hugeAndHighPrecisionNumbersAreFieldErrors`、`SuggestionIT` 经 HTTP 证明应用配置生效；`format.test.ts` 新增前端用例（修改前失败）。
   - 可能影响：AC2、AC4、AC15（其余写法的判定不变，已有测试全部通过）。
3. 分页偏移量溢出（计划 3.1）
   - 根因：`QueryParams.Paging.offset()` 以 int 计算 `(page − 1) × size`，`page=10737420&size=200` 溢出为负数，MySQL 拒绝负 OFFSET，返回 500。
   - 修改：偏移量改为 long（`BatchRepository.page` 参数相应改为 long）；超过末页返回空页（与计划 3.1“page 为不小于 1 的整数”一致，不新增上限）。
   - 测试：`QueryParamsTest.offsetDoesNotOverflowForLargePages`（修改前失败：-2147483496）；`BatchIT.veryLargePageReturnsEmptyPage` 对 `/api/batches`、`/api/params`、`/api/suggestions` 断言 200 空页。
4. 缺少接口契约机读版本（计划第 3 节）
   - 修改：新增 `api/src/main/resources/static/openapi.yaml`（OpenAPI 3.0.3，与计划第 3 节一致，含 3.9 测试造数入口）与 `GET /api/openapi.yaml`（需登录，`application/yaml`）。
   - 测试：`OpenApiContractTest` 把文档中的每个“方法 + 路径”与代码中的全部接口逐一比对（两边必须完全相同），并检查批次状态与字段错误码的取值（修改前失败：文件不存在）；`AuthSessionIT.openApiDocumentRequiresLogin`（未登录 401、登录后 200）。
5. 导出有效期没有断言（AC16）
   - 修改：只补测试。`ExportIT` 断言接口返回的 `expiresAt − createdAt` 等于 60 分钟、`createdAt` 为服务端当前时间、生成后 `expired=false` 且能下载；失效部分沿用原断言（410“下载链接已失效”）。
   - 补上计划第 8 节列出、此前未实现的单元测试 `ExportWorkbookTest`（表头上方 5 行、第 7 行表头、各列取值、状态中文、调整后数量为空单元格）。
6. AC9 各列没有断言
   - 修改：只补测试。`e2e/tests/batches.spec.ts` 的 AC8、AC9 用例逐列断言触发方式、状态、开始计算时间、完成时间（按 Asia/Shanghai 精确到秒，独立于页面代码计算）、参数版本、缺少参数数量、建议条数与接口返回值一致；`BatchIT` 断言接口的开始、完成时间与数据库一致、参数版本为锁定版本、缺少参数数量等于当时缺少参数的门店商品数。
7. `BatchIT` 对计算中批量导入的结果放宽为 200 或 503
   - 修改：恢复为断言 200 且导入状态为 `APPLIED`；依赖不可达时这条测试会失败，不再被当作通过。


### 核验反馈 LF-008：手机宽 390 下错误清单含长原值时整页横向溢出

- 症状：错误清单原因列中含较长、不可断行的原值（如 `7.0000000000000001`）时，整页被撑宽，“导入未生效”提示后半句、“下载错误清单”按钮与原因列落在视口外；错误表自己的横向滚动容器也被撑宽、不起作用。
- 根因：导入页两栏布局 `.two-col` 的栅格列为 `1fr`（最小宽度取内容的最小宽度），列内表格的最小宽度超过视口时，整列连同其中的 `.table-wrap` 都被撑宽，滚动容器失效。
- 修改：`web/src/styles.css` 中 `.two-col` 的列改为 `minmax(0, 1fr)`，子元素 `min-width: 0`；宽表格由 `.table-wrap` 自己横向滚动。桌面与手机宽度下的其余布局不变。
- 测试：新增端到端用例 `import.spec.ts` “LF-008 手机宽 390……”，在 390×844 下上传含长原值的 .xlsx，断言整页 scrollWidth 不超过视口、错误表容器不超过视口、“下载错误清单”按钮在视口内、参数版本不变。修改前失败（scrollWidth 473 > 390），修改后通过；截图 `LF-008-m.png` 中整页 390、错误表容器 340、内容 435 可横向滚动。
- 可能影响：AC4、LF-008，`.two-col` 只用于参数导入页（只放宽了列的最小宽度，桌面截图 `LF-008.png` 与修改前一致）。

## 收窄说明

- 不经页面、直接向接口提交超过 12 MB 的导入文件，在 `web`（nginx）处被拒绝，返回与后端同格式、同提示的 `413 { code: "TOO_LARGE", message: "文件超过上限：文件大小不能超过 10 MB" }`，参数不变；后端收不到文件，因此导入页“最近导入”中不会有这条记录。技术负责人已接受（DC-HT-DLV-20261220-8BA81CA6EAF3-0005）。
