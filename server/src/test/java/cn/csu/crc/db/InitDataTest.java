package cn.csu.crc.db;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 初始化数据脚本校验：演示账号的 BCrypt 哈希必须与文档约定密码 admin123 匹配，
 * 且默认规则数量符合预期，防止脚本被误改后登录链路失效。
 */
class InitDataTest {

    private static final Path DATA_SQL = Path.of("src/main/resources/db/data.sql");
    private static final Pattern BCRYPT_PATTERN = Pattern.compile("\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}");

    @Test
    void adminPasswordHashShouldMatchAdmin123() throws IOException {
        String sql = Files.readString(DATA_SQL, StandardCharsets.UTF_8);
        Matcher matcher = BCRYPT_PATTERN.matcher(sql);

        assertThat(matcher.find()).as("data.sql 应包含 BCrypt 密码哈希").isTrue();
        assertThat(new BCryptPasswordEncoder().matches("admin123", matcher.group()))
                .as("admin 的密码哈希应对应 admin123")
                .isTrue();
    }

    @Test
    void shouldSeedThreeDefaultRules() throws IOException {
        String sql = Files.readString(DATA_SQL, StandardCharsets.UTF_8);
        int rules = sql.split("INSERT IGNORE INTO `review_rule`", -1).length - 1;

        assertThat(rules).as("默认评审规则应为 3 条").isEqualTo(3);
    }
}
