#!/usr/bin/env bash
# 端到端用例入口：在全新检出上安装依赖并对着 AIDH_SERVICE_WEB_URL 执行（串行、自造自清）。
set -euo pipefail
cd "$(dirname "$0")"
for v in AIDH_SERVICE_WEB_URL AIDH_SECRET_E2E_PLANNER_A_PASSWORD AIDH_SECRET_E2E_PLANNER_B_PASSWORD AIDH_SECRET_TEST_SUPPORT_TOKEN; do
  if [ -z "${!v:-}" ]; then
    echo "缺少环境变量 $v" >&2
    exit 1
  fi
done
export PLAYWRIGHT_BROWSERS_PATH="${PLAYWRIGHT_BROWSERS_PATH:-/ms-playwright}"
npm ci --no-audit --no-fund
npx playwright test "$@"
