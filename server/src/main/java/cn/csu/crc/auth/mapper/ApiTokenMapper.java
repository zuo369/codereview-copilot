package cn.csu.crc.auth.mapper;

import cn.csu.crc.auth.domain.ApiToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 插件设备令牌数据访问，映射见 resources/mapper/ApiTokenMapper.xml。
 */
@Mapper
public interface ApiTokenMapper {

    /** 插入令牌（仅存哈希），回填自增主键。 */
    int insert(ApiToken token);

    ApiToken findById(@Param("id") Long id);

    /** 按令牌哈希查找，用于请求鉴权。 */
    ApiToken findByTokenHash(@Param("tokenHash") String tokenHash);

    List<ApiToken> findByUserId(@Param("userId") Long userId);

    /** 吊销（物理删除）令牌。 */
    int deleteById(@Param("id") Long id);
}
