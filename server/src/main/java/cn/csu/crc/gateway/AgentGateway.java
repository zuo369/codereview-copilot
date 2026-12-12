package cn.csu.crc.gateway;

import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;

/**
 * Agent 服务调用网关（模块 C 提供实现，模块 B 面向本接口编程）。
 *
 * <p>职责边界：
 * <ul>
 *   <li>提交评审任务到 Python Agent 服务（内部接口 {@code POST /internal/v1/reviews}）；</li>
 *   <li>作为 SSE 客户端消费阶段事件流（{@code GET /internal/v1/reviews/{id}/stream}），
 *       将 stage / finding / done / error 事件回调给监听器；</li>
 *   <li>拉取最终结构化结果（{@code GET /internal/v1/reviews/{id}}）。</li>
 * </ul>
 *
 * <p>事件字段见 {@code shared/contracts/sse-events.md}；联调前使用
 * {@link cn.csu.crc.gateway.mock.MockAgentGateway}，模块 B 无需等待真实 Agent 服务。
 *
 * <p>实现要求：{@link #subscribeEvents} 必须异步派发事件并在调用线程立即返回，
 * 实现方负责超时与重试（契约见架构说明书 5.4 节）。
 */
public interface AgentGateway {

    /**
     * 提交评审任务。
     *
     * @param request 评审请求（字段对齐契约 ReviewCreateRequest）
     * @return Agent 侧任务 ID（agentTaskId）
     * @throws AgentGatewayException 提交失败（错误码分段见契约 ApiResponse）
     */
    String submitReview(AgentReviewRequest request);

    /**
     * 订阅任务阶段事件流。立即返回，事件通过监听器异步回调；
     * 迟到的订阅者应收到从任务开始以来的完整事件回放。
     *
     * @param agentTaskId Agent 侧任务 ID
     * @param listener    事件监听器
     * @throws AgentGatewayException 任务不存在（3001）
     */
    void subscribeEvents(String agentTaskId, AgentEventListener listener);

    /**
     * 拉取任务最终结果。
     *
     * @param agentTaskId Agent 侧任务 ID
     * @return 结构化评审结果（reviewId 由后端转发时替换为自身 reviewId）
     * @throws AgentGatewayException 任务不存在（3001）或尚未完成（3002）
     */
    AgentReviewResult fetchResult(String agentTaskId);
}
