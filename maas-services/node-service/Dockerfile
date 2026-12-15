# syntax=docker/dockerfile:1
# node-service 镜像（多阶段：Maven 构建 + JRE 运行；M3 节点编排）
# 构建上下文为仓库根目录，见 deploy/docker-compose/compose/management.yml

# ---- 构建阶段（基于预建 Maven 依赖镜像，基本无需联网） ----
ARG MAVEN_DEPS_IMAGE=maas/maven-deps:latest
FROM ${MAVEN_DEPS_IMAGE} AS build
WORKDIR /build
COPY . .
RUN mvn -q -B -s /build/.mvn/settings.xml -pl maas-services/node-service -am clean package -DskipTests

# ---- 运行阶段 ----
FROM eclipse-temurin:17-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/maas-services/node-service/target/node-service-0.1.0-SNAPSHOT.jar app.jar
# 托管安装脚本（one-click join 从控制面获取，无需外部仓库）
COPY deploy/scripts /app/scripts
EXPOSE 8091
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
