# scanner 运行时镜像（方案C）：仅扫描（syft/trivy），无 buildkit/docker.sock。
ARG BASE_IMAGE=python:3.12-slim
FROM ${BASE_IMAGE}
WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN pip install --force-reinstall /app/runtimes/common
COPY runtimes/scanner /app/runtimes/scanner
RUN pip install /app/runtimes/scanner
RUN python -c "import scanner"   # 构建期依赖自检（缺依赖快速失败）
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)"
ENTRYPOINT ["python", "-m", "scanner.main"]
