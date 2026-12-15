# inference-worker 镜像：WS 控制桥 + OpenAI 兼容 HTTP（vLLM / transformers+PEFT）
# 基于运行时基础镜像（python/curl/tzdata 公共依赖）；可覆盖为 vllm/rocm 基础镜像
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BASE_IMAGE}

# 设备组（GPU）：rocm/pytorch 等基础镜像可能缺少 video/render，补齐以便 --group-add
RUN (getent group video >/dev/null || groupadd -g 44 video) 2>/dev/null; (getent group render >/dev/null || groupadd -g 109 render) 2>/dev/null; true

# 兼容 ROCm/vLLM 等基础镜像：确保 python/pip 命令存在（这些镜像通常只有 python3/pip3）
RUN if ! command -v python >/dev/null 2>&1; then ln -sf "$(command -v python3)" /usr/local/bin/python; fi \
    && if ! command -v pip >/dev/null 2>&1; then ln -sf "$(command -v pip3)" /usr/local/bin/pip; fi

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/inference-worker /app/runtimes/inference-worker
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/inference-worker
RUN python -c "import inference_worker"   # 构建期依赖自检（缺依赖快速失败）

# 可选：安装推理依赖。INSTALL_INFER_DEPS=transformers|vllm|all
ARG INSTALL_INFER_DEPS=
ARG TORCH_INDEX_URL=https://download.pytorch.org/whl/cpu
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_INFER_DEPS" = "transformers" ] || [ "$INSTALL_INFER_DEPS" = "all" ]; then \
      pip install --index-url "$TORCH_INDEX_URL" torch; \
      pip install 'transformers>=4.44' 'peft>=0.11' 'accelerate>=0.30'; fi
RUN --mount=type=cache,target=/root/.cache/pip if [ "$INSTALL_INFER_DEPS" = "vllm" ] || [ "$INSTALL_INFER_DEPS" = "all" ]; then \
      pip install 'vllm>=0.6'; fi

WORKDIR /app/runtimes/inference-worker
EXPOSE 8000
# entrypoint 将 stdout/stderr tee 到文件（保留 docker logs），供 vLLM 子进程日志采集
COPY runtimes/inference-worker/docker-entrypoint.sh /usr/local/bin/maas-inference-entrypoint
RUN chmod +x /usr/local/bin/maas-inference-entrypoint
ENV MAAS_LOG_FILE=/var/log/maas/inference-worker.log \
    MAAS_CAPTURE_CHILD_LOGS=true
ENTRYPOINT ["/usr/local/bin/maas-inference-entrypoint"]
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "inference_worker.main"]
