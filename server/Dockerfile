# CodeReview Copilot — 业务后端镜像（C3-2）
# 多阶段构建：Maven 打包 → 仅携带 JRE 与 jar 的精简运行镜像

# ---- 构建阶段 ----
FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /workspace

# 先解析依赖（利用层缓存：仅 pom.xml 变化时才重新下载）
COPY pom.xml .
RUN mvn -q -B dependency:go-offline

COPY src ./src
RUN mvn -q -B package -DskipTests

# ---- 运行阶段 ----
FROM eclipse-temurin:17-jre

WORKDIR /app
COPY --from=build /workspace/target/*.jar app.jar

EXPOSE 8081

# 数据库/Redis/Agent 地址等由 Spring 直接读取环境变量（deploy/.env 与 compose 注入）：
# SPRING_DATASOURCE_* / SPRING_DATA_REDIS_* / AGENT_BASE_URL / INTERNAL_TOKEN / JWT_SECRET
ENTRYPOINT ["java", "-jar", "app.jar"]
