package cn.csu.crc.usage.domain;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 用量按日聚合实体，对应表 {@code usage_daily}。
 *
 * <p>由 gateway 模块上报的 token 与费用累加而来，见架构说明书 8.2 节成本控制。</p>
 */
@Data
public class UsageDaily {

    private Long id;

    private Long userId;

    /** 统计日期（用户时区，Asia/Shanghai） */
    private LocalDate date;

    private Integer requests;

    private Long tokens;

    private BigDecimal cost;
}
