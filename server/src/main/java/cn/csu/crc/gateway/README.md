# gateway — 模块 C：模型服务调用网关

`AgentGateway` 接口与实现（任务 C1-2），是**模块 B 的 `review` 模块与 Python Agent 服务之间的唯一边界**。

## 文件说明

| 文件 | 作用 |
| --- | --- |
| `AgentGateway.java` | 接口：`submitReview` / `subscribeEvents` / `fetchResult` |
| `AgentEventListener.java` | 事件回调：`onStage` / `onFinding` / `onDone` / `onError` / `onPing` |
| `AgentGatewayException.java` | 网关异常，`code` 对齐契约错误码分段（3xxx 任务、4xxx 模型服务…） |
| `model/` | 与契约字段一一对应的 Java record（请求、事件、结果） |
| `AgentClient.java` | 真实实现：内部 HTTP 提交 + SSE 消费 + 结果拉取（C1-2） |
| `mock/MockAgentGateway.java` | 内存 mock 实现（时序与真实 SSE 一致，约 1.6s 走完全流程） |

## 模块 B 接入方式

1. server 工程初始化后装配 mock（`crc.agent.mock=true` 阶段）：

```java
@Configuration
public class AgentGatewayConfig {
    @Bean(destroyMethod = "shutdown")
    public AgentGateway agentGateway() {
        return new MockAgentGateway();
    }
}
```

2. `review` 模块面向接口编程，用法示意：

```java
String agentTaskId = agentGateway.submitReview(request);
agentGateway.subscribeEvents(agentTaskId, new AgentEventListener() {
    @Override public void onStage(AgentStageEvent event)       { /* 转发 SseEmitter */ }
    @Override public void onFinding(AgentFinding finding)      { /* 转发 + 暂存 */ }
    @Override public void onDone(AgentReviewResult result)     { /* 落库 + 结算 usage */ }
    @Override public void onError(AgentErrorEvent error)       { /* 转发错误 + 标记失败 */ }
});
```

3. 真实实现 `AgentClient`（C1-2 已交付）：内部 HTTP 提交（指数退避重试，4xx 不重试）
   + SSE 消费（stage/finding/done/error/ping，迟到订阅从头回放）+ 结果拉取
   （404→3001 / 409→3002）；由 `AgentGatewayConfig` 按 `crc.agent.mock` 切换：

```yaml
crc:
  agent:
    mock: false                                        # true（默认）= MockAgentGateway
    base-url: http://127.0.0.1:8000                    # Agent 服务地址（AGENT_BASE_URL）
    internal-token: dev-internal-token                 # 内部调用令牌（INTERNAL_TOKEN）
```

## 约定

- 契约唯一事实来源：`shared/contracts/`（事件协议 `sse-events.md`、报文 `review.schema.json`）；
- 事件回调运行在网关内部线程，监听器实现不得阻塞；
- `reviewId` 在 Agent 侧固定为占位值 `0`，由后端落库时替换为自身 reviewId。
