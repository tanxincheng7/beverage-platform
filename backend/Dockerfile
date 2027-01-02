# syntax=docker/dockerfile:1
# 多阶段构建：Maven 3.9 + Temurin 21 编译 → Temurin 21 JRE 运行
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
# 预下载依赖，充分利用 Docker 层缓存
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
# 镜像打包不依赖外部 MySQL/Redis：测试由 CI 的 mvn -B -ntp clean test 门禁执行
RUN mvn -B -ntp -DskipTests package

ARG FLYWAY_MAX_VERSION=12
FROM eclipse-temurin:21-jre-jammy
ARG FLYWAY_MAX_VERSION
LABEL org.beverage.flyway-max-version="${FLYWAY_MAX_VERSION}"
# 巡检/打卡等字体场景：安装 Noto CJK 并刷新字体缓存，确保 Graphics2D 中文水印正常渲染不乱码
RUN apt-get update \
    && apt-get install -y --no-install-recommends fonts-noto-cjk fontconfig curl \
    && fc-cache -fv \
    && rm -rf /var/lib/apt/lists/*
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-Xms256m -Xmx512m"
RUN groupadd --system appgroup \
    && useradd --system --gid appgroup --create-home --shell /usr/sbin/nologin appuser \
    && mkdir -p /app /data/objects \
    && chown -R appuser:appgroup /app /data/objects
WORKDIR /app
COPY --from=build /workspace/target/*.jar /app/app.jar
USER appuser
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS} -Duser.timezone=Asia/Shanghai -jar /app/app.jar"]
