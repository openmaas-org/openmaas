#!/usr/bin/env bash
# 确保语音 worker 处于运行状态；适合 systemd timer / cron 每分钟执行。
# 不重启健康容器，不删除任何数据。
set -euo pipefail

COMPOSE_FILE="${COMPOSE_FILE:-deploy/docker-compose/docker-compose.yml}"
PROFILE="${PROFILE:-speech}"
for service in speech-tts-worker speech-asr-worker; do
  container="maas-${service}"
  state="$(docker inspect -f '{{.State.Running}}' "$container" 2>/dev/null || echo missing)"
  if [ "$state" = "true" ]; then
    continue
  fi
  if [ "$state" = "false" ]; then
    echo "[speech-watchdog] starting $container"
    docker start "$container" >/dev/null
  else
    echo "[speech-watchdog] recreating $container"
    docker compose -f "$COMPOSE_FILE" --profile "$PROFILE" up -d "$service" >/dev/null
  fi
done
