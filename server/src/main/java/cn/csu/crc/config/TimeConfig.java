package cn.csu.crc.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 时间源配置。
 *
 * <p>统一注入 {@link Clock}，便于测试中用固定时钟构造过期/未过期令牌，避免 Thread.sleep。</p>
 */
@Configuration
public class TimeConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
