# ClamAV 沙箱镜像：构建期拉取病毒库，运行期断网（离线可用）
# 构建（需网络，用于 freshclam）：docker build -t maas/clamd:latest deploy/clamav
FROM clamav/clamav:stable

# 构建期更新病毒库（离线运行所需）；失败不阻断（可后续 freshclam -v）
RUN freshclam --quiet || freshclam || true

# 统一 socket 路径为共享卷 /run/clamav（与 model-scanner 共享）
RUN sed -i -e 's#^LocalSocket .*#LocalSocket /run/clamav/clamd.sock#' \
        -e 's#^User .*#User root#' -e 's#^LocalSocketMode .*#LocalSocketMode 666#' /etc/clamav/clamd.conf \
    && mkdir -p /run/clamav
