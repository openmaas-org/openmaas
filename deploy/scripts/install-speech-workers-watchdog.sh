#!/usr/bin/env bash
# 安装 systemd timer：每分钟检查并拉起停止的 speech TTS/ASR worker。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SERVICE=/etc/systemd/system/maas-speech-workers-watchdog.service
TIMER=/etc/systemd/system/maas-speech-workers-watchdog.timer

sudo tee "$SERVICE" >/dev/null <<UNIT
[Unit]
Description=MaaS speech worker watchdog
After=docker.service
Wants=docker.service

[Service]
Type=oneshot
WorkingDirectory=$ROOT
ExecStart=/bin/bash $ROOT/deploy/scripts/ensure-speech-workers.sh
UNIT

sudo tee "$TIMER" >/dev/null <<UNIT
[Unit]
Description=Run MaaS speech worker watchdog every minute

[Timer]
OnBootSec=60s
OnUnitActiveSec=60s

[Install]
WantedBy=timers.target
UNIT

sudo systemctl daemon-reload
sudo systemctl enable --now maas-speech-workers-watchdog.timer
echo "[speech-watchdog] installed: $(systemctl is-active maas-speech-workers-watchdog.timer)"
