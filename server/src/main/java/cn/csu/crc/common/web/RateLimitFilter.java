package cn.csu.crc.common.web;

import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.ratelimit.RateLimitProperties;
import cn.csu.crc.common.ratelimit.SlidingWindowRateLimiter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * 按用户滑动窗口限流过滤器，在认证过滤器（order = HIGHEST+10）之后执行。
 *
 * <p>仅对已认证请求限流（登录等白名单跳过）；超限返回 429 + 错误码 2006 的统一响应体，
 * 并携带 {@code Retry-After} 提示重试秒数。限流键 {@code cr:ratelimit:{userId}}。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

    private final SlidingWindowRateLimiter rateLimiter;
    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public RateLimitFilter(SlidingWindowRateLimiter rateLimiter,
                           RateLimitProperties properties,
                           ObjectMapper objectMapper) {
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        AuthPrincipal principal = UserContext.get();
        if (!properties.isEnabled() || principal == null
                || CorsUtils.isPreFlightRequest(request) || isExcluded(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean allowed = rateLimiter.tryAcquire(String.valueOf(principal.userId()),
                properties.getMaxRequests(), Duration.ofSeconds(properties.getWindowSeconds()));
        if (!allowed) {
            writeRateLimited(response, principal);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean isExcluded(HttpServletRequest request) {
        String path = request.getRequestURI();
        return properties.getExcludePaths().stream().anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private void writeRateLimited(HttpServletResponse response, AuthPrincipal principal) throws IOException {
        response.setStatus(ErrorCode.RATE_LIMITED.getHttpStatus().value());
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Retry-After", String.valueOf(properties.getWindowSeconds()));
        objectMapper.writeValue(response.getWriter(), ApiResponse.fail(ErrorCode.RATE_LIMITED));
        logger.warn("限流触发 userId=" + principal.userId());
    }
}
