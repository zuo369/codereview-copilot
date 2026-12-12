package cn.csu.crc.auth.mapper;

import cn.csu.crc.auth.domain.ApiToken;
import cn.csu.crc.auth.domain.User;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * auth 模块 Mapper 集成测试（H2 内存库，MySQL 兼容模式）。
 */
@MybatisTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Sql(scripts = "/schema-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class AuthMapperTest {

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private ApiTokenMapper apiTokenMapper;

    @Test
    void userShouldBeInsertedWithGeneratedIdAndQueriedBack() {
        User user = createUser("alice");

        assertThat(user.getId()).isNotNull();

        User byId = userMapper.findById(user.getId());
        assertThat(byId.getUsername()).isEqualTo("alice");
        assertThat(byId.getEmail()).isEqualTo("alice@example.com");
        assertThat(byId.getCreatedAt()).isNotNull();

        User byName = userMapper.findByUsername("alice");
        assertThat(byName.getId()).isEqualTo(user.getId());

        assertThat(userMapper.findByUsername("nobody")).isNull();
    }

    @Test
    void apiTokenShouldSupportCreateQueryAndRevoke() {
        User user = createUser("bob");

        ApiToken token = new ApiToken();
        token.setUserId(user.getId());
        token.setTokenHash("a".repeat(64));
        token.setName("VS Code");
        token.setExpiresAt(LocalDateTime.now().plusDays(30));
        assertThat(apiTokenMapper.insert(token)).isEqualTo(1);
        assertThat(token.getId()).isNotNull();

        ApiToken byHash = apiTokenMapper.findByTokenHash("a".repeat(64));
        assertThat(byHash.getName()).isEqualTo("VS Code");
        assertThat(byHash.getExpiresAt()).isNotNull();

        assertThat(apiTokenMapper.findByUserId(user.getId())).hasSize(1);

        assertThat(apiTokenMapper.deleteById(token.getId())).isEqualTo(1);
        assertThat(apiTokenMapper.findByTokenHash("a".repeat(64))).isNull();
    }

    private User createUser(String username) {
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash("$2a$10$0123456789012345678901234567890123456789012345678901");
        user.setEmail(username + "@example.com");
        userMapper.insert(user);
        return user;
    }
}
