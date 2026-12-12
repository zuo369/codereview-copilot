package cn.csu.crc.usage.service;

import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.usage.domain.UsageDaily;
import cn.csu.crc.usage.dto.UsageSummaryResponse;
import cn.csu.crc.usage.mapper.UsageDailyMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 用量业务：按日聚合查询与上报累加。
 *
 * <p>数据由 gateway 模块在每次模型调用后经 {@link #recordUsage} 累加（并发安全依赖
 * {@code usage_daily} 的唯一键与 {@code ON DUPLICATE KEY UPDATE}）；本模块只做统计，不感知调用细节。</p>
 */
@Service
public class UsageService {

    /** 默认统计窗口：最近 30 天（含当天）。 */
    static final int DEFAULT_RANGE_DAYS = 30;

    /** 单次查询最大区间：366 天，防止全量扫描。 */
    static final int MAX_RANGE_DAYS = 366;

    private final UsageDailyMapper usageMapper;

    private final Clock clock;

    public UsageService(UsageDailyMapper usageMapper, Clock clock) {
        this.usageMapper = usageMapper;
        this.clock = clock;
    }

    /**
     * 用量与费用聚合：from/to 缺省时取最近 30 天（to=今天，from=to-29）。
     *
     * @throws BizException 2001 起始晚于结束、或区间超过 366 天
     */
    public UsageSummaryResponse summary(Long userId, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(clock);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS - 1L);

        if (start.isAfter(end)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "起始日期不能晚于结束日期");
        }
        if (ChronoUnit.DAYS.between(start, end) >= MAX_RANGE_DAYS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "查询区间不能超过 " + MAX_RANGE_DAYS + " 天");
        }

        List<UsageDaily> rows = usageMapper.findByUserAndRange(userId, start, end);

        int requests = rows.stream().mapToInt(UsageDaily::getRequests).sum();
        long tokens = rows.stream().mapToLong(UsageDaily::getTokens).sum();
        BigDecimal cost = rows.stream()
                .map(UsageDaily::getCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(4, RoundingMode.HALF_UP);

        List<UsageSummaryResponse.DailyPoint> daily = rows.stream()
                .map(r -> new UsageSummaryResponse.DailyPoint(
                        r.getDate(), r.getRequests(), r.getTokens(), r.getCost()))
                .toList();

        return new UsageSummaryResponse(start, end,
                new UsageSummaryResponse.Totals(requests, tokens, cost), daily);
    }

    /**
     * 上报一次模型调用的用量并累加到当日聚合行（供 gateway/评审任务调用）。
     *
     * @param date     统计日期，null 表示按服务器时区的今天
     * @param cost     本次费用（元），null 视为 0
     * @throws BizException 2001 任一指标为负
     */
    public void recordUsage(Long userId, LocalDate date, int requests, long tokens, BigDecimal cost) {
        if (requests < 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "调用次数不能为负");
        }
        if (tokens < 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "token 数不能为负");
        }
        BigDecimal amount = cost != null ? cost : BigDecimal.ZERO;
        if (amount.signum() < 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "费用不能为负");
        }
        LocalDate day = date != null ? date : LocalDate.now(clock);
        usageMapper.upsertAdd(userId, day, requests, tokens, amount);
    }
}
