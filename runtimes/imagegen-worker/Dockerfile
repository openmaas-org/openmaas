# imagegen-worker 镜像：WS 控制桥 + Diffusers SDXL（单任务串行，无对外 HTTP 推理端口）
# 构建上下文为仓库根目录：先装 SDK，再装组件。
ARG BASE_IMAGE=maas/flavor/cpu:latest
FROM ${BASE_IMAGE}

# 兼容 ROCm/vLLM 等基础镜像：确保 python/pip 命令存在
RUN if ! command -v python >/dev/null 2>&1; then ln -sf "$(command -v python3)" /usr/local/bin/python; fi \
    && if ! command -v pip >/dev/null 2>&1; then ln -sf "$(command -v pip3)" /usr/local/bin/pip; fi

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
# Qwen LoRA/peft 加载依赖（peft 不在 base image 中）
RUN --mount=type=cache,target=/root/.cache/pip pip install 'peft==0.21.2'
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/imagegen-worker /app/runtimes/imagegen-worker
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/imagegen-worker
RUN python -c "import imagegen_worker"   # 构建期依赖自检

# Diffusers/SDXL 依赖。GPU 基础镜像已带 torch 时设 INSTALL_TORCH=false。
ARG INSTALL_IMAGEGEN_DEPS=true
ARG INSTALL_TORCH=true
ARG TORCH_INDEX_URL=https://download.pytorch.org/whl/cpu
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_IMAGEGEN_DEPS" = "true" ]; then \
      if [ "$INSTALL_TORCH" = "true" ]; then pip install --index-url "$TORCH_INDEX_URL" torch; fi; \
      pip install 'diffusers==0.41.0' 'transformers==5.20.2' 'accelerate>=0.30' \
                  'safetensors>=0.4' 'pillow>=10.0'; \
    fi
RUN if [ "$INSTALL_IMAGEGEN_DEPS" = "true" ]; then \
      python -c "from diffusers import AutoencoderKLQwenImage21, QwenImage21Pipeline; import peft; print('imagegen deps ok', peft.__version__)"; \
    fi

WORKDIR /app/runtimes/imagegen-worker
EXPOSE 8001
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "imagegen_worker.main"]
