# server — Spring Boot 业务后端（模块化单体）

## 包范围与模块归属

```
server/src/main/java/cn/csu/crc/
├── CrcApplication.java   # 启动入口（默认端口 8081）
├── auth/        # 模块 B：登录、JWT、设备令牌
├── review/      # 模块 B：评审任务生命周期、findings 落库、SSE 推送
├── rule/        # 模块 B：规则 CRUD
├── usage/       # 模块 B：用量统计
├── scan/        # 模块 C：扫描任务、进度、报告聚合（尚未创建）
├── gateway/     # 模块 C：AgentGateway 接口与实现（Agent 客户端、模型策略，尚未创建）
├── common/      # 模块 B 初始化，全员可用：统一响应体、错误码、异常、拦截器
└── config/      # 模块 B 初始化：安全、Redis、MyBatis、线程池
```

**模块 B ↔ C 边界**：`review` 面向 `gateway` 的 `AgentGateway` 接口编程，实现由模块 C 提供；联调前使用模块 C 的 mock 实现。`scan`、`gateway` 包由模块 C 创建，模块 B 不写入。

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.4 节（B2-1 ~ B2-8）与 9.5 节（C1-2、C3-1）。

## B2-1 骨架完成情况

| 项 | 实现 |
| --- | --- |
| 工程 | Maven + Spring Boot 3.2.12 + JDK 17，含 Maven Wrapper（`mvnw` / `mvnw.cmd`） |
| 统一响应体 | `common/api/ApiResponse`：`{code, message, data}`，`code=0` 成功 |
| 分页载荷 | `common/api/PageResult`：`total / page / pageSize / items / totalPages`，`page` 从 1 起 |
| 错误码 | `common/error/ErrorCode`：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统，并映射 HTTP 状态 |
| 业务异常 | `common/exception/BizException`：携带 `ErrorCode`，业务代码直接抛出 |
| 全局异常 | `common/exception/GlobalExceptionHandler`：校验失败 2001、缺参 2002、体解析 2003、路由 404→2004、方法 405→2005、兜底 5000 |
| 链路追踪 | `common/web/TraceIdFilter`：生成/透传 `X-Trace-Id`，写入 MDC 并回写响应头 |
| 配置 | `config/WebMvcConfig`（`/api/**` CORS）、`config/ThreadPoolConfig`（`reviewTaskExecutor`）、`application.yml`（ISO 8601、优雅停机、actuator） |

错误码速查：

```
0    成功
1001 未登录/令牌缺失   1002 令牌无效   1003 令牌过期   1004 无权限   1005 登录失败
2001 参数不合法       2002 缺少必要参数 2003 请求体格式错误 2004 资源不存在 2005 方法不支持 2006 限流
3001 任务不存在       3002 任务状态非法
4001 智能服务不可用    4201 模型服务超时（与 sse-events.md 示例一致）
5000 系统内部错误
```

**尚未引入**（按任务顺序在后续补上，避免骨架阶段因缺少外部依赖无法启动）：数据库（B2-2）、Redis（B2-7）、JWT 与认证拦截器（B2-3）。

## 启动与自测

```bash
cd server
./mvnw test                  # 单元测试（当前 12 个用例）
./mvnw spring-boot:run       # 端口 8081，健康检查 http://127.0.0.1:8081/actuator/health
./mvnw package               # 产出 target/codereview-server.jar
```

运行环境变量见仓库根目录 `.env.example`（`SERVER_PORT`、`DB_*`、`REDIS_*`、`JWT_SECRET` 等）。

## 关键约定

- 统一响应体 `{code, message, data}`；错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统；
- 控制器统一返回 `ApiResponse`，业务失败抛 `BizException`，不要手工拼错误 JSON；
- 数据库表结构见架构说明书 4.6 节（7 张表）；
- Redis 键规范：`cr:cache:review:{hash}`、`cr:task:{id}:status`、`cr:sse:{taskId}`、`cr:ratelimit:{userId}`；
- 内部调用 Agent 服务携带 `INTERNAL_TOKEN`。

## 提交前自测

- `./mvnw test` 通过；
- 接口自测集合（Apifox/Postman）覆盖本次改动；
- 涉及 SQL 变更时提交迁移脚本与说明。
