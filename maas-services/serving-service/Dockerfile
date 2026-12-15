# syntax=docker/dockerfile:1
# serving-service 镜像（多阶段：Maven 构建 + JRE 运行）
# ---- 构建阶段（基于预建 Maven 依赖镜像，基本无需联网） ----
ARG MAVEN_DEPS_IMAGE=maas/maven-deps:latest
FROM ${MAVEN_DEPS_IMAGE} AS build
WORKDIR /build
COPY . .
RUN mvn -q -B -s /build/.mvn/settings.xml -pl maas-services/serving-service -am clean package -DskipTests

FROM eclipse-temurin:17-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/maas-services/serving-service/target/serving-service-*.jar app.jar
EXPOSE 8085
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
