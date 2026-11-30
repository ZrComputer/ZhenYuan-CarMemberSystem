# 必须从项目根目录执行：docker build -f backend/Dockerfile -t carmember:1.1.1 .

# 第一阶段：使用 Maven 和 JDK 17 编译后端及容器健康检查程序。
FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /src

# 先复制构建配置，再复制源码，便于 Docker 复用依赖缓存层。
COPY backend/pom.xml ./pom.xml
RUN mvn -B -DskipTests dependency:go-offline

COPY backend/src ./src
COPY deploy/Healthcheck.java /tmp/Healthcheck.java

RUN mvn -B -Dmaven.test.skip=true package \
    && javac -encoding UTF-8 -d /tmp/health /tmp/Healthcheck.java

# 第二阶段：只保留 JRE、应用 JAR 和健康检查 class。
FROM eclipse-temurin:17-jre

WORKDIR /app

COPY --from=build --chown=10001:10001 /src/target/server.jar /app/server.jar
COPY --from=build --chown=10001:10001 /tmp/health /app/health

# 使用无特权账号运行应用。
USER 10001:10001

EXPOSE 8080

HEALTHCHECK --interval=20s --timeout=5s --start-period=45s --retries=3 \
    CMD ["java", "-cp", "/app/health", "Healthcheck"]

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-Dfile.encoding=UTF-8", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/server.jar"]
