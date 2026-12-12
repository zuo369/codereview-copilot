package cn.csu.crc.scan;

/**
 * 扫描任务状态机（架构说明书流程二）。
 *
 * <pre>
 * QUEUED → CONTEXT_BUILD → ANALYZING → REPORTING → DONE
 *    └────────────── 任意非终态 → FAILED ──────────────┘
 * </pre>
 *
 * <p>终态（DONE / FAILED）不可再迁移。
 */
public enum ScanStatus {

    /** 已创建，等待调度。 */
    QUEUED,

    /** 拉取仓库并构建知识图谱。 */
    CONTEXT_BUILD,

    /** 分批扫描与模型分析。 */
    ANALYZING,

    /** 聚合生成扫描报告。 */
    REPORTING,

    /** 完成（携带报告）。 */
    DONE,

    /** 失败（携带错误码）。 */
    FAILED;

    public boolean isTerminal() {
        return this == DONE || this == FAILED;
    }

    /**
     * 校验从当前状态迁移到 {@code next} 是否合法。
     * FAILED 可由任意非终态进入；其余必须严格按链式推进。
     */
    public boolean canTransitionTo(ScanStatus next) {
        if (next == null || isTerminal()) {
            return false;
        }
        if (next == FAILED) {
            return true;
        }
        return switch (this) {
            case QUEUED -> next == CONTEXT_BUILD;
            case CONTEXT_BUILD -> next == ANALYZING;
            case ANALYZING -> next == REPORTING;
            case REPORTING -> next == DONE;
            default -> false;
        };
    }
}
