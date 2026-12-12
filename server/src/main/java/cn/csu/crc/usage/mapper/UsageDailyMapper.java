package cn.csu.crc.usage.mapper;

import cn.csu.crc.usage.domain.UsageDaily;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 用量按日聚合数据访问，映射见 resources/mapper/UsageDailyMapper.xml。
 */
@Mapper
public interface UsageDailyMapper {

    /** 按 (user_id, date) 累加用量：存在则累加，不存在则插入。 */
    int upsertAdd(@Param("userId") Long userId,
                  @Param("date") LocalDate date,
                  @Param("requests") int requests,
                  @Param("tokens") long tokens,
                  @Param("cost") BigDecimal cost);

    /** 查询指定日期区间 [from, to] 的按日用量，按日期升序。 */
    List<UsageDaily> findByUserAndRange(@Param("userId") Long userId,
                                        @Param("from") LocalDate from,
                                        @Param("to") LocalDate to);
}
