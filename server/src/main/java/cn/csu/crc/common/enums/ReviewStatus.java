package cn.csu.crc.common.enums;

/**
 * 任务状态机，与 SSE stage 枚举及扫描流程对齐（sse-events.md、架构说明书 5.3 节）。
 *
 * <p>评审链路：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE → DONE / ERROR；
 * 扫描链路：QUEUED → CONTEXT_BUILD → ANALYZING → REPORTING → DONE / FAILED。
 * ANALYZING / REPORTING / FAILED 供模块 C 的 scan 复用同一张 review_task 表时使用。</p>
 */
public enum ReviewStatus {
    QUEUED,
    CONTEXT_BUILD,
    RAG_RETRIEVE,
    AGENT_REASONING,
    REVIEW_GENERATE,
    ANALYZING,
    REPORTING,
    DONE,
    ERROR,
    FAILED;

    /** 是否为终态（终态后不再更新进度，SSE 连接应关闭）。 */
    public boolean isTerminal() {
        return this == DONE || this == ERROR || this == FAILED;
    }
}
