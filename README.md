# store-inventory-planning

AIDelivery Hub project: 门店库存计划与补货：计划员维护参数，系统定时计算库存计划，补货环节使用计算结果。

## 组成

| 目录 | 内容 |
|---|---|
| `api/` | Spring Boot 3.5（Java 21）后端：REST 接口、登录会话、参数与版本、导入导出、批次与计算（RabbitMQ）、内嵌 PowerJob worker（端口 27777）。表结构与预置数据由 Flyway 在启动时建立。 |
| `web/` | React 19 + Vite 前端；镜像为 nginx（非 root），把 `/api/` 同源转发给 `api`。 |
| `e2e/` | Playwright 端到端用例（`bash e2e/run.sh`）与测试环境准备脚本（`e2e/scripts/setup-test-env.sh`）。 |
| `docs/` | 部署声明 `deployment.json` 与依赖声明 `dependencies.json`。 |

## 依赖与配置

应用只从注入的环境变量读取依赖与配置，仓库中没有任何连接信息与密钥：

- 依赖：`AIDH_DEP_MYSQL_*`、`AIDH_DEP_REDIS_*`、`AIDH_DEP_RABBITMQ_*`、`AIDH_DEP_MINIO_*`、`AIDH_DEP_POWERJOB_*`（字段见 `docs/dependencies.json`）。
- 应用机密：`AIDH_SECRET_ADMIN_API_TOKEN`（预置计划员账号接口的令牌，不少于 32 个字符）、`AIDH_SECRET_POWERJOB_APP_PASSWORD`、`AIDH_SECRET_TEST_SUPPORT_TOKEN`（只在测试环境注入，开放 `/api/test-support/**`）。
- 可选配置：`AIDH_CONFIG_CALC_SCHEDULE_CRON`（缺省 `0 0 2 * * ?`）、`AIDH_CONFIG_APP_TIMEZONE`（缺省 `Asia/Shanghai`）。
- `web` 镜像需要 `AIDH_SERVICE_API_URL`（`api` 服务的内部地址）。

## 本地运行

```bash
# 后端（需要上面的环境变量）
mvn -f api/pom.xml -DskipTests package
java -jar api/target/invplan-api.jar          # http://localhost:8080

# 前端（开发服务器把 /api 转发到 localhost:8080）
npm ci --prefix web
npm --prefix web run dev                       # http://localhost:5173
```

预置计划员账号（管理员操作，可重复执行）：

```bash
curl -X PUT "$BASE/api/admin/planners/<登录名>" \
  -H "Authorization: Bearer $AIDH_SECRET_ADMIN_API_TOKEN" -H 'Content-Type: application/json' \
  -d '{"displayName":"<显示名>","password":"<口令>"}'
```

## 检查与测试

命令清单见 `.ai-delivery/features/001-v1/runtime/deployment.json`：

- 静态检查：`npm --prefix web run lint`、`npm --prefix web run typecheck`、`npm --prefix e2e run typecheck`、`mvn -f api/pom.xml -Plint -DskipTests compile`
- 单元测试：`mvn -f api/pom.xml test`、`npm --prefix web run test`
- 集成测试（连接真实依赖的 dev 实例，会清空并重建本项目的库）：`mvn -f api/pom.xml -Pintegration verify`
- 端到端：`bash e2e/run.sh`（需要 `AIDH_SERVICE_WEB_URL`、`AIDH_SECRET_E2E_PLANNER_A_PASSWORD`、`AIDH_SECRET_E2E_PLANNER_B_PASSWORD`、`AIDH_SECRET_TEST_SUPPORT_TOKEN`）
