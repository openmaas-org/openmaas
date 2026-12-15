# model-puller 镜像（基于运行时基础镜像，无 apt）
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

COPY runtimes/model-puller /app/runtimes/model-puller
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-puller
RUN python -c "import model_puller"   # 构建期依赖自检（缺依赖快速失败）

# ModelScope 支持（默认安装；可用 --build-arg INSTALL_MODELSCOPE=false 关闭）
ARG INSTALL_MODELSCOPE=true
RUN --mount=type=cache,target=/root/.cache/pip echo "INSTALL_MODELSCOPE=$INSTALL_MODELSCOPE" && if [ "$INSTALL_MODELSCOPE" = "true" ]; then pip install modelscope; fi

WORKDIR /app/runtimes/model-puller
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "model_puller.main"]
