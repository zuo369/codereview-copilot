package cn.csu.crc.common.ratelimit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 基于 Redis ZSet 的滑动窗口限流器，键 {@code cr:ratelimit:{userId}}。
 *
 * <p>Lua 脚本原子完成：清理窗口外成员 → 计数 → 未达上限则记录本次请求并刷新 TTL。
 * 成员取 {@code 时间戳:随机数} 避免同毫秒冲突。</p>
 *
 * <p>Redis 不可用时 <b>fail-open 放行</b>（可用性优先于限流），降级与恢复各记一条日志。</p>
 */
@Slf4j
@Component
public class SlidingWindowRateLimiter {

    public static final String KEY_PREFIX = "cr:ratelimit:";

    private static final RedisScript<Long> SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            local count = redis.call('ZCARD', key)
            if count < limit then
              redis.call('ZADD', key, now, ARGV[4])
              redis.call('PEXPIRE', key, window)
              return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /** 当前是否处于 Redis 不可用降级态（用于降级/恢复只记一次日志）。 */
    private final AtomicBoolean degraded = new AtomicBoolean(false);

    public SlidingWindowRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 尝试获取一次通行额度。
     *
     * @param key    业务维度标识（通常为 userId）
     * @param limit  窗口内最大请求数
     * @param window 窗口长度
     * @return true 放行；false 超限；Redis 不可用恒为 true（fail-open）
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        long now = System.currentTimeMillis();
        String member = now + ":" + ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE);
        try {
            Long allowed = redisTemplate.execute(SCRIPT, List.of(KEY_PREFIX + key),
                    String.valueOf(now), String.valueOf(window.toMillis()),
                    String.valueOf(limit), member);
            if (degraded.compareAndSet(true, false)) {
                log.info("Redis 限流已恢复");
            }
            return allowed == null || allowed == 1L;
        } catch (DataAccessException e) {
            if (degraded.compareAndSet(false, true)) {
                log.warn("Redis 不可用，限流降级为放行（fail-open）: {}", e.getMessage());
            }
            return true;
        }
    }
}
