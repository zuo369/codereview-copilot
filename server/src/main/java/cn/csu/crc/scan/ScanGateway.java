package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;

/**
 * Agent 服务扫描接口网关（模块 C 提供实现）。
 *
 * <p>对应 Agent 服务内部接口（架构说明书 5.4）：
 * <ul>
 *   <li>提交扫描任务：{@code POST /internal/v1/scans}（Agent 侧当前为 501 占位，
 *       C3-1 后半程与 Agent 扫描编排一并实现）；</li>
 *   <li>阶段事件流：Agent 侧推送 stage / done / error 事件（扫描阶段与
 *       {@link ScanStatus} 枚举同名），done 事件携带完整问题列表。</li>
 * </ul>
 *
 * <p>联调前使用 {@link MockScanGateway}；真实 HTTP + SSE 消费实现待 Agent 侧接口就绪后
 * 参照 {@link cn.csu.crc.gateway.AgentGateway} 的 AgentClient 方案补入。
 */
public interface ScanGateway {

    /**
     * 提交仓库扫描任务。
     *
     * @param request 扫描请求（仓库地址、分支、增量/全量）
     * @return Agent 侧扫描任务 ID
     * @throws RuntimeException 提交失败（网络、鉴权、内部错误等）
     */
    String submitScan(ScanCreateRequest request);

    /**
     * 订阅扫描事件流。迟到订阅者应收到从任务开始以来的完整事件回放。
     *
     * @param agentScanId Agent 侧扫描任务 ID
     * @param listener    事件监听器
     */
    void subscribeEvents(String agentScanId, ScanEventListener listener);
}
