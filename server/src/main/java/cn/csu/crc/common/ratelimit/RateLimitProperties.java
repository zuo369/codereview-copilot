package cn.csu.crc.common.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 限流配置（{@code crc.ratelimit.*}），按用户滑动窗口。
 */
@Component
@ConfigurationProperties(prefix = "crc.ratelimit")
public class RateLimitProperties {

    /** 是否启用限流；测试或本地排障可关闭。 */
    private boolean enabled = true;

    /** 窗口内允许的最大请求数。 */
    private int maxRequests = 120;

    /** 窗口长度（秒）。 */
    private int windowSeconds = 60;

    /** 不参与限流的路径（Ant 风格）。 */
    private List<String> excludePaths = new ArrayList<>(List.of(
            "/api/v1/auth/login", "/actuator/**", "/error"));

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxRequests() {
        return maxRequests;
    }

    public void setMaxRequests(int maxRequests) {
        this.maxRequests = maxRequests;
    }

    public int getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(int windowSeconds) {
        this.windowSeconds = windowSeconds;
    }

    public List<String> getExcludePaths() {
        return excludePaths;
    }

    public void setExcludePaths(List<String> excludePaths) {
        this.excludePaths = excludePaths;
    }
}
