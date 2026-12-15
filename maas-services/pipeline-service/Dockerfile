# syntax=docker/dockerfile:1
# pipeline-service 镜像（多阶段：Maven 构建 + JRE 运行）
# 构建上下文为仓库根目录，见 deploy/docker-compose/compose/management.yml

ARG MAVEN_DEPS_IMAGE=maas/maven-deps:latest
FROM ${MAVEN_DEPS_IMAGE} AS build
WORKDIR /build
COPY . .
RUN mvn -q -B -s /build/.mvn/settings.xml -pl maas-services/pipeline-service -am clean package -DskipTests

FROM eclipse-temurin:17-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/maas-services/pipeline-service/target/pipeline-service-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8095
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
