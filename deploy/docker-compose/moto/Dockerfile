# 测试用 S3 兼容服务（moto），用于在无法获取 MinIO 镜像时跑通链路。
# 仅通过 docker-compose.moto.yml 覆盖 minio 服务时使用，不影响标准 compose。
FROM python:3.12-slim
RUN pip install --no-cache-dir 'moto[server]'
EXPOSE 9000
CMD ["python", "-m", "moto.server", "-p", "9000", "-H", "0.0.0.0"]
