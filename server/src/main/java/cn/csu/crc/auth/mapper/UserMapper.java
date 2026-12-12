package cn.csu.crc.auth.mapper;

import cn.csu.crc.auth.domain.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 用户账号数据访问，映射见 resources/mapper/UserMapper.xml。
 */
@Mapper
public interface UserMapper {

    /** 插入用户，回填自增主键。 */
    int insert(User user);

    User findById(@Param("id") Long id);

    User findByUsername(@Param("username") String username);
}
