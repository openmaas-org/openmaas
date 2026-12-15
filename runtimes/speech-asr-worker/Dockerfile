# speech-asr-worker：SenseVoiceSmall 文件转写 HTTP 服务（ROCm GPU）
# 构建上下文为仓库根目录：
#   docker build -f runtimes/speech-asr-worker/Dockerfile -t maas/speech-asr-worker:0.1.0 .
ARG BASE_IMAGE=registry.example.com:15000/maas/model-inference-worker:vllm-0.2.8
FROM ${BASE_IMAGE}

ARG PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/
ENV PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=0 \
    PIP_INDEX_URL=${PIP_INDEX_URL}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN --mount=type=cache,target=/root/.cache/pip pip install --force-reinstall /app/runtimes/common
COPY runtimes/speech-asr-worker /app/runtimes/speech-asr-worker
RUN --mount=type=cache,target=/root/.cache/pip pip install /app/runtimes/speech-asr-worker \
    && pip install funasr==1.4.16 av soundfile faster-whisper \
    && python -c "import speech_asr_worker"

WORKDIR /app/runtimes/speech-asr-worker
EXPOSE 8002
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8002/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "speech_asr_worker.main"]
