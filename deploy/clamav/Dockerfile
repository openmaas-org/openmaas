# ClamAV 可选沙箱镜像：基于 Debian 官方多架构包，支持 amd64/arm64。
# 构建：bash deploy/scripts/build-clamav.sh
# 说明：构建期拉取病毒库；如网络不可用可使用 --skip-freshclam 配合离线病毒库。
FROM debian:bookworm-slim

ARG CLAMAV_SKIP_FRESHCALM=0

ENV DEBIAN_FRONTEND=noninteractive \
    TZ=Asia/Shanghai

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        clamav \
        clamav-daemon \
        clamav-freshclam \
    && rm -rf /var/lib/apt/lists/*

# 统一 socket 路径为共享卷 /run/clamav（与 model-scanner 共享）
RUN sed -i \
        -e 's#^LocalSocket .*#LocalSocket /run/clamav/clamd.sock#' \
        -e 's#^LocalSocketMode .*#LocalSocketMode 666#' \
        -e 's#^User .*#User root#' \
        /etc/clamav/clamd.conf \
    && mkdir -p /run/clamav /var/log/clamav \
    && chmod 777 /run/clamav

# 构建期更新病毒库；默认失败即中止，避免生成无病毒库镜像。
RUN if [ "$CLAMAV_SKIP_FRESHCALM" != "1" ]; then \
        freshclam --quiet || freshclam; \
    else \
        echo "[clamav] skip freshclam (CLAMAV_SKIP_FRESHCALM=1)"; \
    fi

RUN apt-get update \
    && apt-get install -y --no-install-recommends netcat-openbsd \
    && rm -rf /var/lib/apt/lists/*

# 本地 TCP 端口仅用于容器内健康检查（zPING）；扫描仍由 model-scanner 经 unix socket 调用。
RUN printf '\nTCPSocket 3310\nTCPAddr 127.0.0.1\n' >> /etc/clamav/clamd.conf

EXPOSE 3310
CMD ["clamd", "--foreground"]
