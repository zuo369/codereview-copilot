package cn.csu.crc.rule.mapper;

import cn.csu.crc.rule.domain.ReviewRule;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 自定义评审规则数据访问，映射见 resources/mapper/ReviewRuleMapper.xml。
 *
 * <p>所有按用户维度的操作都带 userId 归属过滤，防止越权。</p>
 */
@Mapper
public interface ReviewRuleMapper {

    int insert(ReviewRule rule);

    ReviewRule findById(@Param("id") Long id);

    List<ReviewRule> findByUserId(@Param("userId") Long userId);

    /** 选择性更新（仅更新非 null 字段），必须以 userId 限定归属。 */
    int update(ReviewRule rule);

    /** 删除规则，必须以 userId 限定归属。 */
    int deleteById(@Param("id") Long id, @Param("userId") Long userId);
}
