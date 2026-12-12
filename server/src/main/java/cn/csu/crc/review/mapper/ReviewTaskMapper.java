package cn.csu.crc.review.mapper;

import cn.csu.crc.common.enums.ReviewStatus;
import cn.csu.crc.review.domain.ReviewTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 评审任务数据访问，映射见 resources/mapper/ReviewTaskMapper.xml。
 */
@Mapper
public interface ReviewTaskMapper {

    /** 创建任务（状态默认 QUEUED），回填自增主键。 */
    int insert(ReviewTask task);

    ReviewTask findById(@Param("id") Long id);

    /** 更新任务状态（阶段推进），终态与统计字段请用 {@link #finish(ReviewTask)}。 */
    int updateStatus(@Param("id") Long id, @Param("status") ReviewStatus status);

    /** 结束任务：写终态、token 用量、费用、耗时与完成时间。 */
    int finish(ReviewTask task);

    /** 统计用户任务数，status 为 null 时不过滤。 */
    long countByUser(@Param("userId") Long userId, @Param("status") ReviewStatus status);

    /** 历史列表分页（按创建时间倒序），status 为 null 时不过滤。 */
    List<ReviewTask> findPageByUser(@Param("userId") Long userId,
                                    @Param("status") ReviewStatus status,
                                    @Param("offset") int offset,
                                    @Param("limit") int limit);
}
