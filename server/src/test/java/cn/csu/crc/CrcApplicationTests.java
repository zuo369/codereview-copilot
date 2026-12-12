package cn.csu.crc;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 应用上下文加载冒烟测试：验证包扫描、配置类、线程池等 Bean 可正常装配。
 *
 * <p>使用 test 档（H2 内存库），保证 CI 与本地无 MySQL 时测试可独立运行。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class CrcApplicationTests {

    @Test
    void contextLoads() {
    }
}
