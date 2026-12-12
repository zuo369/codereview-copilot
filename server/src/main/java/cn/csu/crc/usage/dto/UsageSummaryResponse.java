package cn.csu.crc.usage.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 用量汇总响应（GET /api/v1/usage/summary?from=&to=）。
 *
 * @param from  实际统计起始日期
 * @param to    实际统计结束日期
 * @param totals 区间内合计（调用次数 / token / 费用）
 * @param daily 按日明细，日期升序；无数据的日期不补点，前端可自行补零
 */
public record UsageSummaryResponse(LocalDate from, LocalDate to, Totals totals, List<DailyPoint> daily) {

    /** 区间合计，费用保留 4 位小数（与表 DECIMAL(10,4) 一致）。 */
    public record Totals(int requests, long tokens, BigDecimal cost) {
    }

    /** 单日用量。 */
    public record DailyPoint(LocalDate date, int requests, long tokens, BigDecimal cost) {
    }
}
