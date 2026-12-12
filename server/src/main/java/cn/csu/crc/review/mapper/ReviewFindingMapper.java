package cn.csu.crc.review.mapper;

import cn.csu.crc.review.domain.ReviewFinding;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 评审意见明细数据访问，映射见 resources/mapper/ReviewFindingMapper.xml。
 */
@Mapper
public interface ReviewFindingMapper {

    /** 批量写入某个任务的 review findings，列表不能为空。 */
    int batchInsert(@Param("findings") List<ReviewFinding> findings);

    /** 查询任务的评审意见，按文件与行号排序，供结果回显。 */
    List<ReviewFinding> findByTaskId(@Param("taskId") Long taskId);

    /** 统计任务的评审意见数（历史列表"发现"列） */
    long countByTaskId(@Param("taskId") Long taskId);
}
