# speech-tts-worker：Kokoro-82M-v1.1-zh CPU 文件合成 HTTP 服务
# 构建上下文为仓库根目录；基础镜像需预装 kokoro/misaki。
ARG BASE_IMAGE=maas/speech-spike:kokoro
ARG PIP_INDEX_URL=https://pypi.org/simple
FROM ${BASE_IMAGE}

ENV PYTHONUNBUFFERED=1 \
    HF_HOME=/models/kokoro-cache \
    SPEECH_TTS_CPU_THREADS=16

WORKDIR /app
COPY runtimes/speech-tts-worker /app/runtimes/speech-tts-worker
RUN --mount=type=cache,target=/root/.cache/pip pip install --index-url "${PIP_INDEX_URL}" '/app/runtimes/speech-tts-worker[piper,th]' \
    && pip install --index-url "${PIP_INDEX_URL}" pyopenjtalk \
    && python -c "import speech_tts_worker, piper, onnxruntime, pyopenjtalk, tltk"

WORKDIR /app/runtimes/speech-tts-worker
EXPOSE 8003
HEALTHCHECK --interval=15s --timeout=3s --start-period=90s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8003/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "speech_tts_worker.main"]
