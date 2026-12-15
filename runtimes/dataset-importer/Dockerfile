# dataset-importer 镜像（基于运行时基础镜像，无 apt）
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

COPY runtimes/dataset-importer /app/runtimes/dataset-importer
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/dataset-importer
RUN python -c "import dataset_importer"   # 构建期依赖自检（缺依赖快速失败）

WORKDIR /app/runtimes/dataset-importer
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "dataset_importer.main"]
