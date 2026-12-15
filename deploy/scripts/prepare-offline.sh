#!/usr/bin/env bash
# 离线预导入：聚合平台/引擎/训练/基础镜像清单，支持列出、拉取、打包与推送。
# 用法：
#   bash deploy/scripts/prepare-offline.sh                      # 列出镜像清单
#   bash deploy/scripts/prepare-offline.sh --mode save --output deploy/offline/bundle
#   bash deploy/scripts/prepare-offline.sh --mode push --registry registry.example.com:15000
# 选项：
#   --mode list|pull|save|push   （默认 list）
#   --output DIR                 打包输出目录（save）
#   --registry HOST:PORT         推送目标 registry（push）
#   --only SUBSTR                仅处理名称包含子串的镜像
#   --include-platform           包含 platform/compose 固定镜像（node-agent/image-builder 等）
set -euo pipefail

MODE="list"; OUTPUT="deploy/offline/bundle"; REGISTRY=""; ONLY=""; INCLUDE_PLATFORM=false
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --mode) MODE="$2"; shift 2;;
    --output) OUTPUT="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --only) ONLY="$2"; shift 2;;
    --include-platform) INCLUDE_PLATFORM=true; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

python3 - "$ROOT" "$INCLUDE_PLATFORM" "$ONLY" > /tmp/maas-offline-images.txt <<'PY'
import sys, os, yaml
root, include_platform, only = sys.argv[1], sys.argv[2] == "true", sys.argv[3]
images = set()
manifests = [
    ("deploy/engines/engines.yaml", None),
    ("deploy/trainers/trainers.yaml", None),
    ("deploy/images/catalog.lock.yaml", "images"),
    ("deploy/images/base-images.yaml", "images"),
]
for rel, key in manifests:
    path = os.path.join(root, rel)
    if not os.path.isfile(path):
        continue
    data = yaml.safe_load(open(path, encoding="utf-8")) or {}
    items = data.get(key, []) if key else []
    if key is None:
        # engines/trainers: images: {vendor: {image}} 或 images 列表
        if isinstance(data.get("images"), list):
            items = data["images"]
        else:
            for group in (data.get("engines") or data.get("trainers") or []):
                imgs = group.get("images") or {}
                for v in imgs.values():
                    if isinstance(v, dict) and v.get("image"):
                        images.add(v["image"])
            continue
    for it in items:
        n = it.get("sourceRef") or it.get("name") or it.get("image")
        d = it.get("digest")
        if n:
            ref = f"{n}@{d}" if d and not d.endswith("0000000000000000000000000000000000000000000000000000000000000001") else n
            images.add(ref)
if include_platform:
    for ref in [
        "maas/image-builder:${MAAS_RELEASE_TAG:-0.1.0}",
        "${MAAS_AGENT_IMAGE:-maas/node-agent:${MAAS_RELEASE_TAG:-0.1.0}}",
        "maas/flavor/cpu:latest",
        "maas/model-trainer:cpu-${MAAS_RELEASE_TAG:-0.1.0}",
        "maas/model-trainer:amd-${MAAS_RELEASE_TAG:-0.1.0}",
        "maas/model-trainer:nvidia-${MAAS_RELEASE_TAG:-0.1.0}",
        "maas/model-trainer:huawei-${MAAS_RELEASE_TAG:-0.1.0}",
        "maas/model-trainer:intel-${MAAS_RELEASE_TAG:-0.1.0}",
    ]:
        images.add(ref)
out = sorted(images)
if only:
    out = [i for i in out if only in i]
for i in out:
    print(i)
PY

mapfile -t IMAGES < /tmp/maas-offline-images.txt
echo "[prepare-offline] mode=$MODE images=${#IMAGES[@]}"
printf '%s\n' "${IMAGES[@]}"

case "$MODE" in
  list) ;;
  pull)
    for img in "${IMAGES[@]}"; do echo "[pull] $img"; docker pull "$img" || echo "[warn] pull failed: $img"; done;;
  save)
    mkdir -p "$OUTPUT"
    : > "$OUTPUT/images.txt"
    for img in "${IMAGES[@]}"; do
      name="$(printf '%s' "$img" | tr '/:\n' '__')"
      file="$OUTPUT/${name}.tar"
      echo "[save] $img -> $file"
      docker image inspect "$img" >/dev/null 2>&1 || docker pull "$img" >/dev/null 2>&1 || { echo "[warn] pull failed, skip: $img"; continue; }
      docker save -o "$file" "$img"
      echo "$img" >> "$OUTPUT/images.txt"
    done
    cat > "$OUTPUT/load.sh" <<'LOAD'
#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
for f in *.tar; do echo "[load] $f"; docker load -i "$f"; done
LOAD
    chmod +x "$OUTPUT/load.sh"
    ;;
  push)
    [[ -z "$REGISTRY" ]] && { echo "--mode push 需 --registry"; exit 1; }
    for img in "${IMAGES[@]}"; do
      [[ "$img" == "$REGISTRY"/* ]] && continue
      local_name="$(echo "$img" | sed 's#.*/##')"
      target="${REGISTRY}/maas/${local_name}"
      echo "[push] $img -> $target"
      docker tag "$img" "$target" 2>/dev/null || { echo "[warn] tag failed: $img"; continue; }
      docker push "$target" || echo "[warn] push failed: $target"
    done;;
  *) echo "unknown mode: $MODE"; exit 1;;
esac
echo "[prepare-offline] done"
