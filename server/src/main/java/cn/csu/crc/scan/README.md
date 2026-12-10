# scan — 模块 C：扫描任务、进度、报告聚合

任务 C3-1。项目级扫描（说明书流程二，异步长任务）：

```
POST /api/v1/scans          创建扫描任务（仓库地址、分支、增量/全量），返回 {scanId, streamUrl}
GET  /api/v1/scans/{id}     扫描进度与报告摘要（轮询降级用）
GET  /api/v1/scans/{id}/stream   SSE 订阅进度（stage / done / error）
```

## 状态机

```
QUEUED → CONTEXT_BUILD → ANALYZING → REPORTING → DONE
   └────────────── 任意非终态 → FAILED ──────────────┘
```

- 迁移由 `ScanTask` 强制校验，非法迁移抛 `IllegalStateException`（内部错误）；
- 阶段推进由 Agent 扫描网关事件驱动（阶段名与 `ScanStatus` 枚举一致）。

## 文件说明

| 文件 | 作用 |
| --- | --- |
| `ScanStatus.java` | 状态机枚举与合法迁移校验 |
| `ScanTask.java` | 领域对象：状态推进、事件日志（迟到订阅回放）、监听器广播 |
| `ScanReportAggregator.java` | 报告聚合：按文件 / 类别 / 严重级别计数 + 一句话摘要（纯函数） |
| `ScanService.java` / `InMemoryScanService.java` | 服务接口与内存骨架实现（存储层待模块 B 持久化） |
| `ScanGateway.java` / `MockScanGateway.java` | Agent 扫描接口抽象与 mock（对齐 `POST /internal/v1/scans`） |
| `ScanEventListener.java` | 事件回调：`onStage` / `onDone(report)` / `onError(code, message)` |
| `ScanController.java` | REST + SSE 端点，错误码 3001（不存在）/ 2001（参数） |
| `ScanConfig.java` | 装配：`crc.scan.gateway=mock`（默认）装配 mock 网关 |
| `model/` | 请求、阶段事件、报告、任务视图 record |

## 与 Agent 服务的关系

- 后端经 `ScanGateway` 调用 Agent `POST /internal/v1/scans`（Agent 侧当前为 501 占位，
  扫描编排与接口落地属于 C3-1 后半程）；
- Agent 推送的阶段事件（stage / done / error）语义与评审 SSE 一致，done 携带完整问题列表；
- 真实实现（HTTP + SSE 消费、超时重试）参照 `gateway/` 的 AgentClient 方案补入，
  届时新增 `crc.scan.gateway=agent` 分支并在 `ScanConfig` 中切换。

## 模块 B 接入注意

- 持久化：扫描任务表与 Redis 任务态接入后，用持久化实现替换 `InMemoryScanService` 的存储；
- 统一响应体 `{code, message, data}` 由 common 包的全局包装接入（当前直接返回业务 JSON）；
- 鉴权：`/api/v1/scans` 应纳入 JWT 拦截器（B 的 config 包就绪后接入）。

## 自测

```bash
cd server
mvn test   # 20 个用例：状态机 6 / 聚合 4 / 服务全链路 5 / REST+SSE 5
```

真实启动冒烟（mock 网关 200ms/阶段，全流程约 1s）：

```bash
mvn spring-boot:run
# POST http://127.0.0.1:8081/api/v1/scans  {"repositoryUrl":"https://github.com/x/y.git","mode":"FULL"}
# curl -N http://127.0.0.1:8081/api/v1/scans/{scanId}/stream
```
