# 系统现状：门店库存计划系统

本文记录仓库代码中已有的事实，每条注明出处。分技术层和产品层。

路径缩写：`{be}` = `api/src/main/java/com/storeplanning/invplan`，`{web}` = `web/src`。出处中“文件#符号”指该文件中的类、方法或常量。

---

## 一、技术层

### 1.1 组成与模块

| 部分 | 内容 | 出处 |
|---|---|---|
| `api` | Spring Boot 后端（构件 `invplan-api`，打包为 `invplan-api.jar`）：REST 接口、登录会话、参数与版本、导入导出、计算批次、RabbitMQ 异步计算、内嵌 PowerJob worker | `api/pom.xml`；`{be}/InvplanApplication.java` |
| `web` | React 单页应用；镜像为 nginx（非 root，用户 101，端口 8080），把 `/api/` 同源转发给 `api`，`/healthz` 返回 `ok` | `web/package.json`；`web/Dockerfile`；`web/nginx/default.conf.template` |
| `e2e` | Playwright 端到端用例（串行、单 worker）与测试环境准备脚本 | `e2e/playwright.config.ts`；`e2e/run.sh`；`e2e/scripts/setup-test-env.sh` |
| `scripts/probes` | 五个依赖（mysql、redis、rabbitmq、minio、powerjob）的探测脚本 | `scripts/probes/*.sh`；`docs/dependencies.json` |
| `docs` | 部署声明 `deployment.json`、依赖声明 `dependencies.json` | `docs/deployment.json`；`docs/dependencies.json` |

后端按业务划分的包：

| 包 | 职责 | 出处 |
|---|---|---|
| `auth` | 登录、登出、当前用户、会话无操作过期判定、CSRF、会话 Cookie | `{be}/auth/*` |
| `admin` | 管理员预置计划员账号接口 | `{be}/admin/PlannerAdminController.java` |
| `reference` | 预置门店、商品、库存与需求预测；门店列表、门店商品计算输入查询 | `{be}/reference/*`；`api/src/main/java/db/migration/V2__SeedReferenceData.java` |
| `param` | 参数列表、写入修订与新版本（单条与导入共用 `ParamService#applyChanges`）、修改历史与“首次用上的批次”、参数版本（版本头、版本记录、按版本还原与统计）、校验规则 | `{be}/param/*` |
| `impact` | 影响预览：影响估算、单条与导入预览的生成、确认、取消与明细分页、“与计算的先后”、预览绑定会话、估算用测试开关 | `{be}/impact/*` |
| `paramimport` | 参数批量导入：解析、逐行校验、与现值比对、导入影响预览（重新查看影响、取消导入）、导入记录、错误清单与模板下载 | `{be}/paramimport/*` |
| `cache` | 按参数版本缓存全部参数（Redis） | `{be}/cache/ParamVersionCache.java` |
| `batch` | 计算批次：手动/定时触发、单批互斥、超时判定、批次列表 | `{be}/batch/*` |
| `calc` | 计算公式、计算请求消费者、计算结果消费者、测试用计算暂停开关 | `{be}/calc/*` |
| `messaging` | RabbitMQ 拓扑、消息体、发送 | `{be}/messaging/*` |
| `schedule` | PowerJob 应用与定时任务注册、内嵌 worker、定时处理器、定时规则读取（`ScheduleService`，计算批次页与“与计算的先后”共用） | `{be}/schedule/*` |
| `suggestion` | 补货建议查询、调整、确认、批量确认、调整记录、“参数已变，建议复核”标记与条数 | `{be}/suggestion/*` |
| `export` | 补货建议导出（.xlsx，可带复核筛选）与下载 | `{be}/export/*` |
| `storage` | MinIO 存取（桶不存在时创建） | `{be}/storage/ObjectStorage.java` |
| `testsupport` | 只在注入测试令牌时开放的造数入口 | `{be}/testsupport/*` |
| `common`、`config`、`contract` | 错误体与异常处理、查询参数校验、时间口径、按计划员登录名生效的测试开关（`PlannerTestSwitch`）、配置属性、时钟、Redis 连接、OpenAPI 文件 | `{be}/common/*`；`{be}/config/*`；`{be}/contract/OpenApiController.java` |

前端页面与组件：

| 位置 | 内容 | 出处 |
|---|---|---|
| 路由 | 数据路由 `createBrowserRouter`（一条 `path: '*'` 指向 `App`，以便导入页用 `useBlocker` 拦下站内跳转）；路由表在 `App` 中：`/login`；登录后布局下 `/params`、`/imports`、`/batches`、`/suggestions`、`/exports/:exportId`；其他路径跳转 `/params` | `{web}/main.tsx`；`{web}/App.tsx` |
| 影响预览组件 | 单条预览（要保存的修改、对补货建议的影响、明细表）、导入预览（统计、涉及的门店与商品、分页明细与筛选）、“与计算的先后”、常驻提示、复核标记 | `{web}/components/SingleImpactPreview.tsx`；`{web}/components/ImpactTable.tsx`；`{web}/components/ImportImpactPreview.tsx`；`{web}/components/EffectTiming.tsx`；`{web}/components/StickyNotice.tsx`；`{web}/components/ReviewMark.tsx` |
| 登录保护 | 布局组件用 `RequireAuth` 包住全部业务页面；接口返回 401 时带原路径跳转登录页，`SESSION_EXPIRED` 时带 `reason=expired` | `{web}/components/Layout.tsx`；`{web}/auth/AuthContext.tsx` |
| 接口调用 | 同源 `fetch`（`credentials: 'same-origin'`）；写请求带 `X-XSRF-TOKEN`；后台刷新带 `X-Background-Refresh: 1` | `{web}/api/client.ts` |
| 日期时间显示 | `Intl.DateTimeFormat('zh-CN')`，时区固定 `Asia/Shanghai`，格式 `YYYY-MM-DD HH:mm:ss` / `HH:mm` | `{web}/lib/format.ts` |
| 状态文字 | 批次：排队中、计算中、成功、失败、已跳过；建议：待确认、已调整、已确认；触发方式：定时 / 手动 · 人名；导入记录的两种未生效结果：“未确认，未生效”“已取消，未生效”；复核标记“参数已变，建议复核”；首次用上：“尚未被计算批次使用”“未被任何批次使用（已被后续修改替代）” | `{web}/lib/labels.ts` |

### 1.2 技术栈与版本

| 层 | 组件 | 版本 | 出处 |
|---|---|---|---|
| 后端 | Java | 21 | `api/pom.xml`（`java.version`） |
| 后端 | Spring Boot（web、validation、security、jdbc、data-redis、amqp、actuator） | 3.5.16 | `api/pom.xml`（parent） |
| 后端 | Spring Session Data Redis | 随 Spring Boot | `api/pom.xml` |
| 后端 | Flyway（core、mysql） | 随 Spring Boot | `api/pom.xml` |
| 后端 | MySQL Connector/J | 随 Spring Boot | `api/pom.xml` |
| 后端 | MinIO Java SDK | 8.5.17 | `api/pom.xml` |
| 后端 | fastexcel / fastexcel-reader（写读 .xlsx） | 0.20.4 | `api/pom.xml` |
| 后端 | Apache Commons CSV | 1.14.1 | `api/pom.xml` |
| 后端 | PowerJob worker、client | 5.1.7 | `api/pom.xml` |
| 后端镜像 | 构建 `mcr.microsoft.com/openjdk/jdk:21-ubuntu` + Maven 3.9.11；运行 `mcr.microsoft.com/openjdk/jdk:21-distroless`，用户 10001，`TZ=Asia/Shanghai`，暴露 8080、27777 | — | `api/Dockerfile` |
| 前端 | React / react-dom | 19.2.9 | `web/package.json` |
| 前端 | react-router | 7.18.8 | `web/package.json` |
| 前端 | Vite / @vitejs/plugin-react | 7.3.8 / 5.2.0 | `web/package.json` |
| 前端 | TypeScript | 5.9.3 | `web/package.json` |
| 前端 | ESLint / typescript-eslint | 9.39.5 / 8.46.4 | `web/package.json` |
| 前端测试 | Vitest + jsdom + Testing Library | 3.2.7 / 26.1.0 | `web/package.json` |
| 前端镜像 | 构建 `node:22-alpine`；运行 `nginxinc/nginx-unprivileged:1.27-alpine` | — | `web/Dockerfile` |
| 端到端 | @playwright/test；exceljs（读导出文件） | 1.65.1；4.4.0 | `e2e/package.json` |

前端没有第三方日期库与 UI 组件库，运行时依赖只有 react、react-dom、react-router（`web/package.json`）。

### 1.3 命令

| 用途 | 命令 | 出处 |
|---|---|---|
| 开发准备 | `npm ci --prefix web`；`npm ci --prefix e2e` | `.ai-delivery/features/001-v1/runtime/deployment.json` |
| 静态检查 | `npm --prefix web run lint`（`--max-warnings 0`）；`npm --prefix web run typecheck`；`npm --prefix e2e run typecheck`；`mvn -B -q -f api/pom.xml -Plint -DskipTests compile`（`-Xlint:all -Werror`） | 同上；`api/pom.xml`（profile `lint`） |
| 构建 | `mvn -B -q -f api/pom.xml -DskipTests package`；`npm --prefix web run build` | 同上 |
| 单元测试 | `mvn -B -f api/pom.xml test`（排除 `*IT.java`）；`npm --prefix web run test` | 同上；`api/pom.xml`（surefire） |
| 集成测试 | `mvn -B -f api/pom.xml -Pintegration verify`（failsafe 只跑 `*IT.java`，连接真实依赖；测试配置打开 Flyway clean，会清空并重建本项目的库） | 同上；`api/pom.xml`（profile `integration`）；`api/src/test/resources/application-integration.yml` |
| 端到端 | `bash e2e/run.sh`（需要 `AIDH_SERVICE_WEB_URL`、`AIDH_SECRET_E2E_PLANNER_A_PASSWORD`、`AIDH_SECRET_E2E_PLANNER_B_PASSWORD`、`AIDH_SECRET_TEST_SUPPORT_TOKEN`） | `e2e/run.sh` |
| 测试环境准备 | `bash e2e/scripts/setup-test-env.sh`：用管理员令牌经 web 地址建或更新账号 `e2e-planner-a`（测试计划员甲）、`e2e-planner-b`（测试计划员乙），可重复执行 | `e2e/scripts/setup-test-env.sh`；`docs/deployment.json`（`testEnvironmentSetupCommands`） |
| 本地运行 | 后端 `java -jar api/target/invplan-api.jar`（8080）；前端 `npm --prefix web run dev`（5173，`/api` 转发到 `localhost:8080`） | `README.md`；`web/vite.config.ts` |

### 1.4 依赖与配置

外部依赖（应用只从注入的环境变量读取连接信息，仓库中没有连接串与密钥）：

| 依赖 | 用途 | 应用读取的变量 | 平台容器（开发、测试） | 出处 |
|---|---|---|---|---|
| MySQL 8.0+ | 全部业务数据；表结构由 Flyway 在启动时建立 | `AIDH_DEP_MYSQL_ADDRESS`、`_DATABASE`、`_USERNAME`、`_PASSWORD` | `mysql:8.4`，库 `inventory_planning` | `api/src/main/resources/application.yml`（`spring.datasource`）；`docs/dependencies.json` |
| Redis 6.2+ | 参数版本缓存、登录会话（Spring Session，命名空间 `invplan:session`）、测试用开关（计算暂停与被暂停的批次号、按计划员的定时规则不可读、估算失败、视为没有成功批次）；所有键以 `invplan:` 开头 | `AIDH_DEP_REDIS_ADDRESS`、`_PASSWORD` | `redis:7.4`，以 `requirepass` 启用口令 | `{be}/config/RedisConfig.java`；`application.yml`（`spring.session`）；`docs/dependencies.json` |
| RabbitMQ | 计算请求与计算结果的异步传递 | `AIDH_DEP_RABBITMQ_ADDRESS`、`_VHOST`、`_USERNAME`、`_PASSWORD` | `rabbitmq:4.1` | `application.yml`（`spring.rabbitmq`）；`docs/dependencies.json` |
| MinIO | 导入原始文件（`imports/年/月/UUID/文件名`；“重新查看影响”时读回同一文件）与导出文件（`exports/UUID.xlsx`）；桶不存在时启动后台线程创建，失败时首次使用再试 | `AIDH_DEP_MINIO_ADDRESS`、`_BUCKET`、`_ACCESS_KEY`、`_SECRET_KEY` | `bitnamilegacy/minio:2025.7.23`，桶 `inventory-planning` | `{be}/storage/ObjectStorage.java`；`{be}/paramimport/ImportService.java#importFile`、`#rePreview`；`{be}/export/ExportService.java#create`；`docs/dependencies.json` |
| PowerJob server 5.x | 每天定时触发计算；应用启动后经 OpenAPI 注册应用 `inventory-planning`（不存在时用管理员账号创建）、按名称创建或更新任务 `daily-inventory-plan`，并启动内嵌 worker（HTTP 协议，端口 27777，内存存储） | `AIDH_DEP_POWERJOB_ADDRESS`、`_ADMIN_USERNAME`、`_ADMIN_PASSWORD` | `powerjob/powerjob-server:v5.1.7`，核心库为内置 H2 文件库，时区 `Asia/Shanghai` | `{be}/schedule/PowerJobRegistrar.java`；`{be}/schedule/PowerJobAdminApi.java`；`application.yml`（`invplan.powerjob`）；`docs/dependencies.json` |

依赖声明中 powerjob 还有接入字段 `TRANSPORT_ADDRESS`，只由探测脚本使用，应用代码与 `application.yml` 不读取它；worker 的 server 地址取 `AIDH_DEP_POWERJOB_ADDRESS`（`scripts/probes/powerjob.sh`；`{be}/schedule/PowerJobRegistrar.java#startWorker`）。

应用机密与配置：

| 变量 | 作用 | 缺省 | 出处 |
|---|---|---|---|
| `AIDH_SECRET_ADMIN_API_TOKEN` | 管理员预置账号接口的 Bearer 令牌；少于 32 个字符或未提供时该接口返回 404 | 无 | `{be}/admin/PlannerAdminController.java`（`MIN_TOKEN_LENGTH`）；`application.yml` |
| `AIDH_SECRET_POWERJOB_APP_PASSWORD` | PowerJob 应用 `inventory-planning` 的口令 | 无 | `application.yml`（`invplan.powerjob.app-password`） |
| `AIDH_SECRET_TEST_SUPPORT_TOKEN` | 测试造数入口令牌；未提供时 `/api/test-support/**` 返回 404，计算暂停开关不生效（依赖声明中为 `testOnly`） | 无 | `{be}/config/AppProperties.java#testSupportEnabled`；`{be}/testsupport/TestSupportController.java`；`docs/dependencies.json` |
| `AIDH_CONFIG_CALC_SCHEDULE_CRON` | 定时任务的 PowerJob CRON 表达式（按 PowerJob server 时区解释） | `0 0 2 * * ?` | `application.yml`（`invplan.powerjob.cron`） |
| `AIDH_CONFIG_APP_TIMEZONE` | 业务时区：批次号日期、计算日期、接口时间输出 | `Asia/Shanghai` | `application.yml`（`invplan.timezone`）；`{be}/config/AppProperties.java#zone`；`{be}/common/Times.java` |
| `AIDH_SERVICE_API_URL` | web 镜像中 nginx 转发 `/api/` 的上游地址（去掉末尾斜杠） | 必填 | `web/nginx/start.sh` |

`application.yml` 中固定的其他配置：

| 配置 | 值 | 出处 |
|---|---|---|
| 计算超时 | `invplan.calc-timeout-minutes: 30` | `application.yml` |
| 无操作过期 | `invplan.session-idle-minutes: 120`；Spring Session 保留 `125m` | `application.yml` |
| 下载链接有效期 | `invplan.export-ttl-minutes: 60` | `application.yml` |
| 上传上限 | multipart 单文件与请求 12 MB；Tomcat `max-swallow-size: 13MB`；nginx `client_max_body_size 12m` | `application.yml`；`web/nginx/default.conf.template` |
| RabbitMQ 消费 | 手动确认、并发 1、prefetch 1、拒绝不重回队列 | `application.yml`（`spring.rabbitmq.listener.simple`） |
| 数据库连接 | `connectionTimeZone=UTC`，Hikari 最大 12 | `application.yml` |
| JSON | 请求体小数按 BigDecimal 读取；日期不输出为时间戳 | `application.yml`（`spring.jackson`） |
| 健康检查 | 只暴露 `/actuator/health`，不显示明细 | `application.yml`（`management`） |
| 日志 | 控制台结构化日志（logstash 格式）；`tech.powerjob` 为 WARN | `application.yml`（`logging`） |
| 服务端口 | 8080；PowerJob worker 27777 | `application.yml`（`server.port`、`invplan.powerjob.worker-port`） |

部署声明：`web`（端口 8080，健康检查 `/healthz`，对外暴露）与 `api`（端口 8080，`additionalPorts` 27777 供 PowerJob server 回连，健康检查 `/actuator/health`，不对外）；测试身份 `E2E_PLANNER_A_PASSWORD`、`E2E_PLANNER_B_PASSWORD`、`TEST_SUPPORT_TOKEN`；错误日志规则为 api 的 `level=ERROR` 与 nginx 的 `[emerg|alert|crit|error]`（`docs/deployment.json`）。

### 1.5 接口

全部接口在 `/api/` 下，契约文件 `api/src/main/resources/static/openapi.yaml`，由 `GET /api/openapi.yaml` 提供（`{be}/contract/OpenApiController.java`），与代码的一致性由 `OpenApiContractTest` 检查（`api/src/test/java/com/storeplanning/invplan/contract/OpenApiContractTest.java`）。

通用规则：

| 规则 | 内容 | 出处 |
|---|---|---|
| 登录要求 | `/api/` 下除 `/api/auth/login`、`/api/auth/csrf`、`/api/admin/**`、`/api/test-support/**` 外都要求登录；没有会话 Cookie 返回 401 `UNAUTHENTICATED`，带 Cookie 但会话不存在或已超过 120 分钟无操作返回 401 `SESSION_EXPIRED` 并清除 Cookie | `{be}/auth/SessionAuthFilter.java#requiresLogin`、`#doFilterInternal`；`{be}/auth/SessionActivity.java` |
| 无操作计时 | 每个已登录请求刷新最后操作时间；带 `X-Background-Refresh: 1` 的请求不刷新 | `{be}/auth/SessionAuthFilter.java`；`{be}/auth/SessionKeys.java` |
| 会话 Cookie | 名称 `SESSION`，Path `/`，HttpOnly，SameSite=Lax | `{be}/auth/SessionCookieConfig.java` |
| CSRF | Cookie 方式（`XSRF-TOKEN`，前端读出后放入 `X-XSRF-TOKEN`）；`/api/admin/**`、`/api/test-support/**` 不检查；拒绝时 403 `CSRF_REJECTED` | `{be}/auth/SecurityConfig.java`；`{web}/api/client.ts` |
| 查询参数 | 每个接口用 `@AllowedQuery` 声明可接受的参数名；未声明的参数名、同一参数出现多次、空值、类型或范围不对一律 400 `INVALID_QUERY_PARAM`，错误体 `param` 给出参数名、`message` 给出原因，不回显原值；分页 `page` ≥ 1（缺省 1），`size` 1～200（缺省 50） | `{be}/common/AllowedQuery.java`；`{be}/common/QueryParamInterceptor.java`；`{be}/common/QueryParams.java` |
| 错误体 | `{code, message, param?, fieldErrors?[{field, code, message}], …}`；依赖不可用 503 `DEPENDENCY_UNAVAILABLE`；未处理异常 500 `INTERNAL_ERROR`；请求体不可读 400 `VALIDATION_FAILED`；上传超限 413 `TOO_LARGE` | `{be}/common/ErrorBody.java`；`{be}/common/GlobalExceptionHandler.java` |
| 时间 | 库内 `DATETIME(3)` 存 UTC，值由应用写入；接口输出业务时区带偏移的 ISO-8601（`yyyy-MM-dd'T'HH:mm:ssXXX`） | `{be}/common/Times.java`；`V1__schema.sql` 开头注释；`{be}/config/ClockConfig.java` |

业务接口（除特别注明外都要求登录）：

| 方法与路径 | 查询参数 | 作用 | 出处 |
|---|---|---|---|
| `GET /api/auth/csrf` | — | 下发 CSRF Cookie，204；不要求登录 | `{be}/auth/AuthController.java` |
| `POST /api/auth/login` | — | 请求体 `{loginName, password}`；空值 400 `CREDENTIALS_REQUIRED`；账号不存在或口令错误同为 401 `INVALID_CREDENTIALS`（账号不存在时也做一次 BCrypt 比较）；成功后换新会话；不要求登录 | `{be}/auth/AuthController.java#login` |
| `POST /api/auth/logout` | — | 作废会话，204 | `{be}/auth/AuthController.java` |
| `GET /api/auth/me` | — | 登录名、显示名、角色 `PLANNER`、当前参数版本号 | `{be}/auth/AuthController.java` |
| `PUT /api/admin/planners/{loginName}` | — | 管理员建或更新计划员账号（Bearer 管理员令牌，常量时间比较）；登录名 `^[a-z0-9][a-z0-9._-]{2,31}$`，显示名 1～32 字，口令 8～128 字，口令以 BCrypt 存储；不要求登录、不检查 CSRF | `{be}/admin/PlannerAdminController.java`；`{be}/auth/TokenCompare.java` |
| `GET /api/stores` | — | 门店列表（按编码） | `{be}/reference/ReferenceController.java` |
| `GET /api/store-products/{storeCode}/{productCode}/inputs` | `from`（必填，YYYY-MM-DD）、`days`（必填，1～60） | 当前库存与该区间的预置需求预测 | `{be}/reference/ReferenceController.java` |
| `GET /api/params/summary` | — | 当前参数版本信息与总数、已设参数数、缺少参数数 | `{be}/param/ParamController.java` |
| `GET /api/params` | `storeCode`（须为已有门店）、`keyword`（商品编码或名称，≤64）、`paramStatus`（`ALL`/`CONFIGURED`/`MISSING`）、`page`、`size` | 全部门店商品分页，按门店编码、商品编码升序，缺少参数的 `missing=true` | `{be}/param/ParamController.java#list`；`{be}/param/ParamRepository.java#list` |
| `POST /api/params/{storeCode}/{productCode}/impact-preview` | — | 请求体三项参数；校验同单条规则（不合规 400 并逐字段给出原因）；三项都与现值相同时返回 `changed=false`、不生成预览；否则生成单条影响预览，返回 `{changed, currentVersion, item, preview}`（`preview` 含 `previewId`、`baseVersion`、影响明细 `item`、对比批次 `compareBatch`、`impact{changedCount, newlyIncludedCount}`、`timing`），不保存；估算失败 503 `IMPACT_ESTIMATE_FAILED`。没有直接保存参数的接口 | `{be}/param/ParamController.java#preview`；`{be}/impact/PreviewService.java#previewSingle` |
| `POST /api/param-previews/{previewId}/confirmation` | — | 确认预览并写入参数，返回 `{previewId, kind, versionBefore, versionAfter, revisionCount, item, importRecord, timing, duplicate}`；已确认过的再确认返回首次结果并标 `duplicate=true`；打开预览时的版本已不是当前版本 409 `PARAM_VERSION_CHANGED`（带 `previewVersion`、`currentVersion`）；已取消 409 `PREVIEW_CANCELLED`；已被替代 409 `PREVIEW_SUPERSEDED`；不存在、编号格式不对、不是本人本会话的预览 404 `PREVIEW_NOT_FOUND` | `{be}/impact/PreviewController.java`；`{be}/impact/PreviewService.java#confirm` |
| `POST /api/param-previews/{previewId}/cancellation` | — | 取消待确认的预览（导入预览同时把导入记录改为已取消），返回 `{previewId, status, currentVersion}`；已确认的 409 `PREVIEW_CONFIRMED` | `{be}/impact/PreviewService.java#cancel` |
| `GET /api/param-previews/{previewId}/items` | `storeCode`（须为已有门店）、`changedOnly`（`true`/`false`）、`page`、`size` | 预览明细分页，按门店编码、商品编码升序；只限本人本会话的预览 | `{be}/impact/PreviewController.java#items`；`{be}/impact/PreviewRepository.java#page` |
| `GET /api/params/{storeCode}/{productCode}/history` | — | 该门店商品的修改历史（只含单条保存与导入，按时间倒序），每条带 `firstUse{kind: USED/NOT_YET_USED/SUPERSEDED, batchNo, batchStatus}` | `{be}/param/ParamRepository.java#history`；`{be}/param/FirstUseResolver.java` |
| `POST /api/param-imports` | — | multipart 字段 `file`，上传并校验；结果 `status` 为 `REJECTED`、`NO_CHANGE` 或 `PENDING_CONFIRM`（校验通过且有改动，参数未生效，带导入影响预览 `preview`；估算失败时 `preview` 为空、`estimateFailed=true`） | `{be}/paramimport/ImportController.java`；`{be}/paramimport/ImportService.java#importFile`；`{be}/paramimport/ImportResult.java` |
| `POST /api/param-imports/{importId}/impact-preview` | — | 重新查看影响 / 估算失败后重试：读回同一已上传文件，按最新参数重新解析、校验、比对与估算，此前未确认的预览置为已替代；只限本人、状态为未确认的导入（否则 404 `IMPORT_NOT_FOUND` / 409 `IMPORT_NOT_PENDING`） | `{be}/paramimport/ImportService.java#rePreview` |
| `POST /api/param-imports/{importId}/cancellation` | — | 取消本人未确认的导入，结果改为“已取消”；已取消的再取消照常返回；其他状态 409 `IMPORT_NOT_PENDING` | `{be}/paramimport/ImportService.java#cancel` |
| `GET /api/param-imports` | `limit`（1～50，缺省 10） | 最近导入记录，按导入时间倒序 | `{be}/paramimport/ImportRepository.java#recent` |
| `GET /api/param-imports/{id}/errors.xlsx` | — | 下载错误清单（行号、列、原因、原值）；没有行级错误时 409 `NO_ERRORS` | `{be}/paramimport/ImportController.java`；`{be}/paramimport/ImportFiles.java#errorsXlsx` |
| `GET /api/param-imports/templates/{format}` | — | 下载模板，`xlsx` 或 `csv`（UTF-8 带 BOM） | `{be}/paramimport/ImportController.java`；`{be}/paramimport/ImportFiles.java` |
| `GET /api/batches` | `page`、`size` | 批次分页（按开始时间倒序）及当前排队或计算中的批次 `active` | `{be}/batch/BatchController.java`；`{be}/batch/BatchRepository.java#page` |
| `GET /api/batches/trigger-preview` | — | 将使用的参数版本、参与数、缺少参数数、当前活动批次 | `{be}/batch/BatchController.java#preview` |
| `POST /api/batches` | — | 手动触发计算，201；已有排队或计算中的批次时 409 `BATCH_IN_PROGRESS`（`activeBatchNo`） | `{be}/batch/BatchService.java#triggerManual` |
| `GET /api/batches/successful` | — | 全部成功批次（倒序），首个标 `latest` | `{be}/batch/BatchController.java#successful` |
| `GET /api/schedule` | — | 从 PowerJob 读出任务的 CRON、是否启用、下一次触发时间与“每天 HH:mm 自动计算”；读不到时 `registered=false`、说明“定时规则暂时无法读取” | `{be}/schedule/ScheduleController.java`；`{be}/schedule/ScheduleService.java#read` |
| `GET /api/suggestions/overview` | `batchNo`（可选，须为成功批次） | 批次概要与各状态条数、是否可编辑（是否最近成功批次）、复核标记条数 `reviewCount`（只对最近成功批次有值）；缺省取最近成功批次 | `{be}/suggestion/SuggestionController.java#overview` |
| `GET /api/suggestions` | `batchNo`（必填，须为成功批次）、`storeCode`、`keyword`、`status`（`PENDING`/`ADJUSTED`/`CONFIRMED`）、`reviewNeeded`（`true`/`false`；较早批次为 `true` 时 400）、`page`、`size` | 建议分页，按门店编码、商品编码升序；最近成功批次中带复核标记的建议附 `review{batchParamVersion, latestChange, currentSameAsBatch}` | `{be}/suggestion/SuggestionController.java#list`；`{be}/suggestion/SuggestionRepository.java#withReview` |
| `PUT /api/suggestions/{id}/adjustment` | — | 请求体 `{quantity}`，调整数量 | `{be}/suggestion/SuggestionService.java#adjust` |
| `POST /api/suggestions/{id}/confirmation` | — | 确认一条 | `{be}/suggestion/SuggestionService.java#confirm` |
| `POST /api/suggestions/confirmations` | — | 请求体 `{ids:[…]}`，批量确认，返回 `{confirmedCount, alreadyConfirmedCount}` | `{be}/suggestion/SuggestionService.java#confirmMany` |
| `GET /api/suggestions/{id}/adjustments` | — | 调整记录（倒序）及确认人、确认时间 | `{be}/suggestion/SuggestionController.java#adjustments` |
| `POST /api/exports` | — | 请求体 `{batchNo, storeCode?, keyword?, status?, reviewNeeded?}`（`reviewNeeded` 须为 JSON 布尔，只能用于最近成功批次，否则 400 并指明字段），生成导出文件，201，返回 `exportId`、文件名、行数、筛选条件文字、`expiresAt`、`downloadPath`（`/exports/{exportId}`） | `{be}/export/ExportService.java#create` |
| `GET /api/exports/{exportId}` | — | 下载链接信息与是否已失效；不存在 404 `EXPORT_NOT_FOUND` | `{be}/export/ExportService.java#info` |
| `GET /api/exports/{exportId}/file` | — | 下载 .xlsx；已失效 410 `EXPORT_EXPIRED` | `{be}/export/ExportService.java#file` |
| `GET /api/openapi.yaml` | — | 接口契约文件 | `{be}/contract/OpenApiController.java` |

文件下载响应带 `Content-Disposition: attachment`（UTF-8 文件名）与 `Cache-Control: no-store`（`{be}/paramimport/ImportController.java#file`）。

### 1.6 数据模型

表结构在 `api/src/main/resources/db/migration/V1__schema.sql` 与 `V3__param_impact.sql`（影响预览两张表；导入结果的 `PENDING_CONFIRM`、`CANCELLED` 两个取值），预置数据由 Java 迁移 `api/src/main/java/db/migration/V2__SeedReferenceData.java` 写入；字符集 utf8mb4、排序规则 `utf8mb4_bin`。

| 表 | 内容 | 关键约束 |
|---|---|---|
| `planner` | 计划员账号：登录名、显示名、BCrypt 口令 | 登录名唯一 |
| `store`、`product` | 门店、商品（编码、名称） | 主键为编码 |
| `store_product` | 门店商品与当前库存 | 外键到门店、商品；库存 ≥ 0 |
| `demand_forecast` | 门店商品逐日需求预测 | 主键（门店、商品、日期）；数量 ≥ 0 |
| `param_head` | 单行版本头，`current_version` 为当前参数版本号；写参数时加行锁 | 主键 `id=1` |
| `param_version` | 每个参数版本：时间、生成人、来源（`SEED`/`SINGLE`/`IMPORT`/`TEST_RESET`）、导入编号、来源摘要 | 主键版本号 |
| `param_current` | 每个门店商品的现行参数（安全库存天数、补货周期、最小起订量）、最后版本号、修改人、修改时间；没有行即“缺少参数” | 外键到 `store_product` |
| `param_revision` | 参数修订：所属版本、改后值、改前值、修改人、时间、来源、导入文件名与行号；改后值为空表示恢复为缺少参数（只由测试入口产生） | 索引（门店、商品、版本）、（版本） |
| `param_import` | 导入记录：文件名、对象键、导入人、时间、结果（`APPLIED`/`NO_CHANGE`/`REJECTED`/`PENDING_CONFIRM` 未确认/`CANCELLED` 已取消）、拒绝代码、行数与错误数、新建/修改/相同条数、比对时的版本与生效后的版本 | 索引导入时间 |
| `param_preview` | 影响预览：UUID、类型（`SINGLE`/`IMPORT`）、状态（`PENDING`/`CONFIRMED`/`CANCELLED`/`SUPERSEDED`）、计划员与显示名、会话标识的 SHA-256 摘要、打开预览时的参数版本、导入编号（导入预览）、门店商品（单条预览）、对比批次、创建与决定时间、确认后的版本、确认结果 JSON | 外键到导入记录、批次；索引（导入）、（计划员、创建时间） |
| `param_preview_item` | 预览明细：门店商品、导入行号、改前与改后参数、是否在对比批次中、该批所用参数、该批记下的当前库存、建议库存与建议补货量的改前改后、数量是否变化、该批建议状态 | 主键（预览、门店、商品）；外键到预览 |
| `param_import_error` | 导入的行级错误：行号、门店、商品、列、原因、原值 | 外键到导入记录 |
| `calc_trigger_lock` | 单行触发锁（预置 `id=1`），手动与定时触发互斥 | — |
| `calc_batch` | 批次：批次号、触发方式（`SCHEDULED`/`MANUAL`）、触发人、PowerJob 实例编号、状态（`QUEUED`/`RUNNING`/`SUCCEEDED`/`FAILED`/`SKIPPED`）、开始与完成时间、计算日期、参数版本、缺少参数数、参与数、建议数、失败代码（`TIMEOUT`/`CALC_ERROR`）、跳过时的活动批次号 | 批次号唯一；PowerJob 实例编号唯一；生成列 `active_slot`（排队或计算中为 1）唯一，数据库层面保证最多一批活动 |
| `suggestion` | 补货建议：批次、门店商品、当前库存、预测区间与合计、日均预测需求（4 位小数）、所用三项参数、建议库存、建议补货量、是否按最小起订量取值、调整后数量、状态（`PENDING`/`ADJUSTED`/`CONFIRMED`）、确认数量、确认人与时间 | 唯一（批次、门店、商品）；外键到批次 |
| `suggestion_adjustment` | 调整记录：改前、改后数量、调整人、时间 | 外键到建议 |
| `export_file` | 导出记录：UUID、批次、筛选条件、行数、文件名、对象键、导出人、创建与失效时间 | 外键到批次 |

参数版本的还原：版本 N 的参数 = 每个门店商品取 `version_no ≤ N` 的最新修订（`{be}/param/ParamVersionService.java#loadVersion`）；参数页统计、触发确认框与批次创建都用同一统计（`#countFor`）。

### 1.7 计算、消息与调度

| 环节 | 实现 | 出处 |
|---|---|---|
| 触发互斥 | 手动与定时触发都在事务内锁 `calc_trigger_lock`，先把超时批次判为失败，再查活动批次；`active_slot` 唯一索引兜底并发 | `{be}/batch/BatchService.java#triggerManual`、`#triggerScheduled`；`V1__schema.sql`（`calc_batch`） |
| 锁定参数版本 | 建批次时对版本头加共享锁读当前版本号，与参数写入（版本头写锁）互斥；版本号、缺少参数数、参与数写入批次 | `{be}/batch/BatchService.java#create`；`{be}/param/ParamVersionService.java#lockShared` |
| 批次号 | 业务日期 `YYYYMMDD-NN`，当天顺序递增（超过 99 用三位）；已跳过的定时记录也占一个批次号 | `{be}/batch/BatchRepository.java#nextBatchNo` |
| 消息拓扑 | direct 交换机 `invplan.calc`，队列 `invplan.calc.request`（键 `request`）、`invplan.calc.result`（键 `result`），死信交换机 `invplan.calc.dlx` 与队列 `invplan.calc.request.dlq`、`invplan.calc.result.dlq`，全部持久化；消息为持久化 JSON，messageId 为 `request-批次号` / `result-批次号` | `{be}/messaging/RabbitTopology.java`；`{be}/messaging/CalcPublisher.java`；`{be}/messaging/CalcMessages.java` |
| 请求发送失败 | 批次立即置为失败（`CALC_ERROR`），接口返回 503 | `{be}/batch/BatchService.java#dispatch` |
| 计算消费者 | 只在批次为排队中时改为计算中；按锁定版本取参数（先读 Redis 缓存），读当前库存和自计算日期起 30 天的预测，算出全部建议作为结果消息发出；计算出错发失败结果，发不出则直接置失败 | `{be}/calc/CalcRequestConsumer.java`；`{be}/calc/CalcService.java#compute` |
| 结果消费者 | 锁批次行，只在“计算中”时写入：超过 30 分钟判为超时失败；失败结果置失败；成功则插入全部建议并置成功。重复送达、迟到的结果不写入；唯一键冲突按重复忽略；无法解析或写入失败的结果进死信队列 | `{be}/calc/CalcResultConsumer.java#onResult`、`#handle` |
| 超时判定 | 每 30 秒把开始超过 30 分钟仍排队或计算中的批次判为失败（`TIMEOUT`）；触发时也先判一次 | `{be}/batch/BatchService.java#sweepTimeouts`；`{be}/batch/BatchRepository.java#failTimedOut` |
| 参数缓存 | Redis 键 `invplan:params:v{版本号}:{版本生成时刻毫秒}`，值为该版本全部参数，30 天过期；读写失败时退回数据库还原 | `{be}/cache/ParamVersionCache.java` |
| 影响估算 | 对比批次为最近成功批次；“改前”取该批建议，“改后”用该批记下的当前库存（该批没有这个门店商品时用现在的当前库存）、该批计算日期起“新补货周期”天的需求预测，调用与真实计算相同的 `Calculator#calculate`；缺少预测或库存、或其他异常时估算失败；只读 | `{be}/impact/ImpactEstimator.java#estimate`、`#compute` |
| 预览与确认的并发 | 生成预览只写 `param_preview`/`param_preview_item`；确认在读已提交事务内先加版本头写锁，再锁导入记录（导入预览）与预览行，比较打开预览时的版本与当前版本，相同才把预览中保存的改动经 `ParamService#applyChanges` 写入；读 PowerJob 定时规则一律在开启事务前完成 | `{be}/impact/PreviewService.java#confirm`、`#readCommitted`；`{be}/paramimport/ImportService.java#afterValidation` |
| 与计算的先后 | 预览与确认结果带 `timing{currentVersion, nextVersion, activeBatch{batchNo, status, paramVersionNo}, schedule{available, nextTriggerAt, description}}`；活动批次在事务内读取；定时规则已注册、已启用且有下一次触发时间才算可用 | `{be}/impact/EffectTimingService.java`；`{be}/impact/EffectTiming.java`；`{be}/schedule/ScheduleService.java` |
| 首次用上的批次 | 由修订版本与非跳过批次的锁定版本推出，不另存：版本 v 的修订，取锁定版本 ≥ v 且小于该门店商品下一次修订版本（任何来源，含测试恢复）的批次中 id 最小的一个；没有时，有下一次修订为“已被替代”，否则“尚未使用” | `{be}/param/FirstUseResolver.java`；`{be}/param/ParamRepository.java#history` |
| 复核标记 | 只对最近成功批次：建议已确认，且该门店商品有版本号大于该批锁定版本的单条或导入修订；说明取其中版本号最大的一条，并比较现值与该批所用参数是否相同 | `{be}/suggestion/SuggestionRepository.java`（`REVIEW_CONDITION`、`#reviewCount`、`#withReview`） |
| 需求预测补齐 | 启动时与每次计算前，为全部门店商品补齐自当天（或计算日期）起 60 天内缺少的日期，已有的不改写 | `{be}/reference/ForecastSeeder.java` |
| 定时调度 | 启动后后台线程向 PowerJob 注册（失败每 30 秒重试，连续 10 分钟失败记一次 ERROR，不影响健康检查）；任务为 CRON、单机执行、最多 1 个实例、不重试，处理器 `ScheduledCalcProcessor`；同一 PowerJob 实例重复派发只产生一条批次记录 | `{be}/schedule/PowerJobRegistrar.java`；`{be}/schedule/ScheduledCalcProcessor.java`；`{be}/batch/BatchService.java#triggerScheduled` |

### 1.8 约定

| 约定 | 内容 | 出处 |
|---|---|---|
| 查询参数 | 未识别的参数名在本服务所有接口一律拒绝（400，指明参数名），不静默忽略 | `{be}/common/QueryParamInterceptor.java` |
| 时间 | 不使用数据库时间函数与列默认值，时间由应用按注入的 `Clock`（UTC）写入；由单元测试检查 | `V1__schema.sql` 注释；`{be}/config/ClockConfig.java`；`api/src/test/java/com/storeplanning/invplan/common/NoDatabaseTimeFunctionsTest.java` |
| 前端日期显示 | 只用 `Intl.DateTimeFormat`，不引入日期库 | `{web}/lib/format.ts`；`web/package.json` |
| 校验规则共用 | 单条保存与导入共用 `ParamRules`；调整数量按 BigDecimal 判定整数 | `{be}/param/ParamRules.java`；`{be}/suggestion/SuggestionService.java#parseQuantity` |
| 日志 | 不记录口令、令牌与客户内容；异常只记类名（含影响估算失败）；预览、确认、取消只记条数与版本号；由集成测试检查日志中无机密 | `{be}/schedule/PowerJobAdminApi.java` 注释；`{be}/common/GlobalExceptionHandler.java`；`{be}/impact/PreviewService.java#tryEstimate`；`api/src/test/java/com/storeplanning/invplan/it/LogSecretsIT.java` |
| 预览绑定会话 | 预览只保存会话标识的 SHA-256 摘要，不保存会话标识本身；确认、取消、看明细都要求同一计划员、同一会话 | `{be}/impact/SessionKey.java`；`{be}/impact/PreviewService.java#owned` |
| 网络调用不在事务内 | 读 PowerJob 定时规则、读回 MinIO 中的导入文件都在开启数据库事务之前 | `{be}/schedule/ScheduleService.java` 类注释；`{be}/impact/PreviewService.java`；`{be}/paramimport/ImportService.java#rePreview` |
| 导出脱敏 | 导出列中没有手机号、邮箱，代码中没有脱敏函数 | `{be}/export/ExportWorkbook.java`（`HEADER` 与类注释） |
| Redis 键 | 全部以 `invplan:` 开头，不执行 FLUSHDB/FLUSHALL | `{be}/cache/ParamVersionCache.java`；`{be}/calc/CalcHold.java`；`application.yml`；`docs/dependencies.json` |

### 1.9 只供测试的入口与开关

全部入口在 `/api/test-support/` 下，要求请求头 `X-Test-Support-Token` 等于注入的 `AIDH_SECRET_TEST_SUPPORT_TOKEN`（不对返回 403 `TEST_SUPPORT_TOKEN_INVALID`）；没有注入该值时一律 404。不要求登录、不检查 CSRF（`{be}/testsupport/TestSupportController.java#guard`；`{be}/auth/SecurityConfig.java`）。

| 入口 | 作用 | 出处 |
|---|---|---|
| `POST /api/test-support/scheduled-trigger` | 经 PowerJob 立即运行一次定时任务，返回 PowerJob 实例编号（202） | `TestSupportController#scheduledTrigger`；`{be}/schedule/PowerJobRegistrar.java#runNow` |
| `PUT /api/test-support/calc-hold` | `{held: true/false}` 设置或解除计算暂停开关（Redis 键 `invplan:test:calc-hold`，最长 35 分钟）；开关存在时计算消费者停在“计算中”等待，等待中的批次号登记在 `invplan:test:calc-held-batches` | `TestSupportController#calcHold`；`{be}/calc/CalcHold.java` |
| `GET /api/test-support/calc-hold` | 返回 `{held, heldBatchNos}`：开关状态与正被它挡住的批次号 | `TestSupportController#calcHoldState`；`{be}/calc/CalcHold.java#heldBatchNos` |
| `PUT /api/test-support/schedule-unavailable` | `{loginName, unavailable}`：对该计划员读定时规则一律视为读不到（Redis 键 `invplan:test:schedule-unavailable:{登录名}`） | `TestSupportController#scheduleUnavailable`；`{be}/schedule/ScheduleService.java#read` |
| `PUT /api/test-support/impact-estimate-failure` | `{loginName, failing}`：该计划员的影响估算一律失败（键 `invplan:test:impact-estimate-failure:{登录名}`） | `TestSupportController#impactEstimateFailure`；`{be}/impact/EstimateTestSwitches.java` |
| `PUT /api/test-support/no-successful-batch` | `{loginName, enabled}`：该计划员的影响估算视为没有成功批次（键 `invplan:test:no-successful-batch:{登录名}`） | `TestSupportController#noSuccessfulBatch`；`{be}/impact/EstimateTestSwitches.java` |
| `POST /api/test-support/batches/{batchNo}/age` | `{minutes: 1～1440}`，把批次开始时间提前 | `TestSupportController#age` |
| `POST /api/test-support/batches/{batchNo}/redeliver-result` | 按该批锁定版本重算并再次发送结果消息 | `TestSupportController#redeliver` |
| `POST /api/test-support/exports/{exportId}/expire` | 让下载链接立即失效 | `TestSupportController#expireExport` |
| `POST /api/test-support/session/expire` | `{mode: "IDLE"}` 把当前会话最后操作时间推到 121 分钟前；`{mode: "PURGED"}` 在响应后从 Redis 删除会话 | `TestSupportController#expireSession`；`{be}/testsupport/SessionPurgeFilter.java` |
| `POST /api/test-support/store-products/{storeCode}/{productCode}/clear-parameter` | 把门店商品恢复为缺少参数：生成新版本（来源 `TEST_RESET`，生成人“测试造数”），不出现在修改历史中 | `TestSupportController#clearParameter` |

三个按计划员的开关要求 `loginName` 为已有账号、开关值为 JSON 布尔（否则 400），成功返回 204，最长 35 分钟；没有注入测试令牌或读 Redis 失败时一律视为关闭（`TestSupportController#plannerSwitch`；`{be}/common/PlannerTestSwitch.java`）。

### 1.10 测试

| 类别 | 位置 | 覆盖 |
|---|---|---|
| 后端单元测试 | `api/src/test/java/.../{auth,calc,common,contract,export,impact,param,paramimport,reference,suggestion}/*Test.java` | 会话判定、计算公式、查询参数、无数据库时间函数、OpenAPI 契约、导出文件、影响估算、会话摘要、参数规则、首次用上的批次、导入解析与校验、预置数据公式、调整数量解析、筛选条件文字 |
| 后端集成测试 | `api/src/test/java/com/storeplanning/invplan/it/*IT.java` | 登录会话、批次、超时与时区、计算出错、导出、导入、参数、单条与导入影响预览、首次用上的批次、复核标记、PowerJob 定时、补货建议、日志无机密（连接真实依赖）；单条保存在测试中按“预览 + 确认”进行 |
| 前端单元测试 | `web/src/__tests__/*.test.ts(x)` | 日期格式与数字转换、参数编辑框与单条预览、导入影响预览、与计算的先后 |
| 端到端 | `e2e/tests/*.spec.ts` | 登录、批次、计算、导出、导入、参数、单条与导入影响预览、参数追溯、复核标记、补货建议 |

### 1.11 平台维护的受保护文件

| 位置 | 用途 |
|---|---|
| `AGENTS.md` | 项目宪章 |
| `.ai-delivery/context.json` | 当前交付的 Feature 目录 |
| `.ai-delivery/smoke/` | 项目冒烟集（清单与端到端命令），由平台写入 |
| `.ai-delivery/templates/`、`.ai-delivery/knowledge/`、`.ai-delivery/materials/` | 平台模板、知识与材料 |
| `.github/`、`.claude/`、`.copilot/` | 平台与代理配置 |

### 1.12 代码中可见的不一致与限制

| 事实 | 出处 |
|---|---|
| 不经页面直接提交超过 12 MB 的导入文件，由 nginx 返回 413 与后端同格式的“文件超过上限：文件大小不能超过 10 MB”，请求不到达后端，不产生导入记录 | `web/nginx/default.conf.template`（`location = /api/param-imports`、`@import_too_large`） |
| 计算批次页说明文字固定写“每天 02:00 自动计算一批”，不随 `AIDH_CONFIG_CALC_SCHEDULE_CRON` 变化；同页定时规则另由 `/api/schedule` 读取 | `{web}/pages/BatchesPage.tsx` |
| 前端日期显示时区固定为 `Asia/Shanghai`，不读取后端的 `AIDH_CONFIG_APP_TIMEZONE` | `{web}/lib/format.ts`（`BUSINESS_TIME_ZONE`） |
| 契约文件位于静态资源目录，api 服务在根路径 `/openapi.yaml` 也会不经登录返回它（登录检查只管 `/api/` 开头的路径）；nginx 只转发 `/api/`，api 服务不对外暴露 | `api/src/main/resources/static/openapi.yaml`；`{be}/auth/SessionAuthFilter.java#requiresLogin`；`web/nginx/default.conf.template`；`docs/deployment.json` |
| 导入原始文件与导出文件写入 MinIO 后，代码中没有清理逻辑；导出记录、批次记录、影响预览与预览明细同样不清理 | `{be}/storage/ObjectStorage.java`；`{be}/export/ExportService.java`；`{be}/impact/PreviewRepository.java`（无删除语句） |
| 导入预览出现后离开页面（站内跳转、关闭、刷新），以及单条预览打开时关闭或刷新页面，前端都不发请求：导入记录保持“未确认，未生效”，预览行保持待确认，接口上仍可由同一计划员同一会话凭预览编号确认（页面上已没有入口）。单条预览弹框中点“取消”“返回修改”或关闭弹框时，前端会发取消请求 | `{web}/pages/ImportPage.tsx`（`useBlocker`、`beforeunload`）；`{web}/components/ParamEditDialog.tsx#cancelQuietly`；`{be}/impact/PreviewService.java#confirm` |
| 关闭、刷新、地址栏跳转导入页时只出现浏览器自带的离开询问，显示浏览器的固定文字，不显示页面设置的“离开将放弃本次导入，参数不会生效”；站内跳转用 `window.confirm` 显示该文字 | `{web}/pages/ImportPage.tsx`（`LEAVE_MESSAGE`） |
| 确认时比较的是整体参数版本：打开预览后任何人保存或导入任何门店商品（含测试恢复入口），确认都会被拒，不区分是否改到同一门店商品 | `{be}/impact/PreviewService.java#confirm` |

---

## 二、产品层

### 2.1 角色

| 角色 | 能做什么 | 出处 |
|---|---|---|
| 计划员 | 唯一的业务角色。登录后可查看和修改全部门店的参数、导入参数、触发计算、查看批次、确认与调整补货建议、导出；没有按门店的权限划分 | `{be}/auth/AuthController.java#me`（角色 `PLANNER`）；`{be}/auth/SessionAuthFilter.java` |
| 管理员 | 不登录系统页面；持管理员令牌调用接口预置或更新计划员账号（显示名、口令） | `{be}/admin/PlannerAdminController.java` |

系统没有注册、自助找回口令和用户管理页面；登录页提示“忘记密码或没有账号，请联系系统管理员”（`{web}/pages/LoginPage.tsx`；`{web}/App.tsx`）。

### 2.2 页面

| 页面 | 路径 | 主要内容 | 出处 |
|---|---|---|---|
| 登录 | `/login` | 账号、密码；登录过期时提示“登录已过期，请重新登录”，登录后回到原页面 | `{web}/pages/LoginPage.tsx`；`{web}/auth/AuthContext.tsx` |
| 顶栏 | 全部登录后页面 | 导航：计划参数、参数导入、计算批次、补货建议；当前参数版本；登录人显示名（计划员）；退出 | `{web}/components/TopBar.tsx` |
| 计划参数 | `/params` | 当前参数版本、门店商品总数、已设参数数、缺少参数数；按门店、商品（编码或名称）、参数状态（全部/已设参数/缺少参数）筛选；列出全部门店商品（每页 50 条），缺少参数的标“缺少参数，不参与计算”；编辑或设置参数（三项）后点“下一步：查看影响”，弹框变为“保存前确认：这次修改的影响”：要保存的修改（三项现值、新值、是否修改）、对补货建议的影响（对比批次的批次号、参数版本与计算日期，会变化的建议条数与新增参与计算条数，明细表：该批记下的当前库存、建议库存与建议补货量的改前和改后（标“估算”）、差值、该批建议状态，“在补货建议中查看”链接）、与计算的先后；按钮“返回修改”“取消”“确认保存”；估算失败时只有“重试”“取消”；保存成功后页面顶部常驻提示（门店商品、版本变化、“修改历史新增 N 条”、新参数什么时候生效），直到点关闭或离开页面；查看修改历史（含“首次用上的批次”列） | `{web}/pages/ParamsPage.tsx`；`{web}/components/ParamEditDialog.tsx`；`{web}/components/SingleImpactPreview.tsx`；`{web}/components/ImpactTable.tsx`；`{web}/components/EffectTiming.tsx`；`{web}/components/StickyNotice.tsx`；`{web}/components/ParamHistoryDrawer.tsx` |
| 参数导入 | `/imports` | 步骤条：选择文件、整体校验、查看影响、确认生效；选择 .xlsx 或 .csv 文件上传（页面先拦下类型不对与超过 10 MB 的文件）；下载 .xlsx、.csv 模板；列要求说明；校验通过且有改动时显示导入影响预览：文件行数、修改、新建、与现值相同条数，对比批次，会变化的建议条数（含新增参与计算）、数量不变条数、所涉门店商品的建议补货量合计改前改后与差值、其中已确认的建议条数，涉及的门店与商品（带条数），明细（每页 50 条，可按门店筛选、只看建议数量会变化的），与计算的先后，按钮“取消导入”“确认导入”；估算失败画面（“重试”“取消导入”）；确认时版本已变的画面（“重新查看影响”“取消导入”）；导入成功后常驻提示与统计；其他结果：没有改动、未生效（原因或逐行错误清单，可下载）、已取消；最近 10 次导入记录 | `{web}/pages/ImportPage.tsx`；`{web}/components/ImportImpactPreview.tsx` |
| 计算批次 | `/batches` | 定时规则（读自 PowerJob）；活动批次提示“已有批次在计算”；批次列表（每页 20 条）：批次号、触发方式、状态、开始计算时间、完成时间、参数版本、缺少参数、建议条数，成功批次可跳到补货建议，失败与已跳过显示原因；停留时每 10 秒后台刷新；手动触发前弹确认框，显示将使用的参数版本、参与计算数与缺少参数数 | `{web}/pages/BatchesPage.tsx`；`{web}/components/BatchStatusTag.tsx` |
| 补货建议 | `/suggestions` | 批次下拉只列成功批次，缺省最近一批；批次概要（参数版本，最近一批另显示当前参数版本；建议条数、缺少参数、各状态条数；最近一批另显示“参数已变，建议复核”条数与“只看这些”）；按门店、商品、状态筛选，最近一批另可勾选“只看参数已变、建议复核的”（地址参数 `review=1`）；建议表（每页 50 条）：当前库存、日均预测需求（2 位小数）、安全库存天数、补货周期、最小起订量、建议库存、建议补货量（按起订量补足时标注）、调整后数量、状态（最近一批带复核标记的显示“参数已变，建议复核”，悬停或聚焦显示说明，行上有“参数历史”入口）；单条调整、单条确认、勾选（含全选本页）批量确认；查看调整记录；导出 | `{web}/pages/SuggestionsPage.tsx`；`{web}/components/SuggestionDialogs.tsx`；`{web}/components/ReviewMark.tsx` |
| 导出下载 | `/exports/:exportId` | 在登录后打开；有效时开始下载并提供“点这里下载”；失效显示“下载链接已失效”；不存在显示“无法下载” | `{web}/pages/ExportDownloadPage.tsx`；`{web}/App.tsx` |

### 2.3 业务规则

**登录与会话**

| 规则 | 出处 |
|---|---|
| 未登录打开任何业务页面都先到登录页 | `{web}/components/Layout.tsx`；`{be}/auth/SessionAuthFilter.java` |
| 账号不存在与密码错误统一提示“账号或密码错误，请重新输入”；没有失败次数锁定 | `{be}/auth/AuthController.java#login` |
| 连续 120 分钟没有操作后过期，需要重新登录；批次页的自动刷新不算操作 | `application.yml`（`invplan.session-idle-minutes`）；`{be}/auth/SessionAuthFilter.java`；`{web}/pages/BatchesPage.tsx` |
| 参数历史、导入记录、批次触发人、建议调整与确认记录中的人名取登录计划员的显示名 | `{be}/param/ParamService.java#applyChanges`；`{be}/impact/PreviewRepository.java#insert`；`{be}/paramimport/ImportService.java`；`{be}/batch/BatchService.java`；`{be}/suggestion/SuggestionService.java` |

**计划参数（单条）**

| 规则 | 出处 |
|---|---|
| 三项参数都是整数：安全库存天数 0～60，补货周期 1～30，最小起订量 ≥ 0；空、非整数、超范围时保存不成功，逐个字段给出字段名、原因与允许范围，参数保持原值 | `{be}/param/ParamRules.java`；`{be}/param/ParamService.java#validate` |
| 只能维护预置数据中已有的门店商品（不存在返回 404） | `{be}/impact/PreviewService.java#previewSingle` |
| 三项都与现值相同时不出预览、不保存、不产生新版本、不记历史，页面提示“没有改动，未保存。参数版本不变。” | `{be}/impact/PreviewService.java#previewSingle`；`{web}/pages/ParamsPage.tsx#onNoChange` |
| 提交校验通过且有改动时，先显示影响预览，不保存；计划员点“确认保存”才保存；点“取消”或关闭弹框则什么都不改（提示“已取消。参数没有保存，参数版本仍为 vN。”）；点“返回修改”回到编辑框并保留填写的值 | `{be}/impact/PreviewService.java#previewSingle`、`#confirm`、`#cancel`；`{web}/components/ParamEditDialog.tsx`；`{web}/pages/ParamsPage.tsx` |
| 确认保存生成一个新的参数版本，并记一条历史（修改人、时间、改前、改后；新建时改前为空；来源单条保存） | `{be}/impact/PreviewService.java#confirm`；`{be}/param/ParamService.java#applyChanges` |
| 确认时如果当前参数版本已不是打开预览时的版本，不保存，回到编辑框并保留填写的值，提示“参数已被他人修改，请重新查看影响后再保存”及前后版本号，按钮变为“重新查看影响” | `{be}/impact/PreviewService.java#confirm`（`VERSION_CHANGED_MESSAGE`）；`{web}/components/ParamEditDialog.tsx` |
| 影响估算失败时不能保存，提示“暂时无法估算这次修改的影响，参数没有保存”，只能重试或取消 | `{be}/impact/PreviewService.java#previewSingle`；`{web}/components/ParamEditDialog.tsx` |
| 没有删除参数的功能；设了参数后在业务功能中不能回到“缺少参数” | `{be}/param/ParamController.java`（无删除接口） |
| 修改历史显示全部记录，按时间倒序，标来源（单条保存，或导入的文件名与行号）、生成的参数版本和“首次用上的批次” | `{be}/param/ParamRepository.java#history`；`{web}/components/ParamHistoryDrawer.tsx` |

**参数导入**

| 规则 | 出处 |
|---|---|
| 只接受 .xlsx、.csv（按文件名后缀）；CSV 须为 UTF-8（可带 BOM）；.xlsx 读第一个工作表 | `{be}/paramimport/ImportService.java#importFile`；`{be}/paramimport/ImportParser.java` |
| 整体不生效的情况及提示：类型不对；文件超过 10 MB；无法读取（“文件无法读取，请确认是有效的 .xlsx 或 .csv 文件”）；没有数据行；缺少必需的列（列出缺少的列名）；数据行超过 5,000 行 | `{be}/paramimport/ImportMessages.java`；`{be}/paramimport/ImportColumns.java`；`{be}/paramimport/ImportParser.java` |
| 第一个非空行为表头；必需列为中文列名“门店编码、商品编码、安全库存天数、补货周期、最小起订量”，顺序不限，多余列忽略，空行跳过；行号按文件中的实际行号 | `{be}/paramimport/ImportParser.java`；`{be}/paramimport/ImportColumns.java` |
| 逐行逐列校验并列出全部错误：门店或商品为空或不存在、该门店没有这个商品、三项参数与单条保存同一规则、同一门店商品在文件中重复出现（列出重复的行号）；有任一错误时所有参数不变、不产生版本、不记历史 | `{be}/paramimport/ImportValidator.java`；`{be}/paramimport/ImportService.java` |
| 日期格式或布尔类型的单元格按显示文字判为“不是整数” | `{be}/paramimport/ImportParser.java#cellText` |
| 全部通过时与现值比对：全部与现值相同时不生成版本，结果为“没有改动”，不出预览；有改动时导入记录为“未确认，未生效”，显示导入影响预览，参数尚未生效 | `{be}/paramimport/ImportService.java#afterValidation`、`#diff` |
| 计划员点“确认导入”后在版本锁下一次生效：文件中出现的门店商品新增或覆盖参数，未出现的不变；与现值相同的行算通过但不记历史；生成一个新版本，每个改动的门店商品记一条历史（来源导入、文件名、行号）；导入记录改为成功 | `{be}/impact/PreviewService.java#confirm`；`{be}/param/ParamService.java#applyChanges` |
| 点“取消导入”则什么都不改，导入记录显示“已取消，未生效”；预览出现后不确认也不取消就离开页面的，参数不生效，导入记录显示“未确认，未生效”（说明“看完影响预览后没有确认就离开了页面，视为取消”） | `{be}/paramimport/ImportService.java#cancel`；`{web}/lib/labels.ts`；`{web}/pages/ImportPage.tsx` |
| 预览、估算失败、版本已变三种画面时离开导入页先询问：站内跳转（顶栏导航、页面内链接、后退到站内页面）用浏览器确认框显示“离开将放弃本次导入，参数不会生效”；关闭、刷新、地址栏跳转时出现浏览器自带的离开询问；页面警示写明“离开本页视为取消” | `{web}/pages/ImportPage.tsx`（`useBlocker`、`beforeunload`、`LEAVE_MESSAGE`） |
| 确认时参数版本已变化则不生效，提示“参数已被他人修改，请重新查看影响后再保存”及前后版本号；“重新查看影响”用同一已上传文件按最新参数重新校验、比对与估算，不必重新上传（结果可能变为未生效、没有改动或新的预览） | `{be}/impact/PreviewService.java#confirm`；`{be}/paramimport/ImportService.java#rePreview`；`{web}/pages/ImportPage.tsx` |
| 影响估算失败时参数不生效，提示“暂时无法估算这次导入的影响，参数没有生效”，可重试（同一文件）或取消导入 | `{be}/paramimport/ImportService.java#pendingResult`；`{web}/pages/ImportPage.tsx` |
| 每次上传（含被拒绝的）都留导入记录；原始文件存入 MinIO（类型不对、超过 10 MB 的不存） | `{be}/paramimport/ImportService.java` |
| 错误清单可下载为 .xlsx（行号、列、原因、原值）；导入页显示最近导入：时间、导入人、文件名、结果（成功、没有改动、未生效、未确认，未生效、已取消，未生效）、生效后的版本 | `{be}/paramimport/ImportFiles.java#errorsXlsx`；`{be}/paramimport/ImportRepository.java#recent`；`{web}/pages/ImportPage.tsx` |

**影响预览**

| 规则 | 出处 |
|---|---|
| 预览不改任何数据：不改参数，不产生参数版本，不记修改历史，不改任何批次或补货建议；只记预览本身 | `{be}/impact/PreviewService.java` 类注释；`{be}/impact/ImpactEstimator.java` 类注释 |
| 对比批次为最近一个成功批次；“改前”为该批中该门店商品的建议补货量（及建议库存），“改后”按该批计算日期、该批记下的当前库存和对应日期的需求预测、用新参数按现有公式估算；差值 = 改后 − 改前；会变化的建议条数 = 改后与改前不相等的门店商品数 | `{be}/impact/ImpactEstimator.java#compute`；`{be}/impact/PreviewService.java#importImpact` |
| 该批中没有这个门店商品（该批计算时缺少参数）时，“改前”显示“该批未参与计算”，当前库存取现在的库存，计入会变化的条数并单独注明“新增参与计算”条数 | `{be}/impact/ImpactEstimator.java#compute`；`{web}/components/ImpactTable.tsx#NotInBatch` |
| 还没有成功批次时，预览只列门店商品与参数，写明“还没有已完成的计算批次，无法估算建议变化”，仍可确认 | `{be}/impact/ImpactEstimator.java#noBatch`；`{web}/components/SingleImpactPreview.tsx`；`{web}/components/ImportImpactPreview.tsx` |
| 单条预览中，该建议在对比批次中已确认的，提前告知保存后会显示“参数已变，建议复核”；该批所用参数与现值不同时注明 | `{web}/components/SingleImpactPreview.tsx` |
| 导入预览的门店、商品与明细只含与现值不同的门店商品；明细按门店编码、商品编码升序，每页 50 条 | `{be}/paramimport/ImportService.java#diff`；`{be}/impact/PreviewRepository.java#page`；`{web}/components/ImportImpactPreview.tsx`（`PAGE_SIZE`） |
| 与计算的先后（预览中标题“与计算的先后”，保存或导入成功后标题“新参数什么时候生效”）：有批次在排队或计算中时写明该批批次号、所用参数版本和“新参数不影响这一批，从之后新建的批次开始生效”；新参数版本号从之后新建的第一个计算批次开始生效（定时或手动触发都算）；下一次定时计算时间（与计算批次页同一来源），读不到时写“暂时无法获取下一次定时计算时间”；有活动批次时补充“如果到时批次 X 仍在计算，这次定时计算会被跳过”；并说明保存参数不会自动开始计算 | `{web}/components/EffectTiming.tsx`；`{be}/impact/EffectTimingService.java` |
| 保存或导入成功后的提示常驻页面，直到计划员关闭或离开页面 | `{web}/components/StickyNotice.tsx`；`{web}/pages/ParamsPage.tsx`；`{web}/pages/ImportPage.tsx` |
| 预览只能由创建它的计划员在同一登录会话中确认、取消和查看明细；已确认的不能取消，已取消或已被替代的不能确认 | `{be}/impact/PreviewService.java#owned`、`#confirm`、`#cancel` |

**参数版本**

| 规则 | 出处 |
|---|---|
| 预置参数为版本 1（来源“系统预置”）；每次单条确认保存、每次有改动的导入确认生效，版本号加 1；生成预览不改版本号 | `V2__SeedReferenceData.java`；`{be}/param/ParamService.java#applyChanges`；`{be}/impact/PreviewService.java#confirm` |
| 每批在创建时锁定当时的最新版本，整批按这一版计算；之后的修改或导入只影响之后创建的批次；保存参数不自动触发计算 | `{be}/batch/BatchService.java#create`；`{be}/calc/CalcService.java#compute` |
| 修改历史中每条修改显示“首次用上的批次”：锁定的参数版本中该门店商品的现行参数正好是这条修改的批次里创建最早的一个，显示批次号与状态（失败的批次也算，并注明“该批失败，没有产生补货建议”；已跳过的定时记录不算）；还没有这样的批次时显示“尚未被计算批次使用”；在被用上之前已被后续修改替代的显示“未被任何批次使用（已被后续修改替代）” | `{be}/param/FirstUseResolver.java`；`{be}/param/ParamRepository.java#history`；`{web}/components/ParamHistoryDrawer.tsx#FirstUseCell` |

**计算批次**

| 规则 | 出处 |
|---|---|
| 每天按 PowerJob 定时任务（缺省 CRON `0 0 2 * * ?`，即 02:00，按 PowerJob server 时区）自动触发一批；计划员也可在页面手动触发，计算在后台进行 | `application.yml`（`invplan.powerjob.cron`）；`{be}/schedule/*`；`{be}/batch/BatchService.java` |
| 同一时间只允许一批在排队或计算中：手动触发时提示“已有批次在计算”，不新建批次；定时触发时记一条状态为“已跳过”的定时记录，说明“批次 X 仍在计算，本次定时计算未执行” | `{be}/batch/BatchService.java#triggerManual`、`#triggerScheduled`；`{be}/batch/BatchMapper.java` |
| 批次状态：排队中 → 计算中 → 成功 / 失败；另有已跳过 | `V1__schema.sql`（`calc_batch.status`）；`{web}/lib/labels.ts` |
| 开始后 30 分钟仍未完成判为失败，原因“计算超时未完成，本批没有产生补货建议，请重新触发计算”；之后迟到的结果不再写入 | `{be}/batch/BatchService.java#sweepTimeouts`；`{be}/calc/CalcResultConsumer.java#handle`；`{be}/batch/BatchMapper.java`（`TIMEOUT_REASON`） |
| 计算出错的失败原因“计算未完成，本批没有产生补货建议，请重新触发计算”；系统不自动重试，由计划员重新手动触发 | `{be}/batch/BatchMapper.java`（`ERROR_REASON`）；`{be}/schedule/PowerJobRegistrar.java`（不重试） |
| 没有参数的门店商品不参与计算，不按默认参数计算；批次记录缺少参数的数量 | `{be}/calc/CalcService.java#compute`；`{be}/batch/BatchService.java#create` |
| 计算公式：预测区间为计算日期起连续“补货周期”天；日均预测需求 = 区间预测之和 ÷ 补货周期（保存 4 位小数，页面与导出显示 2 位）；建议库存 = 预测之和 ×（安全库存天数 + 补货周期）÷ 补货周期，向上取整（整数运算）；补货量 = 建议库存 − 当前库存，≤ 0 时为 0，大于 0 且小于最小起订量时取最小起订量 | `{be}/calc/Calculator.java#calculate`；`{be}/calc/CalcService.java#compute` |
| 计算日期为批次创建时的业务日期（`AIDH_CONFIG_APP_TIMEZONE`）；区间内缺少预测时该批失败 | `{be}/batch/BatchService.java#businessDate`；`{be}/calc/CalcService.java`（`MissingForecastException`） |
| 同一批的结果重复送达不重复写入：每个门店商品只有一条建议，已做的确认和调整不被覆盖 | `{be}/calc/CalcResultConsumer.java#handle`；`V1__schema.sql`（`uk_sg_batch_sp`） |
| 批次记录全部保留，按开始时间倒序分页 | `{be}/batch/BatchRepository.java#page` |

**补货建议**

| 规则 | 出处 |
|---|---|
| 只有成功批次有建议；页面缺省显示最近一个成功批次，可切换到其他成功批次 | `{be}/suggestion/SuggestionService.java#successfulBatch`；`{be}/batch/BatchController.java#successful` |
| 按门店编码、商品编码升序，不提供按列排序；可按门店、商品（编码或名称）、状态筛选 | `{be}/suggestion/SuggestionRepository.java`；`{web}/pages/SuggestionsPage.tsx` |
| 状态：待确认、已调整、已确认 | `{be}/suggestion/SuggestionStatus.java` |
| 只有最近一个成功批次可以确认、调整；较早批次只能查看和导出（“这是较早的批次，只能查看和导出，不能确认或调整”） | `{be}/suggestion/SuggestionService.java`（`notLatest`）；`{be}/suggestion/SuggestionController.java#overview`（`editable`） |
| 调整后数量须为整数，为 0 或不小于该建议的最小起订量；非整数、负数、大于 0 但小于最小起订量时不保存并提示原因；与当前数量相同时不保存（“数量没有变化，未保存”）；不要求填写原因 | `{be}/suggestion/SuggestionService.java#parseQuantity`、`#adjust`；`{web}/pages/SuggestionsPage.tsx` |
| 调整后状态为“已调整”，原建议补货量保留；确认前可再次调整；每次调整记一条记录（修改人、时间、改前、改后数量） | `{be}/suggestion/SuggestionService.java#adjust`；`V1__schema.sql`（`suggestion_adjustment`） |
| 确认只把建议标为已确认（确认数量取调整后数量，没有调整时取建议补货量），记录确认人与时间，不下发采购或调拨单；已确认的不能再调整或再次确认 | `{be}/suggestion/SuggestionService.java#confirm` |
| 批量确认：一次最多 200 条，须为同一批次；已确认的计入“已确认过”条数，不报错 | `{be}/suggestion/SuggestionService.java#confirmMany` |
| 两人同时操作同一建议时先到者生效（行锁） | `{be}/suggestion/SuggestionService.java`（`repo.lock`） |
| 参数变化后，已确认建议的确认数量和状态都不变；在最近一个成功批次中，已确认、且该门店商品的参数在该批锁定版本之后有过保存成功的修改（单条或导入，改回原值也算）的建议显示“参数已变，建议复核”；待确认、已调整的建议和较早的成功批次不显示 | `{be}/suggestion/SuggestionRepository.java`（`REVIEW_CONDITION`、`#withReview`）；`{be}/suggestion/SuggestionController.java#list`；`{web}/pages/SuggestionsPage.tsx` |
| 复核标记的说明写明本批使用的参数版本、之后最近一次修改（版本、时间、修改人、来源），现值与本批所用参数相同时注明“仍算修改过”，并说明确认数量和“已确认”状态不变；行上“参数历史”打开该门店商品的修改历史 | `{web}/components/ReviewMark.tsx#reviewTipText`；`{web}/pages/SuggestionsPage.tsx` |
| 最近一批的概要显示带复核标记的条数，“只看这些”与筛选“只看参数已变、建议复核的”只列这些建议；较早批次不提供该筛选（接口对较早批次传该条件返回 400） | `{be}/suggestion/SuggestionController.java#overview`、`#list`；`{web}/pages/SuggestionsPage.tsx` |

**导出**

| 规则 | 出处 |
|---|---|
| 按当前批次和当前筛选条件（含“只看参数已变、建议复核的”）导出全部符合条件的建议为 .xlsx；没有符合条件的建议时提示“当前条件下没有可导出的建议” | `{be}/export/ExportService.java#create`；`{web}/pages/SuggestionsPage.tsx` |
| 导出文件各行不带“参数已变，建议复核”标记，列与格式与不带复核筛选时相同；带复核筛选导出时，第 3 行筛选条件写“参数已变，建议复核”（与其他条件用“，”连接，写在末尾） | `{be}/export/ExportWorkbook.java`；`{be}/suggestion/SuggestionFilter.java#describe` |
| 文件名 `补货建议_批次号[_门店编码].xlsx`；第 1～5 行为批次号、参数版本、筛选条件、导出人、导出时间，第 7 行表头：门店编码、门店名称、商品编码、商品名称、当前库存、建议库存、建议补货量、调整后数量、状态、日均预测需求、安全库存天数、补货周期、最小起订量 | `{be}/export/ExportService.java#create`；`{be}/export/ExportWorkbook.java` |
| 下载链接 `/exports/{exportId}` 有效期 60 分钟，打开时要求已登录；超过有效期显示“下载链接已失效” | `application.yml`（`invplan.export-ttl-minutes`）；`{be}/export/ExportService.java#file`；`{web}/pages/ExportDownloadPage.tsx` |

**预置数据**

| 规则 | 出处 |
|---|---|
| 门店、商品、当前库存与需求预测都是预置数据，不对接外部系统：10 个门店（S001～S010）、30 个商品（P001～P030），每个门店经营全部 30 个商品，共 300 个门店商品 | `{be}/reference/PresetDataFormula.java`；`V2__SeedReferenceData.java` |
| 预置参数 296 条（版本 1），其中 4 个门店商品故意不设参数，代码位置见 `PresetDataFormula#MISSING` | `{be}/reference/PresetDataFormula.java`；`V2__SeedReferenceData.java` |
| 当前库存与逐日需求预测按确定性公式生成；需求预测始终补齐到当天起 60 天 | `{be}/reference/PresetDataFormula.java`；`{be}/reference/ForecastSeeder.java` |
