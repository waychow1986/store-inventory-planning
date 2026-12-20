#!/usr/bin/env bash
# 探测 minio 依赖：健康接口、以访问密钥签名（SigV4）访问 BUCKET，报告约束 product-is-minio。
set -uo pipefail
: "${AIDH_PROBE_RESULT:?AIDH_PROBE_RESULT is required}"

timeout 30 python3 - <<'PY'
import datetime, hashlib, hmac, http.client, json, os

out_path = os.environ["AIDH_PROBE_RESULT"]
addr = os.environ.get("AIDH_DEP_MINIO_ADDRESS", "")
bucket = os.environ.get("AIDH_DEP_MINIO_BUCKET", "")
ak = os.environ.get("AIDH_DEP_MINIO_ACCESS_KEY", "")
sk = os.environ.get("AIDH_DEP_MINIO_SECRET_KEY", "")
result = {"reachable": False, "authenticated": False, "results": []}
constraint = {"name": "product-is-minio", "status": "unsatisfied", "evidence": "未取得服务端标识"}

def sign(key, msg):
    return hmac.new(key, msg.encode(), hashlib.sha256).digest()

try:
    conn = http.client.HTTPConnection(addr, timeout=10)
    conn.request("GET", "/minio/health/live")
    r = conn.getresponse(); r.read()
    result["reachable"] = True
    server = r.getheader("Server", "") or ""
    # 签名请求：HEAD /{bucket}（桶存在且有权限返回 200；桶不存在返回 404 也说明认证通过）
    now = datetime.datetime.now(datetime.timezone.utc)
    amzdate = now.strftime("%Y%m%dT%H%M%SZ"); datestamp = now.strftime("%Y%m%d")
    region = "us-east-1"; payload_hash = hashlib.sha256(b"").hexdigest()
    path = "/" + bucket
    headers = {"host": addr, "x-amz-content-sha256": payload_hash, "x-amz-date": amzdate}
    signed = ";".join(sorted(headers))
    canonical = "\n".join(["HEAD", path, "", "".join("%s:%s\n" % (k, headers[k]) for k in sorted(headers)), signed, payload_hash])
    scope = "%s/%s/s3/aws4_request" % (datestamp, region)
    sts = "\n".join(["AWS4-HMAC-SHA256", amzdate, scope, hashlib.sha256(canonical.encode()).hexdigest()])
    k = sign(("AWS4" + sk).encode(), datestamp); k = sign(k, region); k = sign(k, "s3"); k = sign(k, "aws4_request")
    sig = hmac.new(k, sts.encode(), hashlib.sha256).hexdigest()
    auth = "AWS4-HMAC-SHA256 Credential=%s/%s, SignedHeaders=%s, Signature=%s" % (ak, scope, signed, sig)
    conn = http.client.HTTPConnection(addr, timeout=10)
    conn.request("HEAD", path, headers={"x-amz-content-sha256": payload_hash, "x-amz-date": amzdate, "Authorization": auth})
    r2 = conn.getresponse(); r2.read()
    server = server or (r2.getheader("Server", "") or "")
    if r2.status in (200, 404):
        result["authenticated"] = True
    if "minio" in server.lower():
        constraint = {"name": "product-is-minio", "status": "satisfied", "evidence": "响应头 Server 为 %s；桶检查返回 %d" % (server, r2.status)}
    else:
        constraint["evidence"] = "响应头 Server 为 %s，不是 MinIO" % (server or "空")
    if r2.status == 404:
        constraint["evidence"] += "；桶尚不存在（应用启动时创建）"
except Exception as e:
    constraint["evidence"] = "探测失败：%s" % type(e).__name__
result["results"] = [constraint]
with open(out_path, "w") as fh:
    json.dump(result, fh, ensure_ascii=False)
PY
if [ ! -s "$AIDH_PROBE_RESULT" ]; then
  printf '{"reachable":false,"authenticated":false,"results":[{"name":"product-is-minio","status":"unsatisfied","evidence":"探测脚本超时或异常退出"}]}' > "$AIDH_PROBE_RESULT"
fi
exit 0
