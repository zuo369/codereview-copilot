package cn.csu.crc.config;

import cn.csu.crc.gateway.AgentClient;
import cn.csu.crc.gateway.AgentGateway;
import cn.csu.crc.gateway.mock.MockAgentGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Agent 网关装配（C1-2）：按 {@code crc.agent.mock} 切换实现。
 *
 * <p>{@code crc.agent.mock=true}（默认）使用内存 {@link MockAgentGateway}，
 * 事件时序与真实 SSE 一致；联调真实 Agent 服务时设 {@code AGENT_MOCK=false}，
 * 装配 {@link AgentClient}（内部 HTTP 提交 + SSE 消费，指向 {@code crc.agent.base-url}）。
 * 接口契约见 gateway/README.md。</p>
 */
@Configuration
public class AgentGatewayConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.agent.mock", havingValue = "true", matchIfMissing = true)
    public AgentGateway mockAgentGateway() {
        return new MockAgentGateway();
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.agent.mock", havingValue = "false")
    public AgentGateway agentClientGateway(
            @Value("${crc.agent.base-url:http://127.0.0.1:8000}") String baseUrl,
            @Value("${crc.agent.internal-token:dev-internal-token}") String internalToken) {
        return new AgentClient(baseUrl, internalToken);
    }
}
