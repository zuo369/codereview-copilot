package cn.csu.crc.config;

import cn.csu.crc.gateway.AgentGateway;
import cn.csu.crc.gateway.mock.MockAgentGateway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Agent 网关装配。
 *
 * <p>联调阶段（默认）使用内存 {@link MockAgentGateway}，事件时序与真实 SSE 一致；
 * 模块 C 的真实 {@code AgentClient} 接入后设 {@code crc.agent.mock=false}，
 * 由模块 C 补充对应实现 Bean（届时本 Bean 自动失效）。接口契约见 gateway/README.md。</p>
 */
@Configuration
public class AgentGatewayConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.agent.mock", havingValue = "true", matchIfMissing = true)
    public AgentGateway agentGateway() {
        return new MockAgentGateway();
    }
}
