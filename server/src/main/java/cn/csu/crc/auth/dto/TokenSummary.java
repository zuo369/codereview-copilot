package cn.csu.crc.auth.dto;

import java.time.LocalDateTime;

/**
 * 设备令牌列表项（脱敏：不返回哈希与明文）。
 *
 * @param id        令牌 ID
 * @param name      令牌名称
 * @param expiresAt 过期时间；null 表示长期有效
 */
public record TokenSummary(Long id, String name, LocalDateTime expiresAt) {
}
