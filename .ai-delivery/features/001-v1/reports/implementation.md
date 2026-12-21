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
  - 第 11 步 端到端用例：`e2e/`（Playwright 1.65.1，`workers=1`）7 个用例文件、`run.sh`、`scripts/setup-test-env.sh`（经 `web` 对外地址建两个核验账号，可重复执行、只建不清）。
  - 第 12 步 `README.md` 补组成、配置与本地运行说明。
  - 截图与观感：按常见视口（桌面 1366×900、手机宽 390）截图，逐屏对照原型修改一轮（手机宽度下筛选行改为每项一行、批次下拉不再溢出、导入页改用中文“选择文件”按钮），结束前重新截图，见“截图清单”。
- 正在做：等待开发环境 MinIO 恢复，补跑依赖 MinIO 的验证（`ExportIT`、导入与导出端到端用例）并补 LF-008、LF-009、LF-018、LF-019 四张截图。
- 剩余：上一条；其余验收标准的实现与自测已完成。
- 关键决定：
  - 登录判定由一个运行在 Spring Session 之后的过滤器完成（读原始 Cookie 判断“带 Cookie 但会话不存在”），Spring Security 只负责 CSRF 与安全响应头（会话管理过滤器关闭）。
  - 页面日期时间用 `Intl.DateTimeFormat('zh-CN')`，固定按业务时区 Asia/Shanghai 显示（与批次号日期口径一致）。
  - 集成测试每个测试类在独立 JVM 中运行（failsafe `reuseForks=false`）：多个 Spring 上下文同时存活时会共用 RabbitMQ 队列与 PowerJob worker 端口，互相抢消息。
- 下一步：MinIO 可达后运行 `mvn -f api/pom.xml -Pintegration verify -Dit.test=ExportIT,ImportIT` 与 `npx playwright test tests/import.spec.ts tests/export.spec.ts tests/calculation.spec.ts -g AC12`（本地 `vite preview` 在 4173 端口代理到 8080），补齐上述四张截图。
- 已知环境情况：开发环境的 MinIO 实例在本次会话中反复不可达（TCP 连接超时约 134 秒，数分钟后又恢复）。`ImportIT` 在 MinIO 可达时三次全部通过；`ExportIT` 在 MinIO 可达的一次运行中已生成并下载到导出文件（当时失败在测试自身按行号定位表头的错误，已改为按内容定位），之后 MinIO 再未持续可达。应用已把 MinIO 连接超时限定为 10 秒，启动时的建桶检查改为后台进行，不阻塞启动。
- 自测结果（本会话最后一次）：静态检查与构建全部通过；单元测试 后端 38 个、前端 6 个全部通过；集成测试 29 个中 27 个通过，`ExportIT` 1 个与 `ImportIT` 4 个中的失败均为“对象存储写入失败（503）”；端到端用例（对本地 `vite preview` + `api`）不依赖 MinIO 的 20 个全部通过，其中 AC7 的“经 PowerJob 派发后出现定时批次”在开发环境也已跑通（PowerJob server 回连本 Pod 的 27777 成功）。

## 偏离计划的说明（非实质）

- 计划 5.7 写“由一个在 Spring Session 过滤器之前读取原始 Cookie 的过滤器实现”；实现放在 Spring Session 过滤器之后（同样读原始 Cookie，再看 Spring Session 是否找到会话），判定结果相同。
- `-Xlint:all` 去掉了 `processing`、`serial`、`classfile` 三类与本项目代码无关的告警（来自注解处理与第三方类文件），其余告警仍按错误处理。
- 参数缓存的 Redis 键在计划的 `invplan:params:v{N}` 后加上该版本的生成时刻（`invplan:params:v{N}:{毫秒}`）：数据库被重建或还原到较早状态后重新出现的同号版本，不会读到缓存里的旧内容（集成测试中 Flyway clean 后即出现过这种情况）。缓存仍按版本不可变、不需要失效。
- PowerJob 5.1.7 的 `/appInfo/save` 要求 `namespaceId`，计划 3.11 没写这一点：创建应用时取 `default_namespace`（没有时新建命名空间 `invplan`）。
- 测试入口 `session/expire` 的 `PURGED` 模式：在请求处理中直接删除会话会被 Spring Session 在响应提交时重新保存（报“Session was invalidated”），改为由最外层过滤器在 Spring Session 提交之后再从 Redis 删除；行为与计划 3.9 相同（会话从 Redis 消失，浏览器 Cookie 不动）。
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

尚缺：LF-008（导入错误）、LF-009（导入成功）、LF-018（导出弹框）、LF-019（下载链接已失效）——都需要 MinIO，等开发环境 MinIO 恢复后补拍。

## 改了哪个用例与理由

无（本交付此前没有端到端用例；本次新写的用例未被退回过）。

## 修复说明

无（本次是首次实现，不是修复核验、评审意见或缺陷）。

## 收窄说明

- 不经页面、直接向接口提交超过 12 MB 的导入文件，在 `web`（nginx）处被拒绝，返回与后端同格式、同提示的 `413 { code: "TOO_LARGE", message: "文件超过上限：文件大小不能超过 10 MB" }`，参数不变；后端收不到文件，因此导入页“最近导入”中不会有这条记录。技术负责人已接受（DC-HT-DLV-20261220-8BA81CA6EAF3-0005）。
