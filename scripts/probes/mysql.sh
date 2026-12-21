#!/usr/bin/env bash
# 探测 mysql 依赖：连接、握手、以应用账号登录 DATABASE，报告约束 product-is-mysql。
# 只使用 bash、timeout、python3（标准库）；不输出任何机密。
set -uo pipefail
: "${AIDH_PROBE_RESULT:?AIDH_PROBE_RESULT is required}"

timeout 40 python3 - <<'PY'
import hashlib, json, os, socket, ssl, struct

out_path = os.environ["AIDH_PROBE_RESULT"]
addr = os.environ.get("AIDH_DEP_MYSQL_ADDRESS", "")
db = os.environ.get("AIDH_DEP_MYSQL_DATABASE", "")
user = os.environ.get("AIDH_DEP_MYSQL_USERNAME", "")
pwd = os.environ.get("AIDH_DEP_MYSQL_PASSWORD", "")
result = {"reachable": False, "authenticated": False, "results": []}
constraint = {"name": "product-is-mysql", "status": "unsatisfied", "evidence": "未取得服务端版本"}

def write():
    result["results"] = [constraint]
    with open(out_path, "w") as f:
        json.dump(result, f, ensure_ascii=False)

class Conn:
    def __init__(self, sock):
        self.s = sock
        self.seq = 0
    def recv_exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.s.recv(n - len(buf))
            if not chunk:
                raise ConnectionError("connection closed")
            buf += chunk
        return buf
    def read(self):
        hdr = self.recv_exact(4)
        ln = hdr[0] | (hdr[1] << 8) | (hdr[2] << 16)
        self.seq = (hdr[3] + 1) & 0xFF
        return self.recv_exact(ln)
    def write(self, payload):
        self.s.sendall(struct.pack("<I", len(payload))[:3] + bytes([self.seq]) + payload)
        self.seq = (self.seq + 1) & 0xFF

def native(password, nonce):
    if not password:
        return b""
    h1 = hashlib.sha1(password.encode()).digest()
    h2 = hashlib.sha1(h1).digest()
    h3 = hashlib.sha1(nonce + h2).digest()
    return bytes(a ^ b for a, b in zip(h1, h3))

def sha2(password, nonce):
    if not password:
        return b""
    p1 = hashlib.sha256(password.encode()).digest()
    p2 = hashlib.sha256(p1).digest()
    p3 = hashlib.sha256(p2 + nonce).digest()
    return bytes(a ^ b for a, b in zip(p1, p3))

try:
    host, port = addr.rsplit(":", 1)
    sock = socket.create_connection((host, int(port)), timeout=15)
    c = Conn(sock)
    g = c.read()
    if g[0] == 0xFF:
        raise ConnectionError("server refused connection")
    result["reachable"] = True
    end = g.index(b"\0", 1)
    version = g[1:end].decode(errors="replace")
    p = end + 1 + 4
    nonce = g[p:p + 8]; p += 8 + 1
    caps = struct.unpack("<H", g[p:p + 2])[0]; p += 2 + 1 + 2
    caps |= struct.unpack("<H", g[p:p + 2])[0] << 16; p += 2
    auth_len = g[p]; p += 1 + 10
    nonce += g[p:p + max(13, auth_len - 8)].rstrip(b"\0"); p += max(13, auth_len - 8)
    plugin = g[p:].split(b"\0")[0].decode() or "mysql_native_password"
    major = int(version.split(".")[0]) if version[:1].isdigit() else 0
    if "mariadb" in version.lower():
        constraint = {"name": "product-is-mysql", "status": "unsatisfied", "evidence": "服务端版本 %s 为 MariaDB" % version}
    elif major >= 8:
        constraint = {"name": "product-is-mysql", "status": "satisfied", "evidence": "服务端版本 %s" % version}
    else:
        constraint = {"name": "product-is-mysql", "status": "unsatisfied", "evidence": "服务端版本 %s 低于 8.0" % version}

    CLIENT_LONG_PASSWORD, CLIENT_CONNECT_WITH_DB, CLIENT_PROTOCOL_41 = 0x1, 0x8, 0x200
    CLIENT_SSL, CLIENT_SECURE_CONNECTION, CLIENT_PLUGIN_AUTH = 0x800, 0x8000, 0x80000
    flags = CLIENT_LONG_PASSWORD | CLIENT_CONNECT_WITH_DB | CLIENT_PROTOCOL_41 | CLIENT_SECURE_CONNECTION | CLIENT_PLUGIN_AUTH
    tls = bool(caps & CLIENT_SSL)
    if tls:
        flags |= CLIENT_SSL
        c.write(struct.pack("<IIB23x", flags, 1 << 24, 45))
        ctx = ssl.create_default_context()
        # MySQL 容器使用自签名证书；探测只验证连通与账号，不校验证书链。
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        c.s = ctx.wrap_socket(c.s, server_hostname=host)
    scramble = sha2(pwd, nonce) if plugin == "caching_sha2_password" else native(pwd, nonce)
    resp = struct.pack("<IIB23x", flags, 1 << 24, 45) + user.encode() + b"\0"
    resp += bytes([len(scramble)]) + scramble + db.encode() + b"\0" + plugin.encode() + b"\0"
    c.write(resp)
    ok = False
    err = ""
    for _ in range(4):
        pkt = c.read()
        if pkt[0] == 0x00:
            ok = True
            break
        if pkt[0] == 0xFF:
            code = struct.unpack("<H", pkt[1:3])[0]
            err = "服务端拒绝登录或访问数据库（错误码 %d）" % code
            break
        if pkt[0] == 0xFE:  # auth switch
            parts = pkt[1:].split(b"\0", 1)
            plugin = parts[0].decode()
            nonce = parts[1].rstrip(b"\0") if len(parts) > 1 else nonce
            c.write(sha2(pwd, nonce) if plugin == "caching_sha2_password" else native(pwd, nonce))
            continue
        if pkt[0] == 0x01:  # caching_sha2 more data
            if pkt[1:2] == b"\x03":
                continue
            if pkt[1:2] == b"\x04":
                if not tls:
                    err = "服务端要求完整认证但不支持 TLS"
                    break
                c.write(pwd.encode() + b"\0")
                continue
        err = "无法识别的认证响应"
        break
    result["authenticated"] = ok
    if not ok and err:
        constraint["evidence"] += "；" + err
    try:
        c.s.close()
    except Exception:
        pass
except Exception as e:  # 不输出连接参数与机密
    constraint["evidence"] = "探测失败：%s" % type(e).__name__
write()
PY
rc=$?
if [ $rc -ne 0 ] && [ ! -s "$AIDH_PROBE_RESULT" ]; then
  printf '{"reachable":false,"authenticated":false,"results":[{"name":"product-is-mysql","status":"unsatisfied","evidence":"探测脚本超时或异常退出"}]}' > "$AIDH_PROBE_RESULT"
fi
exit 0
