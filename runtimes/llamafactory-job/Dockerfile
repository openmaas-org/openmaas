# LLaMA-Factory 作业薄封装镜像（独立于 model-trainer，避免 transformers 版本互扰）
# 构建上下文为仓库根目录
ARG BASE_IMAGE=rocm/pytorch:rocm7.2.2_ubuntu24.04_py3.12_pytorch_release_2.10.0
FROM ${BASE_IMAGE}

RUN (getent group video >/dev/null || groupadd -g 44 video) 2>/dev/null; (getent group render >/dev/null || groupadd -g 109 render) 2>/dev/null; true

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/model-trainer /app/runtimes/model-trainer
# 仅装基础依赖（不含 [train]），trainer 模块本身不导入 torch
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-trainer

# LLaMA-Factory（自带 transformers 版本，隔离在独立镜像）
RUN --mount=type=cache,target=/root/.cache/pip pip install llamafactory==0.9.2
# LLaMA-Factory pins numpy<2；固定 pyarrow 兼容版本，避免 pyarrow>=18 要求 numpy2。
RUN --mount=type=cache,target=/root/.cache/pip pip install "pyarrow==15.0.2"

WORKDIR /app/runtimes/model-trainer
CMD ["python", "-m", "model_trainer.llamafactory_job"]
