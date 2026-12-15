FROM python:3.12-slim

ENV PYTHONUNBUFFERED=1 \
    ARGOS_CHUNK_TYPE=MINISBD \
    TRANSLATION_PORT=8010 \
    TRANSLATION_MANIFEST_PATH=/models/translation/manifest.json

WORKDIR /app
COPY runtimes/translation-service /app/runtimes/translation-service
RUN pip install --no-cache-dir '/app/runtimes/translation-service[argos]' \
    && pip install --no-cache-dir 'torch==2.10.0' \
    && pip install --no-cache-dir 'transformers==5.20.2' 'sentencepiece==0.2.2'

RUN useradd --create-home --uid 10001 maas \
    && mkdir -p /models/translation \
    && chown -R maas:maas /models /home/maas
USER maas

EXPOSE 8010
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8010/healthz/live',timeout=2).status==200 else 1)"
CMD ["python", "-m", "translation_service.main"]
