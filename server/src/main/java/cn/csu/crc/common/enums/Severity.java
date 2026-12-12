package cn.csu.crc.common.enums;

/**
 * 评审意见严重级别，取值与 shared/contracts/review.schema.json 的 Severity 一致。
 *
 * <p>IDE 展示映射：BLOCKER→Error，MAJOR→Warning，MINOR→Information，INFO→Hint。</p>
 */
public enum Severity {
    BLOCKER,
    MAJOR,
    MINOR,
    INFO
}
