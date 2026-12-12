package cn.csu.crc.common.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SlidingWindowRateLimiter 单元测试：脚本返回值映射、键前缀、fail-open。
 */
@ExtendWith(MockitoExtension.class)
class SlidingWindowRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private SlidingWindowRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new SlidingWindowRateLimiter(redisTemplate);
    }

    @Test
    void shouldAllowWhenScriptReturnsOne() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);

        assertThat(rateLimiter.tryAcquire("42", 5, Duration.ofSeconds(60))).isTrue();
    }

    @Test
    void shouldDenyWhenScriptReturnsZero() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(0L);

        assertThat(rateLimiter.tryAcquire("42", 5, Duration.ofSeconds(60))).isFalse();
    }

    @Test
    void shouldFailOpenWhenRedisUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThat(rateLimiter.tryAcquire("42", 5, Duration.ofSeconds(60))).isTrue();
    }

    @Test
    void shouldPassPrefixedKeyAndWindowArgs() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);

        rateLimiter.tryAcquire("42", 5, Duration.ofSeconds(60));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate).execute(any(RedisScript.class), keysCaptor.capture(),
                any(), any(), any(), any());
        assertThat(keysCaptor.getValue()).containsExactly("cr:ratelimit:42");

        ArgumentCaptor<Object> argCaptor = ArgumentCaptor.forClass(Object.class);
        verify(redisTemplate).execute(any(RedisScript.class), anyList(),
                argCaptor.capture(), argCaptor.capture(), argCaptor.capture(), argCaptor.capture());
        List<Object> args = argCaptor.getAllValues();
        assertThat(Long.parseLong((String) args.get(0))).isPositive();
        assertThat(args.get(1)).isEqualTo("60000");
        assertThat(args.get(2)).isEqualTo("5");
        assertThat((String) args.get(3)).contains(":");
    }
}
