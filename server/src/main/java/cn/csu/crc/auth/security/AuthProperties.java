package cn.csu.crc.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 认证配置，前缀 {@code crc.auth}（见 application.yml）。
 */
@Component
@ConfigurationProperties(prefix = "crc.auth")
public class AuthProperties {

    /** 无需认证的路径（Ant 风格匹配） */
    private List<String> excludePaths = new ArrayList<>(List.of(
            "/api/v1/auth/login",
            "/actuator/**",
            "/error"));

    public List<String> getExcludePaths() {
        return excludePaths;
    }

    public void setExcludePaths(List<String> excludePaths) {
        this.excludePaths = excludePaths;
    }
}
