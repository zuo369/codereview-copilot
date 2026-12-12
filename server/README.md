# server — Spring Boot 业务后端（模块化单体）

## 包范围与模块归属

```
server/src/main/java/cn/csu/crc/
├── CrcApplication.java   # 启动入口（默认端口 8081）
├── auth/        # 模块 B：登录、JWT、设备令牌
├── review/      # 模块 B：评审任务生命周期、findings 落库、SSE 推送
├── rule/        # 模块 B：规则 CRUD
├── usage/       # 模块 B：用量统计
├── scan/        # 模块 C：扫描任务、进度、报告聚合（C3-1 已交付，含真实 Agent 扫描客户端 AgentScanClient）
├── gateway/     # 模块 C：AgentGateway 契约（接口 + model + Mock），B2-4 从 C 分支原样引入，合并时以 C 为准
├── common/      # 模块 B 初始化，全员可用：统一响应体、错误码、枚举、异常、拦截器
└── config/      # 模块 B 初始化：安全、Redis、MyBatis、线程池
```

**模块 B ↔ C 边界**：`review` 面向 `gateway` 的 `AgentGateway` 接口编程，实现由模块 C 提供；为解除 B2-4 阻塞，模块 B 已从 `dev/module-c-agent-integration` 分支**原样引入** `gateway/` 包（不修改其内容，后续合并以 C 分支为准），默认使用其中的 `MockAgentGateway`，真实 Agent 客户端由模块 C 在 C1-2 后续补齐。`scan` 包由模块 C 创建，模块 B 不写入。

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

## B2-2 数据层完成情况

**表结构**（`resources/db/schema.sql`，MySQL 8.0+，幂等 DDL，与架构说明书 4.6 节一致）：

| 表 | 说明 |
| --- | --- |
| `user` | 用户账号（BCrypt 密码哈希，不存明文） |
| `api_token` | 插件设备令牌（仅存 SHA-256 哈希） |
| `repository` | 受管仓库 |
| `review_task` | 评审任务（SELECTION / FILE / SAVE / SCAN 共用） |
| `review_finding` | 评审意见明细（随任务级联删除） |
| `review_rule` | 自定义评审规则 |
| `usage_daily` | 用量按日聚合 |

- **初始化数据**（`resources/db/data.sql`）：演示账号 `admin / admin123`（BCrypt cost=10，正式环境务必修改）+ 3 条默认规则。`INSERT IGNORE` 幂等——重复启动不重复插入，也不覆盖已修改的密码与规则。
- **启动自动初始化**：由 `spring.sql.init` 执行（`mode: always`、`encoding: UTF-8`）。`encoding` 必须保留：Windows 下不指定会按平台 GBK 读脚本，中文种子数据将写成乱码并击穿唯一键幂等约束。生产环境如需禁用自动初始化，设 `SPRING_SQL_INIT_MODE=never`，改用手工执行：
  ```bash
  mysql -uroot -p --default-character-set=utf8mb4 codereview < src/main/resources/db/schema.sql
  mysql -uroot -p --default-character-set=utf8mb4 codereview < src/main/resources/db/data.sql
  ```
- **数据源**：`jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/${DB_NAME:codereview}`，带 `createDatabaseIfNotExist=true`（库不存在自动创建），账号密码取 `DB_USER` / `DB_PASSWORD`，变量清单见仓库根目录 `.env.example`。
- **MyBatis**：XML 位于 `resources/mapper/*.xml`，开启下划线转驼峰；枚举经 `EnumTypeHandler` 按名称存取，取值定义在 `common/enums`（`Severity` / `Category` / `ReviewStatus` / `ReviewTrigger`）。
- **实体与 Mapper**：`auth`（User / ApiToken）、`review`（Repository / ReviewTask / ReviewFinding）、`rule`（ReviewRule）、`usage`（UsageDaily），各含 `domain/` 实体与 `mapper/` 接口 + XML。

**数据层测试**（H2 MySQL 兼容模式，CI 无需真实 MySQL）

- `AuthMapperTest`：Mapper 集成（插入生成主键、按哈希查令牌、吊销）；
- `SchemaConsistencyTest`：`schema-h2.sql` 与生产 `schema.sql` 表/列防漂移；
- `InitDataTest`：种子数据 BCrypt 哈希与 `admin123` 匹配、默认规则恰为 3 条。

## B2-3 auth 模块完成情况

**接口**（契约见架构说明书 5.2 节「认证」；除 login 外均需 `Authorization: Bearer <token>`）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v1/auth/login` | 账号密码登录（BCrypt 校验），返回 JWT |
| POST | `/api/v1/auth/tokens` | 创建插件设备令牌，明文仅返回一次 |
| GET | `/api/v1/auth/tokens` | 当前用户令牌列表（脱敏，不含哈希） |
| DELETE | `/api/v1/auth/tokens/{id}` | 吊销令牌（仅限本人，立即失效） |
| GET | `/api/v1/auth/me` | 自测辅助：返回当前用户与认证方式（JWT / DEVICE_TOKEN） |

- **JWT**：HS256；密钥由 `JWT_SECRET` 经 SHA-256 派生（任意长度均可），有效期 `JWT_EXPIRE_MINUTES`（默认 720 分钟）；载荷 `sub=userId` + `username`。
- **设备令牌**：明文格式 `crc_` + 64 位十六进制，库中仅存 SHA-256 哈希（`api_token.token_hash`），吊销为物理删除；过期返回 1003。
- **认证过滤器** `JwtAuthFilter`：解析 Bearer 令牌（JWT 或 `crc_` 前缀设备令牌），写入 `UserContext`（ThreadLocal）并随请求结束清理；CORS 预检放行。
- **错误码**：缺失 1001、无效 1002、过期 1003（HTTP 401，统一响应体由过滤器直接输出）；免认证路径由 `crc.auth.exclude-paths` 配置（默认 login、actuator、error）。
- **防用户名枚举**：用户不存在时仍执行一次 BCrypt 比对，消除响应时间差。

**测试**：31 个新增用例——`JwtServiceTest`（往返/篡改/过期）、`AuthServiceTest`（登录、哈希存储、令牌生命周期）、`AuthControllerTest`（契约形状）、`JwtAuthFilterTest`（10xx 错误码与放行）、`AuthFlowIntegrationTest`（登录→JWT→设备令牌→吊销全链路，H2）。

## B2-5 rule 模块完成情况

**接口**（契约见架构说明书 5.2 节「规则与用量」；全部需认证，按当前用户隔离）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/rules` | 当前用户规则列表（按 id 倒序） |
| POST | `/api/v1/rules` | 新建规则；`severity` 缺省 MINOR，`enabled` 缺省 true |
| PUT | `/api/v1/rules/{id}` | 选择性更新（仅覆盖非 null 字段，可用于启用/禁用与级别调整） |
| DELETE | `/api/v1/rules/{id}` | 删除规则 |

- **用户隔离**：所有查询与写入均带 `user_id` 归属；他人规则或不存在一律返回 2004，不暴露资源存在性。
- **重名校验**：规则名同一用户内唯一（`uk_review_rule_user_name` 唯一键兜底并发），重名返回 2001「规则名称已存在」。
- **生效策略** `RuleService.resolveEnabledRules(userId, ruleIds)`：仅取启用规则；`ruleIds` 为空表示全部启用规则，否则取交集，供评审任务（B2-4）注入 `ReviewOptions.ruleIds` 与提示词片段。
- **默认规则集**：`data.sql` 为 admin 预置 3 条规则（空指针、资源释放、敏感信息泄漏），幂等可重复执行。

**测试**：22 个新增用例——`RuleServiceTest`（默认值/重名 2001/归属 2004/选择性更新/生效规则解析）、`RuleControllerTest`（契约形状/校验 2001/未认证 1001）、`RuleFlowIntegrationTest`（登录→创建→重名→更新→列表→删除→越权隔离全链路，H2 + 中文 UTF-8 往返）。

## B2-6 usage 模块完成情况

**接口**（契约见架构说明书 5.2 节「规则与用量」；需认证，按用户隔离）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/usage/summary?from=&to=` | 用量与费用聚合；`from`/`to` 为 ISO 日期，缺省取最近 30 天（`to`=今天、`from`=to-29） |

**响应形状**：`{ from, to, totals: { requests, tokens, cost }, daily: [{ date, requests, tokens, cost }] }`；`daily` 日期升序且不补零（无数据的日期不返回），`totals.cost` 固定 4 位小数（对齐 `DECIMAL(10,4)`）。

- **上报入口** `UsageService.recordUsage(userId, date, requests, tokens, cost)`：供 gateway 在每次模型调用后累加；并发安全依赖 `usage_daily` 唯一键 `uk_usage_daily_user_date` 与 `ON DUPLICATE KEY UPDATE`；`date` 缺省今天、`cost` 缺省 0，任一指标为负返回 2001。
- **区间校验**：`from > to` 返回 2001；单次区间超过 366 天返回 2001（防全量扫描）。日期格式错误（如 `2026-13-99`）由全局异常处理新增的 `MethodArgumentTypeMismatchException` 分支统一返回 2001。

**测试**：16 个新增用例——`UsageServiceTest`（默认区间、366 天限制、汇总与 4 位小数、上报默认值与负数 2001）、`UsageControllerTest`（契约形状、日期参数透传、格式错误 2001）、`UsageFlowIntegrationTest`（上报累加→聚合→稀疏日→区间校验→跨用户隔离全链路，H2 验证 upsert）。

## B2-7 Redis 能力完成情况

**依赖与配置**：引入 `spring-boot-starter-data-redis`；连接参数 `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD`/`REDIS_DB`，业务配置见 `crc.cache.*` 与 `crc.ratelimit.*`。

**结果缓存**（`ReviewCacheService`，键规范 `cr:cache:review:{contentHash}`）：

- 缓存键为评审请求内容（diff + 上下文）的 SHA-256，相同内容命中同一结果；值为评审结果 JSON；
- TTL 默认 24 小时，可用 `CACHE_REVIEW_TTL_HOURS` 覆盖；
- 提供 `get`/`put` 供 B2-4 评审链路接入；Redis 故障时读取按未命中、写入静默丢弃。

**滑动窗口限流**（`SlidingWindowRateLimiter` + `RateLimitFilter`）：

- Redis ZSet 实现：Lua 脚本原子完成「清理窗口外成员 → 计数 → 未达上限则记录并刷新 TTL」，成员为 `时间戳:随机数` 避免同毫秒冲突；键 `cr:ratelimit:{userId}`；
- 过滤器在 `JwtAuthFilter` 之后执行（order 20 vs 10），仅对已认证请求限流；`/api/v1/auth/login`、`/actuator/**` 等白名单跳过；超限返回 HTTP 429 + 错误码 2006 + `Retry-After`；
- 默认配置 120 次/60 秒，可用 `RATE_LIMIT_ENABLED`/`RATE_LIMIT_MAX`/`RATE_LIMIT_WINDOW_SECONDS` 调整。

**不可用降级（fail-open）**：

- Redis 不可用时应用正常启动运行：限流放行（可用性优先于限流）、缓存跳过；降级与恢复各记一条 WARN 日志，不刷屏；
- `management.health.redis.enabled` 默认 **false**：Redis 是软依赖，不参与健康判定，避免无 Redis 时 `/actuator/health` 整体 DOWN 导致部署误判；需要严格监控时设 `HEALTH_REDIS_ENABLED=true`。

**测试**：17 个新增用例——`ReviewCacheServiceTest`（键前缀/TTL/命中未命中/故障降级）、`SlidingWindowRateLimiterTest`（脚本返回值映射/fail-open）、`RateLimitFilterTest`（放行、超限 429+2006、白名单、预检）、`RateLimitFailOpenIntegrationTest`（无 Redis 上下文仍正常启动并放行，H2）。

## B2-4 review 模块完成情况

**接口**（契约见架构说明书 5.2 节「评审」与 `shared/contracts/`；全部需认证，按当前用户隔离）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v1/reviews` | 创建评审任务，HTTP 202 返回 `{reviewId, streamUrl}`，异步执行 |
| GET | `/api/v1/reviews/{id}` | 任务详情；`DONE` 时含 `findings`、`summary`、`usage` |
| GET | `/api/v1/reviews?status=&page=&pageSize=` | 历史列表分页（按 id 倒序，`page` 从 1 起，`pageSize` 1~100） |
| GET | `/api/v1/reviews/{id}/stream` | SSE 事件流：`stage` / `finding` / `done` / `error` / `ping`，断线可重连回放 |

- **生命周期与事件转发分离**：任务创建后立即注册内部生命周期监听器——状态推进（QUEUED→RUNNING→DONE/ERROR）、findings 落库、用量结算、结果写缓存均不依赖客户端订阅；SSE 订阅仅转发事件。客户端不订阅或断线不会阻塞任务完成，随时可通过 `GET /{id}` 轮询或重新订阅（终态回放）获取结果。
- **缓存命中**：`contentHash = SHA-256(请求内容 + 生效规则 + 阈值 + 模型)`，命中 `ReviewCacheService` 时不调用 Agent，直接落库 DONE，跳过用量结算（未实际产生消耗）与缓存回写。
- **summary 由 findings 统计生成**（表结构无此字段）：如「共发现 2 个问题（1 严重 / 1 提示）」，无问题为「未发现问题」。
- **SSE 鉴权**：浏览器 `EventSource` 无法自定义请求头，`JwtAuthFilter` 仅对 `/stream` 结尾路径接受 `?access_token=<JWT>`，其他路径忽略 query 令牌（仍要求 `Authorization` 头）。
- **用户隔离**：他人任务与不存在任务统一返回 2004，不暴露存在性；列表仅返回本人任务。
- **错误映射**：参数非法 2001（trigger / 阈值 / selection 范围 / files 数量 1~20）；仓库不存在或不属于当前用户 2004；Agent 服务异常按 `AgentGatewayException.code` 映射到既有错误码，未知码兜底 4001。
- **网关装配**：`AgentGatewayConfig` 按 `crc.agent.mock`（默认 true，`AGENT_MOCK` 可覆盖）装配模块 C 的 `MockAgentGateway`（约 1.6s 走完 5 阶段 + 2 条示例 findings）；接入真实 Agent 时由模块 C 提供 `mock=false` 的实现。SSE 超时 `crc.review.sse-timeout-ms` 默认 300000。

**测试**：22 个新增用例——`ReviewServiceTest`（缓存命中/未命中、越权 2004、参数校验、gateway 异常映射、详情与摘要、列表分页过滤、SSE 终态回放）、`ReviewControllerTest`（契约形状与校验）、`ReviewFlowIntegrationTest`（202 创建→SSE stage/finding/done→落库详情→列表→用量 1500 tokens→迟到订阅回放→query 令牌仅 stream 生效→不订阅也完成落库→跨用户隔离，H2 + MockAgentGateway）、`JwtAuthFilterTest` 增补（query 令牌仅 `/stream` 路径生效）。

## B2-8 接口自测集合

**Postman/Apifox 集合**：`server/postman/codereview-server.postman_collection.json`（Postman v2.1，Apifox 可直接导入），5 个文件夹 / 24 个请求，覆盖全部 REST 接口与关键负向契约：

- **01 健康检查**：actuator UP（Redis 软依赖不参与判定）；
- **02 认证**：登录成功（自动保存 `{{token}}`）与失败 1005、设备令牌创建→列表（脱敏断言）→ me（JWT / DEVICE_TOKEN）→ 吊销 → 1002、未认证 1001；
- **03 规则**：创建 / 列表包含 / 选择性更新（禁用+调级）/ 重名 2001 / 删除 / 删除后 2004；
- **04 评审**：202 创建 → SSE stage/finding/done → 详情 DONE（findings=2、summary、usage 1200/300）→ 列表 → files 空 2001 → 不存在 2004；
- **05 用量**：聚合形状 + 结算断言（requests≥1、tokens≥1500）、from>to 2001。

**运行方式**：启动后端后按 01→05 顺序运行（Collection Runner / Apifox 测试场景）；默认 `baseUrl=http://127.0.0.1:8081`、账号 `admin / admin123`（集合变量可覆盖）。断言基于 Mock 网关固定输出（约 1.6s 完成；SSE 请求阻塞至 done），接入真实 Agent 后需调整 findings=2 / usage=1200/300 两条断言。真实环境（MySQL + MockAgentGateway）回放 26/26 断言通过，连续两轮运行均通过。

**契约示例反序列化**：`ContractExampleDeserializationTest` 校验 `shared/contracts/examples` 下 `review-create-request.json` / `finding-example.json` 可被服务端 DTO 与网关模型反序列化并通过 Bean Validation，防契约漂移；CI 侧亦可运行 `shared/contracts/validate_contracts.py`。

## 启动与自测

```bash
cd server
./mvnw test                  # 单元测试（当前 157 个用例，H2，无需 MySQL/Redis）
./mvnw spring-boot:run       # 端口 8081，需本地 MySQL；Redis 可选（不可用时缓存/限流自动降级）
                             # 健康检查 http://127.0.0.1:8081/actuator/health
./mvnw package               # 产出 target/codereview-server.jar
```

运行环境变量见仓库根目录 `.env.example`（`SERVER_PORT`、`DB_*`、`REDIS_*`、`JWT_SECRET` 等）；测试使用 `test` 档（`src/test/resources/application-test.yml`，H2 内存库）。

## 关键约定

- 统一响应体 `{code, message, data}`；错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统；
- 控制器统一返回 `ApiResponse`，业务失败抛 `BizException`，不要手工拼错误 JSON；
- 数据库表结构见架构说明书 4.6 节（7 张表）；**任何 SQL 变更必须同时更新 `schema.sql` 与 `schema-h2.sql`**，`SchemaConsistencyTest` 会拦截两套 DDL 漂移；
- 鉴权：Web 用 JWT、插件用设备令牌，统一 `Authorization: Bearer <token>`；新增接口默认受保护，确需公开的路径加入 `crc.auth.exclude-paths`；
- `data.sql` 只允许追加幂等语句（`INSERT IGNORE`），不得包含无条件 `UPDATE` / `DELETE`；
- Redis 键规范：`cr:cache:review:{hash}`、`cr:task:{id}:status`、`cr:sse:{taskId}`、`cr:ratelimit:{userId}`；
- Redis 使用约定：键必须带 `cr:` 前缀与 TTL（限流键 TTL=窗口长度）；所有 Redis 调用必须 catch 连接异常并降级，不得让 Redis 故障击穿主链路；
- 内部调用 Agent 服务携带 `INTERNAL_TOKEN`。

## 提交前自测

- `./mvnw test` 通过；
- 接口自测集合：导入 `server/postman/codereview-server.postman_collection.json` 全量运行通过（或按改动范围运行对应文件夹；需本地后端已启动）；
- 契约变更时同步更新 `shared/contracts/examples`（`ContractExampleDeserializationTest` 会拦截漂移）；
- 涉及 SQL 变更时提交迁移脚本与说明。
