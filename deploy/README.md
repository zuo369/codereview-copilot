# deploy — 部署配置（模块 C：C3-2）

单机 Docker Compose 部署方案。**C3-2 已交付**：nginx 配置、五服务编排、两个镜像构建文件与 healthcheck 均已就绪；正式部署环境待定（见架构说明书第 1 章范围约定与 3 章选型）。

## 文件说明

| 文件 | 作用 |
| --- | --- |
| `nginx.conf` | 接入层：8080 统一入口、静态资源托管、`/api/` 反代 8081、SSE 不缓冲、基础限流、HTTPS 预留 |
| `docker-compose.yml` | 五服务编排：mysql / redis / agent / server / nginx（含健康检查与依赖顺序） |
| `docker-compose.env.example` | compose 环境变量模板（复制为 `.env` 使用，不入库） |
| `../agent-service/Dockerfile` | Agent 服务镜像（Python 3.11 + uvicorn，依赖层缓存） |
| `../server/Dockerfile` | 后端镜像（多阶段：Maven 构建 → JRE 17 运行） |

## 部署步骤

```bash
# 0) 前置：Docker 24+ 与 Compose v2；先构建前端产物（由 nginx 直接托管，不进镜像）
cd clients/web && npm ci && npm run build && cd ../..

# 1) 准备环境变量（.env 已被 .gitignore 忽略，不入库）
cd deploy && cp docker-compose.env.example .env
#    编辑 .env：DB_PASSWORD / DB_ROOT_PASSWORD / INTERNAL_TOKEN 必须改为真实值；
#    接入千帆模型时填写 ERNIE_API_KEY / ERNIE_SECRET_KEY

# 2) 构建并启动
docker compose up -d --build

# 3) 验证
curl http://localhost:8080/              # 前端页面 HTML
docker compose ps                        # mysql/redis/agent 应为 healthy
```

## 部署验证清单

1. `docker compose ps`：mysql/redis/agent 均为 `healthy`，server/nginx 为 `running`；
2. 公网入口仅映射 `/api/`：`/actuator` 与 `/internal` 不可达（安全边界见说明书 8.3）；
3. 登录 → 创建评审 → SSE 进度实时到达（无缓冲卡顿）→ 详情含 findings；
4. 扫描链路 `POST /api/v1/scans` 全通（AgentScanClient → agent `/internal/v1/scans`）；
5. 停掉 `agent` 容器：创建评审返回 4xxx「智能服务不可用」而非 500（降级语义，说明书 8.5）。

## 端口约定（与说明书 3.x 一致）

| 服务 | 端口 | 暴露范围 |
| --- | --- | --- |
| nginx | 8080 / 443 | 对外唯一入口 |
| server（Spring Boot） | 8081 | 仅 compose 内网 |
| agent（FastAPI） | 8000 | 仅 compose 内网 |
| mysql / redis | 3306 / 6379 | 仅 compose 内网 |
