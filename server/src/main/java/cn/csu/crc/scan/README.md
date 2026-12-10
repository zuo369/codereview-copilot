# scan — 模块 C：扫描任务、进度、报告聚合

任务 C3-1。项目级扫描（说明书流程二，异步长任务）：

```
POST /api/v1/scans          创建扫描任务（仓库地址、分支、增量/全量），返回 {scanId, streamUrl}
GET  /api/v1/scans?page=&pageSize=   任务分页列表（最新在前，前端列表页用）
GET  /api/v1/scans/{id}     扫描进度与报告摘要（轮询降级用）
GET  /api/v1/scans/{id}/stream   SSE 订阅进度（stage / done / error）
```

## 状态机

```
QUEUED → CONTEXT_BUILD → ANALYZING → REPORTING → DONE
   └────────────── 任意非终态 → FAILED ──────────────┘
```

- 迁移由 `ScanTask` 强制校验，非法迁移抛 `IllegalStateException`（内部错误）；
- 阶段推进由 Agent 扫描网关事件驱动（阶段名与 `ScanStatus` 枚举一致）；
- 同阶段事件视为进度细化：progress 前移时更新并派发，未前移（如 Agent 回放 QUEUED）幂等忽略。

## 文件说明

| 文件 | 作用 |
| --- | --- |
| `ScanStatus.java` | 状态机枚举与合法迁移校验 |
| `ScanTask.java` | 领域对象：状态推进、事件日志（迟到订阅回放）、监听器广播 |
| `ScanReportAggregator.java` | 报告聚合：按文件 / 类别 / 严重级别计数 + 一句话摘要（纯函数） |
| `ScanService.java` / `InMemoryScanService.java` | 服务接口与内存骨架实现（存储层待模块 B 持久化） |
| `ScanGateway.java` / `MockScanGateway.java` | Agent 扫描接口抽象与 mock（对齐 `POST /internal/v1/scans`） |
| `AgentScanClient.java` | 真实 Agent 网关：内部 HTTP 提交（5xx 退避重试 3 次）+ SSE 消费（stage → done 聚合，ping 忽略） |
| `ScanEventListener.java` | 事件回调：`onStage` / `onDone(report)` / `onError(code, message)` |
| `ScanController.java` | REST + SSE 端点，错误码 3001（不存在）/ 2001（参数）；`mode` 忽略大小写（兼容前端 `incremental`/`full`） |
| `ScanConfig.java` | 装配：`crc.scan.gateway=mock`（默认）/ `agent`（真实 Agent 服务） |
| `model/` | 请求、阶段事件、报告、任务视图 record |

## 与 Agent 服务的关系

- 后端经 `ScanGateway` 调用 Agent 内部接口（已实现，C3-1 后半程）：
  - `POST /internal/v1/scans` 提交扫描（返回 `agentScanId`）；
  - `GET /internal/v1/scans/{id}/stream` 消费 SSE（stage / done / error）；
- done 事件携带原始 findings 列表，聚合与摘要由本模块 `ScanReportAggregator` 完成（同一契约）；
- 网关切换：`crc.scan.gateway=agent`（默认 `mock`），配置项：

```yaml
crc:
  agent:
    base-url: http://127.0.0.1:8000   # Agent 服务内部地址
    internal-token: ${INTERNAL_TOKEN:dev-internal-token}  # 与 Agent 服务 INTERNAL_TOKEN 一致
```

- `AgentScanClient` 固定 HTTP/1.1（JDK HttpClient 默认 h2c upgrade 与 uvicorn 组合会丢请求体）；
- 监听器回调异常与迟到/重复阶段事件均被隔离，不影响 SSE 消费线程与状态机。

## 模块 B 接入注意

- 持久化：扫描任务表与 Redis 任务态接入后，用持久化实现替换 `InMemoryScanService` 的存储；
- 统一响应体 `{code, message, data}` 由 common 包的全局包装接入（当前直接返回业务 JSON）；
- 鉴权：`/api/v1/scans` 应纳入 JWT 拦截器（B 的 config 包就绪后接入）。

## 与前端（模块 A）联调差异（待统一）

列表分页结构 `{list, total, page, pageSize}` 已对齐；以下差异随持久化模型统一后同步契约
（说明书 + shared/contracts）：

- 任务标识：前端 `ScanTask.id: number` vs 后端 `scanId: String`（UUID hex）；
- 报告聚合：后端 `byFile / byCategory / bySeverity`（Map）vs 前端 `fileStats / categoryStats / severityStats`（列表）；
- 时间字段：前端期望 `createdAt / finishedAt`（ISO），后端视图当前未暴露；
- `mode`：前端小写 `incremental` / `full`，后端已忽略大小写兼容（写入契约时可统一为小写）。

## 自测

```bash
cd server
mvn test   # 30 个用例：状态机 6 / 聚合 4 / 服务全链路 8 / REST+SSE 8 / AgentScanClient 4
```

真实启动冒烟：

```bash
# mock 网关（默认，约 1s 完成）
mvn spring-boot:run
# 真实 Agent 链路（需先在 agent-service 启动 uvicorn:8000）
$env:CRC_SCAN_GATEWAY="agent"; mvn spring-boot:run
# POST http://127.0.0.1:8081/api/v1/scans  {"repositoryUrl":"https://github.com/x/y.git","mode":"FULL"}
# curl -N http://127.0.0.1:8081/api/v1/scans/{scanId}/stream
```
