# 构建：docker build -t svnwebui .
# 运行：见 docker-compose.yml
# 连不上 Docker Hub 时，可用 --build-arg 换成能访问的镜像地址

ARG NODE_IMAGE=node:22-alpine
ARG MAVEN_IMAGE=maven:3-eclipse-temurin-17
ARG RUNTIME_IMAGE=ubuntu:24.04

FROM ${NODE_IMAGE} AS web
WORKDIR /src/web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

# 只需要这一步的 jar。已经编译好时可以跳过前两步：
#   docker buildx build --build-context jar=target -t svnwebui .
FROM ${MAVEN_IMAGE} AS build
WORKDIR /src
COPY pom.xml ./
COPY src ./src
COPY --from=web /src/src/main/resources/static/ui ./src/main/resources/static/ui
RUN mvn -q -B package -DskipTests

FROM scratch AS jar
COPY --from=build /src/target/svnWebUI-*.jar /

FROM ${RUNTIME_IMAGE}
ARG APT_MIRROR=
RUN if [ -n "$APT_MIRROR" ]; then sed -i "s#http://[a-z.]*ubuntu.com/ubuntu#$APT_MIRROR#" /etc/apt/sources.list.d/ubuntu.sources; fi \
    && apt-get update \
    && apt-get install -y --no-install-recommends subversion openjdk-17-jre-headless tini tzdata \
    && rm -rf /var/lib/apt/lists/*
ENV LANG=C.UTF-8 TZ=Asia/Shanghai BOOT_OPTIONS=
COPY --from=jar /svnWebUI-*.jar /opt/svnWebUI.jar
# 仓库、数据库、日志都在这个目录，一定要映射出来
RUN mkdir -p /home/svnWebUI /backup && chown 1000:1000 /home/svnWebUI /backup
USER 1000:1000
VOLUME /home/svnWebUI
EXPOSE 6060 3690
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/${WEB_PORT:-6060}"]
ENTRYPOINT ["tini", "-g", "--", "sh", "-c", "umask 077; exec java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -Xmx${JAVA_XMX:-512m} -jar /opt/svnWebUI.jar $BOOT_OPTIONS"]
