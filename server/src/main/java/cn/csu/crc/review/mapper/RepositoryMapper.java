package cn.csu.crc.review.mapper;

import cn.csu.crc.review.domain.Repository;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 受管仓库数据访问，映射见 resources/mapper/RepositoryMapper.xml。
 */
@Mapper
public interface RepositoryMapper {

    int insert(Repository repository);

    Repository findById(@Param("id") Long id);

    List<Repository> findByUserId(@Param("userId") Long userId);

    Repository findByUserIdAndName(@Param("userId") Long userId, @Param("name") String name);
}
