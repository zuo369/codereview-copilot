package cn.csu.crc.config;

import cn.csu.crc.common.web.TraceIdFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置。
 *
 * <p>跨域仅对 {@code /api/**} 开放，允许来源由 {@code crc.cors.allowed-origin-patterns} 控制，
 * 默认放行本地 Web 开发端口（Vite 5173）；插件侧为 Node/Java HTTP 客户端，不受浏览器同源策略限制。</p>
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final String[] allowedOriginPatterns;

    public WebMvcConfig(
            @Value("${crc.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}") String[] allowedOriginPatterns) {
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOriginPatterns)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders(TraceIdFilter.TRACE_ID_HEADER)
                .allowCredentials(true)
                .maxAge(3600);
    }
}
