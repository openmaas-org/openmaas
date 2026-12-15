# dataset-indexer 镜像（基于运行时基础镜像；纯 Python 倒排索引）
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/dataset-indexer /app/runtimes/dataset-indexer
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/dataset-indexer
RUN python -c "import dataset_indexer"

WORKDIR /app/runtimes/dataset-indexer
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "dataset_indexer.main"]
