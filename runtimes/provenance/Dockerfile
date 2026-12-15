# provenance sidecar（**备用**路径）：python:3.12-slim 从底层安装 torch。
# 默认请使用同目录 **Dockerfile.fast**（基于已含 Python 3.12 + torch 的底座，构建快）。
# 本文件仅在需要 arm64 多架构或无法使用快速底座时启用。
# provenance sidecar（Python 3.12：provenancekit 需 3.12+）
ARG BASE_IMAGE=python:3.12-slim
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/provenance /app/runtimes/provenance
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/provenance
RUN python -c "import provenance_service"   # 构建期依赖自检（缺依赖快速失败）

# 可选重型依赖：provenancekit（含 torch/transformers，权重信号需 CPU torch）
ARG INSTALL_PROVENANCE=true
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_PROVENANCE" = "true" ]; then \
      pip install cisco-ai-provenance-kit \
      && pip install --index-url https://download.pytorch.org/whl/cpu torch; \
    fi

EXPOSE 8097
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8097/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "provenance_service.app"]
