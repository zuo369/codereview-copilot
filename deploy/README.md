# deploy — 部署配置（模块 C：C3-2）

单机 Docker Compose 部署方案，**当前为预留状态**（正式部署环境后续确定，见架构说明书第 1 章范围约定与 3 章选型）。

## 文件说明

| 文件 | 作用 |
| --- | --- |
| `nginx.conf` | 接入层：8080 统一入口、静态资源托管、`/api/` 反代 8081、SSE 不缓冲、基础限流、HTTPS 预留 |
| `docker-compose.yml` | 五服务骨架：mysql / redis / agent / server / nginx |
| `docker-compose.env.example` | compose 环境变量模板（复制为 `.env` 使用，不入库） |

## 启用步骤（正式部署环境确定后）

1. 补齐 Dockerfile：`agent-service/Dockerfile`（Python 3.11）、`server/Dockerfile`（JDK 17）——随 C2-1 / B2 工程交付，当前尚未创建；
2. `cp docker-compose.env.example deploy/.env` 并填写真实密钥；
3. `cd deploy && docker compose up -d --build`；
4. 访问 `http://localhost:8080`。

## 端口约定（与说明书 3.x 一致）

| 服务 | 端口 | 暴露范围 |
| --- | --- | --- |
| nginx | 8080 / 443 | 对外唯一入口 |
| server（Spring Boot） | 8081 | 仅 compose 内网 |
| agent（FastAPI） | 8000 | 仅 compose 内网 |
| mysql / redis | 3306 / 6379 | 仅 compose 内网 |
