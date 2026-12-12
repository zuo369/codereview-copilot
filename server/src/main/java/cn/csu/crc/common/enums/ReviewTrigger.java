package cn.csu.crc.common.enums;

/**
 * 评审触发方式。
 *
 * <p>数据库与内部统一用大写枚举名存储；对外 REST 契约（review.schema.json 的 ReviewTrigger）
 * 使用小写 {@code selection / file / save / scan}，由 DTO 层负责转换。</p>
 */
public enum ReviewTrigger {
    /** 选区评审 */
    SELECTION,
    /** 整文件评审 */
    FILE,
    /** 保存自检 */
    SAVE,
    /** 项目扫描 */
    SCAN
}
