# SSE 事件协议 v1.0

适用端点：

- 对外：`GET /api/v1/reviews/{id}/stream`、`GET /api/v1/scans/{id}/stream`（后端 :8081）
- 内部：`GET /internal/v1/reviews/{agentTaskId}/stream`、`GET /internal/v1/scans/{agentScanId}/stream`（Agent 服务 :8000，仅后端消费）

事件流自任务开始推送，直到收到 `done` 或 `error` 后连接关闭。服务端每 15s 发送 `ping` 心跳保活。

## 事件类型

### stage — 阶段进度

```
event: stage
data: {"stage":"CONTEXT_BUILD","progress":15,"detail":"构建仓库知识图谱"}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| stage | string | 阶段枚举，见下表 |
| progress | integer | 0-100 总进度 |
| detail | string | 面向用户的中文说明 |

**stage 枚举**：

```
QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE → DONE / ERROR
```

### finding — 单条评审意见（可多次推送，实现流式回显）

```
event: finding
data: {"filePath":"src/a.ts","startLine":12,"endLine":12,"severity":"MAJOR","category":"BUG","title":"空指针风险","message":"……","suggestion":"……","agentSource":"review-agent"}
```

字段定义以 `review.schema.json` 的 `Finding` 为准。

### done — 任务完成

```
event: done
data: {"reviewId":101,"summary":"共发现 5 个问题（1 阻断 / 2 严重 / 2 提示）","usage":{"promptTokens":3200,"completionTokens":850,"cost":0.12,"durationMs":18500}}
```

字段定义以 `review.schema.json` 的 `ReviewResult` 为准。收到 `done` 后客户端应主动关闭连接。

### error — 任务失败

```
event: error
data: {"code":4201,"message":"模型服务超时，请稍后重试"}
```

错误码分段：`1xxx` 认证、`2xxx` 参数、`3xxx` 任务、`4xxx` 模型服务、`5xxx` 系统。

### ping — 心跳（每 15s）

```
event: ping
data: {}
```

## 客户端约定

- 断线后自动重连 1 次；仍失败则降级为轮询 `GET /api/v1/reviews/{id}`；
- 收到未知事件类型应忽略并记录日志，不得崩溃；
- 收到 `done` / `error` 后主动关闭 `EventSource` / 连接。
