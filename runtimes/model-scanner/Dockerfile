# model-scanner 镜像（基于运行时基础镜像，无 apt）
# 构建上下文为仓库根目录：先装 SDK，再装组件
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/model-scanner /app/runtimes/model-scanner
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-scanner
RUN python -c "import model_scanner"   # 构建期依赖自检（缺依赖快速失败）

# 可选增强：modelscan（Protect AI 静态扫描；默认关闭，--build-arg INSTALL_MODELSCAN=true 开启）
ARG INSTALL_MODELSCAN=false
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_MODELSCAN" = "true" ]; then pip install "modelscan>=0.8"; fi

# 可选：ClamAV 独立子进程与离线病毒库（apt 失败不阻断构建，运行时探测降级）
ARG INSTALL_CLAMAV=true
RUN if [ "$INSTALL_CLAMAV" = "true" ]; then \
      (apt-get update && apt-get install -y --no-install-recommends clamav clamav-daemon && rm -rf /var/lib/apt/lists/*) \
      || echo "[model-scanner] clamav install skipped"; \
    fi

WORKDIR /app/runtimes/model-scanner
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "model_scanner.main"]
