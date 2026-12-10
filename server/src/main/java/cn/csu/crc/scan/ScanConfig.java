package cn.csu.crc.scan;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * scan 模块装配（骨架阶段默认 mock 网关，与 gateway 模块的装配约定一致）。
 *
 * <p>真实 Agent 扫描实现就绪后新增 {@code crc.scan.gateway=agent} 分支；
 * 持久化存储由模块 B 接入时替换 {@link InMemoryScanService} 的存储实现。
 */
@Configuration
public class ScanConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "crc.scan.gateway", havingValue = "mock", matchIfMissing = true)
    public MockScanGateway mockScanGateway() {
        return new MockScanGateway();
    }

    @Bean
    public ScanService scanService(ScanGateway scanGateway) {
        return new InMemoryScanService(scanGateway);
    }
}
