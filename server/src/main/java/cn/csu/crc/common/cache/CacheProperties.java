package cn.csu.crc.common.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 缓存相关配置（{@code crc.cache.*}）。
 */
@Component
@ConfigurationProperties(prefix = "crc.cache")
public class CacheProperties {

    /** 评审结果缓存 TTL（小时），默认 24。 */
    private long reviewTtlHours = 24;

    public long getReviewTtlHours() {
        return reviewTtlHours;
    }

    public void setReviewTtlHours(long reviewTtlHours) {
        this.reviewTtlHours = reviewTtlHours;
    }
}
