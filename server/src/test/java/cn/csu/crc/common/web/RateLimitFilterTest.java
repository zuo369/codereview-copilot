package cn.csu.crc.common.web;

import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.ratelimit.RateLimitProperties;
import cn.csu.crc.common.ratelimit.SlidingWindowRateLimiter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RateLimitFilter 契约测试：放行/超限 429+2006、白名单/未认证/关闭开关跳过限流。
 */
class RateLimitFilterTest {

    private static final Long USER_ID = 42L;

    private SlidingWindowRateLimiter rateLimiter;

    private RateLimitProperties properties;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        rateLimiter = mock(SlidingWindowRateLimiter.class);
        properties = new RateLimitProperties();
        mockMvc = MockMvcBuilders.standaloneSetup(new StubController())
                .addFilters(new RateLimitFilter(rateLimiter, properties, new ObjectMapper()))
                .build();
        UserContext.set(new AuthPrincipal(USER_ID, "user", AuthPrincipal.AuthType.JWT));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void allowedRequestShouldPassThrough() throws Exception {
        when(rateLimiter.tryAcquire(eq("42"), eq(120), eq(Duration.ofSeconds(60)))).thenReturn(true);

        mockMvc.perform(get("/secure"))
                .andExpect(status().isOk());
        verify(rateLimiter).tryAcquire(eq("42"), eq(120), eq(Duration.ofSeconds(60)));
    }

    @Test
    void deniedRequestShouldReturn429With2006() throws Exception {
        when(rateLimiter.tryAcquire(anyString(), anyInt(), any())).thenReturn(false);

        mockMvc.perform(get("/secure"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.code").value(2006));
    }

    @Test
    void disabledShouldSkipLimiter() throws Exception {
        properties.setEnabled(false);

        mockMvc.perform(get("/secure"))
                .andExpect(status().isOk());
        verify(rateLimiter, never()).tryAcquire(anyString(), anyInt(), any());
    }

    @Test
    void excludedPathShouldSkipLimiter() throws Exception {
        mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isOk());
        verify(rateLimiter, never()).tryAcquire(anyString(), anyInt(), any());
    }

    @Test
    void requestWithoutPrincipalShouldSkipLimiter() throws Exception {
        UserContext.clear();

        mockMvc.perform(get("/secure"))
                .andExpect(status().isOk());
        verify(rateLimiter, never()).tryAcquire(anyString(), anyInt(), any());
    }

    @RestController
    static class StubController {

        @GetMapping("/secure")
        String secure() {
            return "ok";
        }

        @GetMapping("/api/v1/auth/login")
        String login() {
            return "login";
        }
    }
}
