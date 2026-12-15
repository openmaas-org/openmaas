#!/usr/bin/env bash
# 下载 Open JTalk 词典，供 Piper 日语音色使用。
set -euo pipefail
DIR="${OPEN_JTALK_DIR:-deploy/docker-compose/docker_data/speech/open_jtalk}"
VERSION="${OPEN_JTALK_VERSION:-1.11}"
URL="https://github.com/r9y9/open_jtalk/releases/download/v${VERSION}.1/open_jtalk_dic_utf_8-${VERSION}.tar.gz"
mkdir -p "$DIR"
if [ ! -d "$DIR/open_jtalk_dic_utf_8-${VERSION}" ]; then
  curl -fL --retry 3 -o "$DIR/open_jtalk_dic.tar.gz" "$URL"
  tar -xzf "$DIR/open_jtalk_dic.tar.gz" -C "$DIR"
fi
echo "[open-jtalk] ready: $DIR/open_jtalk_dic_utf_8-${VERSION}"
