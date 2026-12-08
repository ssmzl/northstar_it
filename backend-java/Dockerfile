# Java 服务镜像：多阶段构建，产物只依赖 JRE
# 构建：docker build -t northstar-it-api:local ./backend-java

# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# 可选：Maven 镜像源。默认走 Maven Central，国内网络慢时通过
# --build-arg MAVEN_MIRROR_URL=https://maven.aliyun.com/repository/public 加速
# 注意：settings.xml 不能放在 /root/.m2 下，否则会被下面的依赖缓存挂载覆盖
ARG MAVEN_MIRROR_URL=
RUN if [ -n "$MAVEN_MIRROR_URL" ]; then \
        printf '<settings><mirrors><mirror><id>build-mirror</id><mirrorOf>*</mirrorOf><url>%s</url></mirror></mirrors></settings>' \
            "$MAVEN_MIRROR_URL" > /root/maven-settings.xml; \
    else \
        printf '<settings></settings>' > /root/maven-settings.xml; \
    fi

# 复制全部源码后一次构建；~/.m2 用 BuildKit 缓存挂载，重复构建不必重新下载依赖
COPY pom.xml ./
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -s /root/maven-settings.xml package

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre-alpine

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    UPLOAD_ROOT=/app/data/uploads

WORKDIR /app

# 以非 root 运行，并预建附件目录（compose 会把命名卷挂到这里）
RUN addgroup -S northstar \
    && adduser -S -G northstar northstar \
    && mkdir -p /app/data/uploads \
    && chown -R northstar:northstar /app

COPY --from=build --chown=northstar:northstar /workspace/target/northstar-it-api-*.jar /app/app.jar

USER northstar
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/app.jar"]
