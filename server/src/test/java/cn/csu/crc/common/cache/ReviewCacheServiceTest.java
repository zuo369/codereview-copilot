package cn.csu.crc.common.cache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ReviewCacheService 单元测试：键前缀、TTL、命中/未命中、Redis 故障降级。
 */
@ExtendWith(MockitoExtension.class)
class ReviewCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private CacheProperties cacheProperties;

    private ReviewCacheService cacheService;

    @BeforeEach
    void setUp() {
        cacheProperties = new CacheProperties();
        cacheService = new ReviewCacheService(redisTemplate, cacheProperties);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    void hashOfShouldBeStableSha256Hex() {
        String first = cacheService.hashOf("{diff}");
        String second = cacheService.hashOf("{diff}");
        String other = cacheService.hashOf("{diff2}");

        assertThat(first).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(second).isEqualTo(first);
        assertThat(other).isNotEqualTo(first);
    }

    @Test
    void getShouldReturnCachedJson() {
        when(valueOps.get("cr:cache:review:abc")).thenReturn("{\"summary\":\"ok\"}");

        assertThat(cacheService.get("abc")).contains("{\"summary\":\"ok\"}");
    }

    @Test
    void getShouldReturnEmptyOnMiss() {
        when(valueOps.get("cr:cache:review:missing")).thenReturn(null);

        assertThat(cacheService.get("missing")).isEmpty();
    }

    @Test
    void putShouldUseConfiguredTtl() {
        cacheProperties.setReviewTtlHours(6);

        cacheService.put("abc", "{}");

        verify(valueOps).set("cr:cache:review:abc", "{}", Duration.ofHours(6));
    }

    @Test
    void getShouldDegradeToEmptyWhenRedisDown() {
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cacheService.get("abc")).isEmpty();
    }

    @Test
    void putShouldNotThrowWhenRedisDown() {
        doThrow(new RedisConnectionFailureException("down")).when(valueOps).set(anyString(), anyString(), any(Duration.class));

        assertThatCode(() -> cacheService.put("abc", "{}")).doesNotThrowAnyException();
    }

    @Test
    void evictShouldDeleteKey() {
        cacheService.evict("abc");

        verify(redisTemplate).delete("cr:cache:review:abc");
    }
}
