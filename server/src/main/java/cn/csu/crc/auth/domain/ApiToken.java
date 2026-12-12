package cn.csu.crc.auth.domain;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 插件设备令牌实体，对应表 {@code api_token}。
 *
 * <p>仅存 SHA-256 哈希；明文令牌只在创建时返回一次。</p>
 */
@Data
public class ApiToken {

    private Long id;

    private Long userId;

    /** SHA-256(令牌明文) 的十六进制，长度 64 */
    private String tokenHash;

    private String name;

    /** 过期时间，null 表示长期有效 */
    private LocalDateTime expiresAt;
}
