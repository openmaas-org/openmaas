#!/usr/bin/env bash
# 原生多架构构建：把多架构 flavor 拆成单平台任务，分别派到对应架构的 builder 原生构建，
# 再合并为单一多架构 tag（消除 QEMU 仿真，慢构建的主因之一）。
#
# 前提：各架构节点已部署 buildkit+image-builder（deploy-buildkit-pair.sh）。
# 用法：
#   MAAS_TOKEN=<jwt> bash deploy/scripts/build-multiarch-native.sh \
#     --spec deploy/images/spec-templates/65-train-diffusion-cpu.json \
#     --tag diff-cpu-0.1.13 \
#     [--amd-node 9c06c0cc55fb] [--arm-node f49b30cf994f] \
#     [--control http://localhost:18080] [--registry registry.example.com:15000]
# 说明：中间 tag 为 <tag>-build-amd64 / <tag>-build-arm64（保留，供追溯；最终 tag 为多架构 index）。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SPEC=""; TAG=""; AMD_NODE="9c06c0cc55fb"; ARM_NODE="f49b30cf994f"
CONTROL="${CONTROL:-http://localhost:18080}"; REGISTRY="${MAAS_REGISTRY_URL:-registry.example.com:15000}"
TOKEN="${MAAS_TOKEN:-}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --spec) SPEC="$2"; shift 2;;
    --tag) TAG="$2"; shift 2;;
    --amd-node) AMD_NODE="$2"; shift 2;;
    --arm-node) ARM_NODE="$2"; shift 2;;
    --control) CONTROL="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    *) echo "unknown arg: $1" >&2; exit 1;;
  esac
done
[[ -n "$SPEC" && -n "$TAG" ]] || { echo "缺少 --spec/--tag" >&2; exit 1; }
[[ -f "$SPEC" ]] || { echo "spec 不存在: $SPEC" >&2; exit 1; }
[[ -n "$TOKEN" ]] || { echo "缺少 MAAS_TOKEN" >&2; exit 1; }
command -v python3 >/dev/null || { echo "缺少 python3" >&2; exit 1; }

WORK="$(mktemp -d /tmp/maas-native-build.XXXXXX)"
trap 'rm -rf "$WORK"' EXIT

# 1) 生成单平台规格（临时 tag）
python3 - "$SPEC" "$WORK" "$TAG" <<'PY'
import json
import sys

spec_path, work, tag = sys.argv[1], sys.argv[2], sys.argv[3]
doc = json.load(open(spec_path, encoding="utf-8"))
for arch in ("amd64", "arm64"):
    d = json.loads(json.dumps(doc))
    d["spec"]["spec"]["platforms"] = [f"linux/{arch}"]
    d["spec"]["spec"]["output"]["tag"] = f"{tag}-build-{arch}"
    json.dump(d["spec"], open(f"{work}/{arch}.json", "w", encoding="utf-8"))
print(f"[native-build] specs written: {work}/amd64.json {work}/arm64.json")
PY

# 2) 提交并等待单平台构建
submit() {
  local arch="$1" node="$2" file="$WORK/$1.json"
  python3 - "$CONTROL" "$TOKEN" "$file" "$node" "$arch" <<'PY'
import json
import sys
import urllib.request

control, token, path, node, arch = sys.argv[1:6]
body = {"specJson": json.dumps(json.load(open(path, encoding="utf-8"))), "nodeId": node,
        "source": "template", "actor": "native-build", "force": True}
req = urllib.request.Request(control + "/api/v1/images/builds", data=json.dumps(body).encode(),
                             headers={"Content-Type": "application/json",
                                      "Authorization": "Bearer " + token})
resp = json.load(urllib.request.urlopen(req, timeout=1200))["data"]
print(resp["id"])
PY
}

wait_build() {
  local id="$1" arch="$2"
  python3 - "$CONTROL" "$TOKEN" "$id" "$arch" <<'PY'
import json
import sys
import time
import urllib.request

control, token, bid, arch = sys.argv[1:5]
t0 = time.time()
while time.time() - t0 < 2400:
    req = urllib.request.Request(f"{control}/api/v1/images/builds/{bid}",
                                 headers={"Authorization": "Bearer " + token})
    d = json.load(urllib.request.urlopen(req, timeout=60))["data"]
    if d["status"] in ("succeeded", "failed", "cancelled"):
        print(f"[native-build] {arch} {d['status']} {round(time.time()-t0)}s "
              f"digest={d.get('imageDigest')}", flush=True)
        if d["status"] != "succeeded":
            print(d.get("errorMessage") or "", file=sys.stderr)
            sys.exit(1)
        sys.exit(0)
    time.sleep(10)
print(f"[native-build] {arch} timeout", file=sys.stderr)
sys.exit(1)
PY
}

AMD_ID="$(submit amd64 "$AMD_NODE")"; echo "[native-build] amd64 buildId=$AMD_ID node=$AMD_NODE"
ARM_ID="$(submit arm64 "$ARM_NODE")"; echo "[native-build] arm64 buildId=$ARM_ID node=$ARM_NODE"
wait_build "$AMD_ID" amd64
wait_build "$ARM_ID" arm64

# 3) 合并多架构 manifest（registry HTTP API 直推 OCI index，无需 buildx/TLS）
python3 - "$REGISTRY" "$TAG" <<'PY'
import json
import sys
import urllib.request

registry, tag = sys.argv[1], sys.argv[2]
repo = "maas/model-trainer"
accept = ",".join(["application/vnd.oci.image.index.v1+json",
                   "application/vnd.docker.distribution.manifest.list.v2+json",
                   "application/vnd.oci.image.manifest.v1+json",
                   "application/vnd.docker.distribution.manifest.v2+json"])


def get_manifest(ref):
    req = urllib.request.Request(f"http://{registry}/v2/{repo}/manifests/{ref}",
                                 headers={"Accept": accept})
    with urllib.request.urlopen(req, timeout=60) as resp:
        body = resp.read()
        digest = resp.headers.get("Docker-Content-Digest")
        ctype = resp.headers.get("Content-Type", "").split(";")[0].strip()
        if not digest:
            raise SystemExit(f"[native-build] missing digest for {ref}")
        return digest, ctype, len(body)


manifests = []
for arch in ("amd64", "arm64"):
    digest, ctype, size = get_manifest(f"{tag}-build-{arch}")
    manifests.append({"mediaType": ctype, "digest": digest, "size": size,
                      "platform": {"architecture": arch, "os": "linux"}})
    print(f"[native-build] {arch} digest={digest} type={ctype} size={size}")

index = {"schemaVersion": 2, "mediaType": "application/vnd.oci.image.index.v1+json",
         "manifests": manifests}
req = urllib.request.Request(f"http://{registry}/v2/{repo}/manifests/{tag}",
                             data=json.dumps(index).encode(),
                             headers={"Content-Type": "application/vnd.oci.image.index.v1+json"},
                             method="PUT")
with urllib.request.urlopen(req, timeout=60) as resp:
    print(f"[native-build] PUT final tag -> HTTP {resp.status}")

req = urllib.request.Request(f"http://{registry}/v2/{repo}/manifests/{tag}", headers={"Accept": accept})
with urllib.request.urlopen(req, timeout=60) as resp:
    body = json.loads(resp.read())
plats = [m.get("platform", {}).get("architecture") for m in body.get("manifests", [])]
print(f"[native-build] final platforms={plats}")
if sorted(p for p in plats if p) != ["amd64", "arm64"]:
    raise SystemExit("[native-build] final manifest 平台不完整")
PY
echo "[native-build] OK $REGISTRY/maas/model-trainer:$TAG"
