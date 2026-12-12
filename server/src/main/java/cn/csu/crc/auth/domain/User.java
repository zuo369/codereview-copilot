package cn.csu.crc.auth.domain;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户账号实体，对应表 {@code user}。
 */
@Data
public class User {

    private Long id;

    private String username;

    /** 密码哈希（BCrypt），禁止存明文 */
    private String passwordHash;

    private String email;

    private LocalDateTime createdAt;
}
