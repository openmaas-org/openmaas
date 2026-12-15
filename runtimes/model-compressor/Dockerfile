# model-compressor 镜像（基于运行时基础镜像，无 apt）
# 构建上下文为仓库根目录
# BASE_IMAGE 可覆盖为 ROCm/PyTorch 基础镜像以支持真实 GPU 量化
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BASE_IMAGE}

# 设备组（GPU）：rocm/pytorch 等基础镜像可能缺少 video/render，补齐以便 --group-add
RUN (getent group video >/dev/null || groupadd -g 44 video) 2>/dev/null; (getent group render >/dev/null || groupadd -g 109 render) 2>/dev/null; true

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/model-compressor /app/runtimes/model-compressor
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-compressor
RUN python -c "import model_compressor"   # 构建期依赖自检（缺依赖快速失败）

WORKDIR /app/runtimes/model-compressor
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "model_compressor.main"]
