package cn.csu.crc.common.enums;

/**
 * 评审意见问题类别，取值与 shared/contracts/review.schema.json 的 Category 一致。
 */
public enum Category {
    BUG,
    SECURITY,
    PERFORMANCE,
    MAINTAINABILITY,
    STYLE
}
