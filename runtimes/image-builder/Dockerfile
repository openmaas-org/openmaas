# image-builder 运行时镜像（P2 骨架；节点上由 node-agent 部署）
# 生产建议：rootless BuildKit（无宿主 docker.sock）。此处允许通过 buildctl/CLI 后端构建。
# 多阶段：从 buildkit 镜像取 buildctl（多架构构建用；无需 docker CLI）
ARG BUILDKIT_IMAGE=moby/buildkit:buildx-stable-1
ARG BASE_IMAGE=maas/base:cpu-latest
FROM ${BUILDKIT_IMAGE} AS bkit

FROM ${BASE_IMAGE}
COPY --from=bkit /usr/bin/buildctl /usr/local/bin/buildctl
ARG INSTALL_DOCKER_CLI=false
RUN if [ "$INSTALL_DOCKER_CLI" = "true" ]; then \
      apt-get update && apt-get install -y --no-install-recommends docker.io \
      && rm -rf /var/lib/apt/lists/*; \
    fi
WORKDIR /app
COPY runtimes/image-builder /app/runtimes/image-builder
RUN pip install /app/runtimes/image-builder
RUN python -c "import image_builder"   # 构建期依赖自检（缺依赖快速失败）
WORKDIR /app/runtimes/image-builder
ENV MAAS_BUILDER_BACKEND=dry-run
CMD ["python", "-m", "image_builder.main"]
