#!/bin/sh
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
# 将 Alertmanager 配置中的 ${VAR} 占位符替换为容器环境变量后启动。
set -eu

render() {
  awk \
    -v smtp_host="${SMTP_HOST}" \
    -v smtp_from="${SMTP_FROM}" \
    -v smtp_user="${SMTP_USER}" \
    -v smtp_password="${SMTP_PASSWORD}" \
    -v alert_email_to="${ALERT_EMAIL_TO}" \
    -v alert_webhook_url="${ALERT_WEBHOOK_URL}" '
    function repl(s, key, value, pos) {
      while ((pos = index(s, key)) > 0) {
        s = substr(s, 1, pos - 1) value substr(s, pos + length(key))
      }
      return s
    }
    {
      $0 = repl($0, "${SMTP_HOST}", smtp_host)
      $0 = repl($0, "${SMTP_FROM}", smtp_from)
      $0 = repl($0, "${SMTP_USER}", smtp_user)
      $0 = repl($0, "${SMTP_PASSWORD}", smtp_password)
      $0 = repl($0, "${ALERT_EMAIL_TO}", alert_email_to)
      $0 = repl($0, "${ALERT_WEBHOOK_URL}", alert_webhook_url)
      print
    }
  ' "$1"
}

render /etc/alertmanager/alertmanager.yml > /tmp/alertmanager.yml
exec /bin/alertmanager --config.file=/tmp/alertmanager.yml "$@"
