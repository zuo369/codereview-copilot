package cn.csu.crc.scan;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * scan 模块装配：{@code crc.scan.gateway} 选择扫描网关实现。
 *
 * <ul>
 *   <li>{@code mock}（默认）—— 联调/演示，内存模拟 Agent 扫描时序；</li>
 *   <li>{@code agent} —— 真实 Agent 服务（内部 HTTP + SSE，配置见 {@code crc.agent.*}）。</li>
 * </ul>
 *
 * <p>持久化存储由模块 B 接入时替换 {@link InMemoryScanService} 的存储实现。
 */
@Configuration
public class ScanConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.scan.gateway", havingValue = "mock", matchIfMissing = true)
    public MockScanGateway mockScanGateway() {
        return new MockScanGateway();
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.scan.gateway", havingValue = "agent")
    public AgentScanClient agentScanClient(
            @Value("${crc.agent.base-url:http://127.0.0.1:8000}") String baseUrl,
            @Value("${crc.agent.internal-token:dev-internal-token}") String internalToken) {
        return new AgentScanClient(baseUrl, internalToken);
    }

    @Bean
    public ScanService scanService(ScanGateway scanGateway) {
        return new InMemoryScanService(scanGateway);
    }
}
