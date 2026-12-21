#!/usr/bin/env bash
# 探测 rabbitmq 依赖：AMQP 0-9-1 握手（PLAIN 认证、打开 VHOST），报告约束 product-is-rabbitmq。
set -uo pipefail
: "${AIDH_PROBE_RESULT:?AIDH_PROBE_RESULT is required}"

timeout 30 python3 - <<'PY'
import json, os, socket, struct

out_path = os.environ["AIDH_PROBE_RESULT"]
addr = os.environ.get("AIDH_DEP_RABBITMQ_ADDRESS", "")
vhost = os.environ.get("AIDH_DEP_RABBITMQ_VHOST", "/")
user = os.environ.get("AIDH_DEP_RABBITMQ_USERNAME", "")
pwd = os.environ.get("AIDH_DEP_RABBITMQ_PASSWORD", "")
result = {"reachable": False, "authenticated": False, "results": []}
constraint = {"name": "product-is-rabbitmq", "status": "unsatisfied", "evidence": "未完成 AMQP 握手"}

def recv_exact(s, n):
    b = b""
    while len(b) < n:
        c = s.recv(n - len(b))
        if not c:
            raise ConnectionError("closed")
        b += c
    return b

def read_frame(s):
    t, ch, size = struct.unpack(">BHI", recv_exact(s, 7))
    payload = recv_exact(s, size)
    recv_exact(s, 1)
    return t, payload

def method_frame(cls, meth, args):
    p = struct.pack(">HH", cls, meth) + args
    return struct.pack(">BHI", 1, 0, len(p)) + p + b"\xce"

def shortstr(v):
    b = v.encode()
    return bytes([len(b)]) + b

def longstr(v):
    return struct.pack(">I", len(v)) + v

try:
    host, port = addr.rsplit(":", 1)
    s = socket.create_connection((host, int(port)), timeout=10)
    s.sendall(b"AMQP\x00\x00\x09\x01")
    t, p = read_frame(s)
    result["reachable"] = True
    cls, meth = struct.unpack(">HH", p[:4])
    if (cls, meth) != (10, 10):
        raise ValueError("unexpected")
    product = "RabbitMQ" if b"RabbitMQ" in p else ""
    if product:
        constraint = {"name": "product-is-rabbitmq", "status": "satisfied", "evidence": "Connection.Start 的 product 为 RabbitMQ"}
    else:
        constraint["evidence"] = "Connection.Start 中没有 RabbitMQ 产品标识"
    resp = ("\0" + user + "\0" + pwd).encode()
    s.sendall(method_frame(10, 11, struct.pack(">I", 0) + shortstr("PLAIN") + longstr(resp) + shortstr("en_US")))
    t, p = read_frame(s)
    cls, meth = struct.unpack(">HH", p[:4])
    if (cls, meth) == (10, 30):  # Tune
        ch_max, frame_max, hb = struct.unpack(">HIH", p[4:12])
        s.sendall(method_frame(10, 31, struct.pack(">HIH", ch_max, frame_max, 0)))
        s.sendall(method_frame(10, 40, shortstr(vhost) + shortstr("") + b"\x00"))
        t, p = read_frame(s)
        cls, meth = struct.unpack(">HH", p[:4])
        if (cls, meth) == (10, 41):
            result["authenticated"] = True
            s.sendall(method_frame(10, 50, struct.pack(">H", 200) + shortstr("probe done") + struct.pack(">HH", 0, 0)))
        else:
            constraint["evidence"] += "；无法打开虚拟主机"
    else:
        constraint["evidence"] += "；账号或口令被拒绝"
    s.close()
except Exception as e:
    constraint["evidence"] = "探测失败：%s" % type(e).__name__
result["results"] = [constraint]
with open(out_path, "w") as fh:
    json.dump(result, fh, ensure_ascii=False)
PY
if [ ! -s "$AIDH_PROBE_RESULT" ]; then
  printf '{"reachable":false,"authenticated":false,"results":[{"name":"product-is-rabbitmq","status":"unsatisfied","evidence":"探测脚本超时或异常退出"}]}' > "$AIDH_PROBE_RESULT"
fi
exit 0
