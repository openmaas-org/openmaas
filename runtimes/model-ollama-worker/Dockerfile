# model-ollama-worker 镜像：控制桥（WS + OpenAI/SSE）+ Ollama CLI（HF→GGUF 导入）
# 推理引擎由同网络的 ollama 服务提供（镜像见 compose 的 OLLAMA_IMAGE）
# 基于运行时基础镜像（含 tzdata/curl/python 公共依赖），无 apt；BASE_IMAGE 可覆盖为 ROCm 基础镜像
ARG OLLAMA_IMAGE=ollama/ollama:latest
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${OLLAMA_IMAGE} AS ollama

FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

# 复用 Ollama CLI：用于 `ollama create -f Modelfile`（safetensors→GGUF 导入）
COPY --from=ollama /usr/bin/ollama /usr/local/bin/ollama

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common

COPY runtimes/model-ollama-worker /app/runtimes/model-ollama-worker
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/model-ollama-worker
RUN python -c "import model_ollama_worker"   # 构建期依赖自检（缺依赖快速失败）

WORKDIR /app/runtimes/model-ollama-worker
EXPOSE 8000
HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "model_ollama_worker.main"]
