package cn.csu.crc.auth.security;

import cn.csu.crc.auth.service.AuthService;
import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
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

/**
 * 认证过滤器：解析 {@code Authorization: Bearer <token>}。
 *
 * <p>支持两种令牌：Web 端 JWT 与插件设备令牌（{@code crc_} 前缀，按哈希查库）。
 * 校验通过后写入 {@link UserContext}，请求结束清理；失败按统一响应体直接返回
 * 1001（缺失）/1002（无效）/1003（过期），HTTP 状态取 {@link ErrorCode#getHttpStatus()}。</p>
 *
 * <p>白名单路径见 {@code crc.auth.exclude-paths}；CORS 预检请求直接放行。
 * SSE 端点（路径以 {@code /stream} 结尾）额外接受 {@code ?access_token=} 传递令牌
 * （浏览器 EventSource 无法自定义请求头），其他端点仅以 Authorization 头为准。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final AuthService authService;
    private final AuthProperties authProperties;
    private final ObjectMapper objectMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public JwtAuthFilter(JwtService jwtService,
                         AuthService authService,
                         AuthProperties authProperties,
                         ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.authService = authService;
        this.authProperties = authProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (CorsUtils.isPreFlightRequest(request) || isExcluded(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = resolveToken(request);
        if (token == null) {
            writeError(response, ErrorCode.UNAUTHORIZED);
            return;
        }

        try {
            UserContext.set(resolve(token));
            filterChain.doFilter(request, response);
        } catch (BizException e) {
            writeError(response, e.getErrorCode());
        } finally {
            UserContext.clear();
        }
    }

    /** 优先 Authorization 头；仅 SSE 流路径（EventSource 无法自定义头）接受 ?access_token=。 */
    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(AUTH_HEADER);
        if (header != null && header.startsWith(BEARER_PREFIX) && header.length() > BEARER_PREFIX.length()) {
            return header.substring(BEARER_PREFIX.length()).trim();
        }
        if (request.getRequestURI().endsWith("/stream")) {
            String queryToken = request.getParameter("access_token");
            if (queryToken == null || queryToken.isBlank()) {
                // 兼容 A 端 useSse 现有实现（?token=），不影响本端 ?access_token= 约定
                queryToken = request.getParameter("token");
            }
            if (queryToken != null && !queryToken.isBlank()) {
                return queryToken.trim();
            }
        }
        return null;
    }

    private AuthPrincipal resolve(String token) {
        if (token.startsWith(AuthService.DEVICE_TOKEN_PREFIX)) {
            return authService.resolveDeviceToken(token);
        }
        JwtService.JwtPayload payload = jwtService.parse(token);
        return new AuthPrincipal(payload.userId(), payload.username(), AuthPrincipal.AuthType.JWT);
    }

    private boolean isExcluded(HttpServletRequest request) {
        String path = request.getRequestURI();
        return authProperties.getExcludePaths().stream().anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.getHttpStatus().value());
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(), ApiResponse.fail(errorCode));
    }
}
