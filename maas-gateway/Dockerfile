# syntax=docker/dockerfile:1
# maas-gateway 镜像（多阶段：Maven 构建 + JRE 运行）
# 构建上下文为仓库根目录，见 deploy/docker-compose/docker-compose.yml

# ---- 构建阶段（基于预建 Maven 依赖镜像，基本无需联网） ----
ARG MAVEN_DEPS_IMAGE=maas/maven-deps:latest
FROM ${MAVEN_DEPS_IMAGE} AS build
WORKDIR /build
COPY . .
# 构建网关及其依赖（父 POM）
RUN mvn -q -B -s /build/.mvn/settings.xml -pl maas-gateway clean package -DskipTests

# ---- 运行阶段 ----
FROM eclipse-temurin:17-jre
# 安装 curl 供 compose healthcheck 使用
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/maas-gateway/target/maas-gateway-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
