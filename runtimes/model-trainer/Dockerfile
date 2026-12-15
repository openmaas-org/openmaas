# model-trainer 镜像（基于运行时基础镜像，无 apt）
# 构建上下文为仓库根目录
# BASE_IMAGE 可覆盖为 ROCm/PyTorch 基础镜像（如 rocm/pytorch:latest）以支持真实 GPU 训练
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

COPY runtimes/model-trainer /app/runtimes/model-trainer
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-trainer
RUN python -c "import model_trainer"   # 构建期依赖自检（缺依赖快速失败）

# 可选：安装真实训练依赖（Phase 2）。INSTALL_TRAIN_DEPS=true 时安装。
#   - 若基础镜像已自带 torch（如 rocm/pytorch），只补装其余依赖；
#   - 否则按 TORCH_INDEX_URL 安装 torch（CPU 可用 https://download.pytorch.org/whl/cpu）。
ARG INSTALL_TRAIN_DEPS=false
ARG TORCH_INDEX_URL=
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_TRAIN_DEPS" = "true" ]; then \
      if ! python -c "import torch" 2>/dev/null; then \
        if [ -n "$TORCH_INDEX_URL" ]; then \
          pip install torch --index-url "$TORCH_INDEX_URL"; \
        else \
          pip install torch; \
        fi; \
      fi; \
      DS_BUILD_OPS=0 pip install "transformers==4.49.0" accelerate "peft==0.14.0" "datasets==3.2.0" safetensors "deepspeed==0.19.7" mpi4py; \
    fi

WORKDIR /app/runtimes/model-trainer
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "model_trainer.main"]
