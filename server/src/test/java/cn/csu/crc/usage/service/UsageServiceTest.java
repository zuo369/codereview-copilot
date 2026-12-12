package cn.csu.crc.usage.service;

import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.usage.domain.UsageDaily;
import cn.csu.crc.usage.dto.UsageSummaryResponse;
import cn.csu.crc.usage.mapper.UsageDailyMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UsageService 单元测试：默认区间、区间校验 2001、汇总计算、上报累加与负数校验。
 */
@ExtendWith(MockitoExtension.class)
class UsageServiceTest {

    private static final Long USER_ID = 1L;

    /** 固定时钟：2026-12-12 12:00（Asia/Shanghai）。 */
    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-12T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);

    @Mock
    private UsageDailyMapper usageMapper;

    private UsageService usageService;

    @BeforeEach
    void setUp() {
        usageService = new UsageService(usageMapper, FIXED_CLOCK);
    }

    @Test
    void defaultRangeShouldBeLast30Days() {
        when(usageMapper.findByUserAndRange(USER_ID, TODAY.minusDays(29), TODAY)).thenReturn(List.of());

        UsageSummaryResponse result = usageService.summary(USER_ID, null, null);

        assertThat(result.from()).isEqualTo(LocalDate.of(2026, 11, 13));
        assertThat(result.to()).isEqualTo(TODAY);
        verify(usageMapper).findByUserAndRange(USER_ID, LocalDate.of(2026, 11, 13), TODAY);
    }

    @Test
    void fromOnlyShouldKeepTodayAsEnd() {
        LocalDate from = LocalDate.of(2026, 12, 1);
        when(usageMapper.findByUserAndRange(USER_ID, from, TODAY)).thenReturn(List.of());

        UsageSummaryResponse result = usageService.summary(USER_ID, from, null);

        assertThat(result.from()).isEqualTo(from);
        assertThat(result.to()).isEqualTo(TODAY);
    }

    @Test
    void toOnlyShouldBackfill30Days() {
        LocalDate to = LocalDate.of(2026, 12, 10);
        when(usageMapper.findByUserAndRange(USER_ID, to.minusDays(29), to)).thenReturn(List.of());

        UsageSummaryResponse result = usageService.summary(USER_ID, null, to);

        assertThat(result.from()).isEqualTo(LocalDate.of(2026, 11, 11));
        assertThat(result.to()).isEqualTo(to);
    }

    @Test
    void fromAfterToShouldReturn2001() {
        assertThatThrownBy(() -> usageService.summary(USER_ID, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1)))
                .isInstanceOf(BizException.class)
                .hasMessage("起始日期不能晚于结束日期")
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
        verify(usageMapper, never()).findByUserAndRange(any(), any(), any());
    }

    @Test
    void rangeOver366DaysShouldReturn2001() {
        assertThatThrownBy(() -> usageService.summary(USER_ID, LocalDate.of(2025, 12, 1), TODAY))
                .isInstanceOf(BizException.class)
                .hasMessage("查询区间不能超过 366 天");
        verify(usageMapper, never()).findByUserAndRange(any(), any(), any());
    }

    @Test
    void summaryShouldAggregateTotalsAndMapDaily() {
        UsageDaily day1 = row(LocalDate.of(2026, 12, 1), 3, 100, "0.1200");
        UsageDaily day2 = row(LocalDate.of(2026, 12, 2), 5, 250, "0.3000");
        when(usageMapper.findByUserAndRange(USER_ID, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3)))
                .thenReturn(List.of(day1, day2));

        UsageSummaryResponse result = usageService.summary(USER_ID,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));

        assertThat(result.totals().requests()).isEqualTo(8);
        assertThat(result.totals().tokens()).isEqualTo(350);
        assertThat(result.totals().cost()).isEqualByComparingTo("0.42");
        assertThat(result.totals().cost().scale()).isEqualTo(4);
        assertThat(result.daily()).hasSize(2);
        assertThat(result.daily().get(0).date()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(result.daily().get(1).requests()).isEqualTo(5);
    }

    @Test
    void recordUsageShouldAccumulateWithGivenDate() {
        LocalDate day = LocalDate.of(2026, 12, 1);

        usageService.recordUsage(USER_ID, day, 2, 300, new BigDecimal("0.5"));

        verify(usageMapper).upsertAdd(USER_ID, day, 2, 300, new BigDecimal("0.5"));
    }

    @Test
    void recordUsageShouldDefaultDateToTodayAndCostToZero() {
        usageService.recordUsage(USER_ID, null, 1, 10, null);

        verify(usageMapper).upsertAdd(USER_ID, TODAY, 1, 10, BigDecimal.ZERO);
    }

    @Test
    void recordUsageNegativeRequestsShouldReturn2001() {
        assertThatThrownBy(() -> usageService.recordUsage(USER_ID, TODAY, -1, 10, BigDecimal.ONE))
                .isInstanceOf(BizException.class)
                .hasMessage("调用次数不能为负");
        verify(usageMapper, never()).upsertAdd(any(), any(), anyInt(), anyLong(), any());
    }

    @Test
    void recordUsageNegativeTokensShouldReturn2001() {
        assertThatThrownBy(() -> usageService.recordUsage(USER_ID, TODAY, 1, -1, BigDecimal.ONE))
                .isInstanceOf(BizException.class)
                .hasMessage("token 数不能为负");
    }

    @Test
    void recordUsageNegativeCostShouldReturn2001() {
        assertThatThrownBy(() -> usageService.recordUsage(USER_ID, TODAY, 1, 10, new BigDecimal("-0.01")))
                .isInstanceOf(BizException.class)
                .hasMessage("费用不能为负");
        verify(usageMapper, never()).upsertAdd(any(), any(), anyInt(), anyLong(), any());
    }

    private UsageDaily row(LocalDate date, int requests, long tokens, String cost) {
        UsageDaily row = new UsageDaily();
        row.setUserId(USER_ID);
        row.setDate(date);
        row.setRequests(requests);
        row.setTokens(tokens);
        row.setCost(new BigDecimal(cost));
        return row;
    }
}
