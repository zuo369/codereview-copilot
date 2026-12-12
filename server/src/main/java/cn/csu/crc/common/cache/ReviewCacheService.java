package cn.csu.crc.common.cache;

import cn.csu.crc.auth.security.TokenHasher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * 评审结果缓存：键 {@code cr:cache:review:{contentHash}}，值为评审结果 JSON，TTL 默认 24h。
 *
 * <p>缓存键由请求内容（diff + 上下文）的 SHA-256 得到，相同内容命中同一结果。
 * Redis 不可用时读按未命中、写静默丢弃，保证主链路可用（fail-open）。</p>
 */
@Slf4j
@Service
public class ReviewCacheService {

    public static final String KEY_PREFIX = "cr:cache:review:";

    private final StringRedisTemplate redisTemplate;

    private final CacheProperties cacheProperties;

    public ReviewCacheService(StringRedisTemplate redisTemplate, CacheProperties cacheProperties) {
        this.redisTemplate = redisTemplate;
        this.cacheProperties = cacheProperties;
    }

    /** 内容哈希（SHA-256 hex，64 字符），作为缓存键后缀。 */
    public String hashOf(String content) {
        return TokenHasher.sha256Hex(content);
    }

    /** 读取缓存；未命中或 Redis 不可用时返回 empty。 */
    public Optional<String> get(String contentHash) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(KEY_PREFIX + contentHash));
        } catch (DataAccessException e) {
            log.warn("Redis 不可用，评审缓存读取降级为未命中: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** 写入缓存（TTL 取 {@code crc.cache.review-ttl-hours}）；Redis 不可用时静默跳过。 */
    public void put(String contentHash, String json) {
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + contentHash, json,
                    Duration.ofHours(cacheProperties.getReviewTtlHours()));
        } catch (DataAccessException e) {
            log.warn("Redis 不可用，评审缓存写入跳过: {}", e.getMessage());
        }
    }

    /** 主动失效（如规则变更导致缓存结果过期时调用）。 */
    public void evict(String contentHash) {
        try {
            redisTemplate.delete(KEY_PREFIX + contentHash);
        } catch (DataAccessException e) {
            log.warn("Redis 不可用，评审缓存失效跳过: {}", e.getMessage());
        }
    }
}
