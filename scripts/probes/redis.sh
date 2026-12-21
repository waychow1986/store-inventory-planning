#!/usr/bin/env bash
# 探测 redis 依赖：AUTH（口令）、PING 与 INFO server，报告约束 product-is-redis。
set -uo pipefail
: "${AIDH_PROBE_RESULT:?AIDH_PROBE_RESULT is required}"

timeout 30 python3 - <<'PY'
import json, os, socket

out_path = os.environ["AIDH_PROBE_RESULT"]
addr = os.environ.get("AIDH_DEP_REDIS_ADDRESS", "")
password = os.environ.get("AIDH_DEP_REDIS_PASSWORD", "")
result = {"reachable": False, "authenticated": False, "results": []}
constraint = {"name": "product-is-redis", "status": "unsatisfied", "evidence": "未取得 redis_version"}

def cmd(sock, *args):
    payload = "*%d\r\n" % len(args) + "".join("$%d\r\n%s\r\n" % (len(a.encode()), a) for a in args)
    sock.sendall(payload.encode())

def read_reply(f):
    line = f.readline().decode(errors="replace").rstrip("\r\n")
    if line.startswith("$"):
        n = int(line[1:])
        if n < 0:
            return None
        data = f.read(n + 2)
        return data[:-2].decode(errors="replace")
    return line

try:
    host, port = addr.rsplit(":", 1)
    s = socket.create_connection((host, int(port)), timeout=10)
    f = s.makefile("rb")
    result["reachable"] = True
    auth_ok = True
    if password:
        cmd(s, "AUTH", password)
        auth_ok = read_reply(f) == "+OK"
    pong = None
    if auth_ok:
        cmd(s, "PING")
        pong = read_reply(f)
    if pong == "+PONG":
        result["authenticated"] = True
        cmd(s, "INFO", "server")
        info = read_reply(f) or ""
        ver = ""
        for ln in info.splitlines():
            if ln.startswith("redis_version:"):
                ver = ln.split(":", 1)[1].strip()
        parts = [int(x) for x in ver.split(".")[:2] if x.isdigit()]
        if len(parts) == 2 and (parts[0], parts[1]) >= (6, 2):
            constraint = {"name": "product-is-redis", "status": "satisfied", "evidence": "redis_version %s" % ver}
        else:
            constraint["evidence"] = "redis_version %s 不满足 6.2 或更高" % (ver or "未知")
    else:
        constraint["evidence"] = "口令未被接受" if not auth_ok else "PING 被拒绝（服务要求口令或不可用）"
    s.close()
except Exception as e:
    constraint["evidence"] = "探测失败：%s" % type(e).__name__
result["results"] = [constraint]
with open(out_path, "w") as fh:
    json.dump(result, fh, ensure_ascii=False)
PY
if [ ! -s "$AIDH_PROBE_RESULT" ]; then
  printf '{"reachable":false,"authenticated":false,"results":[{"name":"product-is-redis","status":"unsatisfied","evidence":"探测脚本超时或异常退出"}]}' > "$AIDH_PROBE_RESULT"
fi
exit 0
