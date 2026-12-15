# node-agent 镜像（第二阶段：基于运行时基础镜像，无 apt）
# 需在 compose 中挂载 /var/run/docker.sock、/var/log/maas 与 GPU 设备
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ARG MAAS_AGENT_VERSION=0.1.0
ENV PYTHONUNBUFFERED=1 \
    MAAS_AGENT_VERSION=${MAAS_AGENT_VERSION} \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

# GPU 组（容器内 group_add video/render 需要存在；host 以名称解析）
RUN groupadd -f -r video 2>/dev/null || true; groupadd -f -r render 2>/dev/null || true

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/node-agent /app/runtimes/node-agent
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/node-agent
RUN python -c "import node_agent"   # 构建期依赖自检（缺依赖快速失败）

WORKDIR /app/runtimes/node-agent
CMD ["python", "-m", "node_agent.main"]
