#!/usr/bin/env bash
# 测试环境准备：用管理员令牌经 web 服务的对外地址建（或更新）两个核验用计划员账号。可重复执行、只建不清。
set -euo pipefail
for v in AIDH_SERVICE_WEB_URL AIDH_SECRET_ADMIN_API_TOKEN AIDH_SECRET_E2E_PLANNER_A_PASSWORD AIDH_SECRET_E2E_PLANNER_B_PASSWORD; do
  if [ -z "${!v:-}" ]; then
    echo "缺少环境变量 $v" >&2
    exit 1
  fi
done
base="${AIDH_SERVICE_WEB_URL%/}"

upsert() {
  local login="$1" name="$2" password="$3" body status attempt
  body=$(LOGIN_NAME="$name" LOGIN_PASSWORD="$password" python3 -c 'import json,os;print(json.dumps({"displayName":os.environ["LOGIN_NAME"],"password":os.environ["LOGIN_PASSWORD"]}))')
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    status=$(curl -sS -o /dev/null -w '%{http_code}' -X PUT "$base/api/admin/planners/$login" \
      -H "Authorization: Bearer $AIDH_SECRET_ADMIN_API_TOKEN" -H 'Content-Type: application/json' --data-binary @- <<<"$body" || echo 000)
    if [ "$status" = "200" ]; then
      echo "账号 $login 已就绪"
      return 0
    fi
    echo "建账号 $login 返回 $status，第 $attempt 次重试" >&2
    sleep 6
  done
  echo "无法建账号 $login" >&2
  return 1
}

upsert e2e-planner-a "测试计划员甲" "$AIDH_SECRET_E2E_PLANNER_A_PASSWORD"
upsert e2e-planner-b "测试计划员乙" "$AIDH_SECRET_E2E_PLANNER_B_PASSWORD"
