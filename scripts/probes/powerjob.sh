#!/usr/bin/env bash
# 探测 powerjob 依赖：HTTP 地址与传输层端口可达、以 ADMIN_USERNAME/ADMIN_PASSWORD 登录，报告约束 product-is-powerjob。
set -uo pipefail
: "${AIDH_PROBE_RESULT:?AIDH_PROBE_RESULT is required}"

timeout 40 python3 - <<'PY'
import http.client, json, os, socket

out_path = os.environ["AIDH_PROBE_RESULT"]
addr = os.environ.get("AIDH_DEP_POWERJOB_ADDRESS", "")
taddr = os.environ.get("AIDH_DEP_POWERJOB_TRANSPORT_ADDRESS", "")
user = os.environ.get("AIDH_DEP_POWERJOB_ADMIN_USERNAME", "")
pwd = os.environ.get("AIDH_DEP_POWERJOB_ADMIN_PASSWORD", "")
result = {"reachable": False, "authenticated": False, "results": []}
constraint = {"name": "product-is-powerjob", "status": "unsatisfied", "evidence": "未取得 PowerJob 响应"}

try:
    conn = http.client.HTTPConnection(addr, timeout=10)
    conn.request("GET", "/auth/supportLoginTypes")
    r = conn.getresponse(); body = r.read().decode(errors="replace")
    result["reachable"] = True
    th, tp = taddr.rsplit(":", 1)
    transport_ok = True
    try:
        socket.create_connection((th, int(tp)), timeout=5).close()
    except Exception:
        transport_ok = False
    is_pj = r.status == 200 and "PWJB" in body
    login = json.dumps({"loginType": "PWJB", "originParams": json.dumps({"username": user, "password": pwd})})
    conn = http.client.HTTPConnection(addr, timeout=10)
    conn.request("POST", "/auth/thirdPartyLoginDirect", body=login, headers={"Content-Type": "application/json"})
    r2 = conn.getresponse(); b2 = r2.read().decode(errors="replace")
    try:
        ok = r2.status == 200 and json.loads(b2).get("success") is True
    except Exception:
        ok = False
    result["authenticated"] = ok
    if is_pj and transport_ok:
        constraint = {"name": "product-is-powerjob", "status": "satisfied", "evidence": "登录方式列表含 PowerJob 账号体系（5.x 接口）；传输层端口可连接"}
    else:
        constraint["evidence"] = "PowerJob 5.x 登录方式接口%s；传输层端口%s" % ("可用" if is_pj else "不可用", "可连接" if transport_ok else "不可连接")
except Exception as e:
    constraint["evidence"] = "探测失败：%s" % type(e).__name__
result["results"] = [constraint]
with open(out_path, "w") as fh:
    json.dump(result, fh, ensure_ascii=False)
PY
if [ ! -s "$AIDH_PROBE_RESULT" ]; then
  printf '{"reachable":false,"authenticated":false,"results":[{"name":"product-is-powerjob","status":"unsatisfied","evidence":"探测脚本超时或异常退出"}]}' > "$AIDH_PROBE_RESULT"
fi
exit 0
