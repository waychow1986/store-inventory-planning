#!/bin/sh
# 去掉 AIDH_SERVICE_API_URL 末尾的斜杠，使 proxy_pass 保留原始请求路径；随后交给官方入口脚本渲染模板并启动 nginx。
set -eu
: "${AIDH_SERVICE_API_URL:?AIDH_SERVICE_API_URL 未注入}"
API_UPSTREAM="${AIDH_SERVICE_API_URL%/}"
export API_UPSTREAM
exec /docker-entrypoint.sh nginx -g 'daemon off;'
