# dataset-transformer 镜像（基于运行时基础镜像）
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

COPY runtimes/dataset-transformer /app/runtimes/dataset-transformer
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/dataset-transformer
RUN python -c "import dataset_transformer"

# 可选增强：pyarrow（jsonl<->parquet 转换；默认关闭）
ARG INSTALL_PARQUET=false
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_PARQUET" = "true" ]; then pip install "pyarrow>=15.0"; fi

WORKDIR /app/runtimes/dataset-transformer
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "dataset_transformer.main"]
