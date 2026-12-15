# 受治理底座：Python 3.12 + PyTorch 2.4.0（CPU），多架构（linux/amd64,linux/arm64）。
# 目的：供 provenance 等组件复用，避免各自从底层重复安装 torch；按 digest 锁定、入基础镜像目录。
ARG BASE_IMAGE=python:3.12-slim
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

LABEL org.opencontainers.image.title="python-torch" \
      org.opencontainers.image.description="Python 3.12 + PyTorch 2.4.0 (CPU) base image" \
      maas.base="python-torch" \
      maas.lang="python3.12" \
      maas.framework="pytorch2.4" \
      maas.accelerator="none"

RUN --mount=type=cache,target=/root/.cache/pip \
    pip install --index-url https://download.pytorch.org/whl/cpu torch==2.4.0 \
 && python -c "import torch; print('torch', torch.__version__)"
