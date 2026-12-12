package cn.csu.crc.auth.dto;

import java.time.LocalDateTime;

/**
 * 创建设备令牌的响应：明文令牌仅在本次返回一次，请立即保存到插件安全存储。
 *
 * @param id        令牌 ID
 * @param name      令牌名称
 * @param token     令牌明文（crc_ 前缀）
 * @param expiresAt 过期时间；null 表示长期有效
 */
public record TokenCreatedResponse(Long id, String name, String token, LocalDateTime expiresAt) {
}
