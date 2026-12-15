# 专用翻译 LLM worker：复用 inference-worker 的 vLLM/ROCm 底座。
# 独立模型、独立缓存、独立端点、独立发布节奏，不与通用 inference-worker 共享生命周期。
ARG BASE_IMAGE=registry.example.com:15000/maas/model-inference-worker:vllm-0.2.11
FROM ${BASE_IMAGE}

WORKDIR /app
COPY runtimes/common /app/runtimes/common
COPY runtimes/translation-llm-worker /app/runtimes/translation-llm-worker
ENV PYTHONPATH=/app/runtimes/common:/app/runtimes/translation-llm-worker/src
ENV TRANSLATION_LLM_WORKER_PORT=8000
EXPOSE 8000

HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/healthz/live',timeout=2).status==200 else 1)"

CMD ["python", "-m", "translation_llm_worker.main"]
