package cn.csu.crc.db;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DDL 一致性校验：测试用 H2 脚本必须与生产 MySQL 脚本保持相同的表与列，防止两套 DDL 漂移。
 */
class SchemaConsistencyTest {

    private static final Path MYSQL_SCHEMA = Path.of("src/main/resources/db/schema.sql");
    private static final Path H2_SCHEMA = Path.of("src/test/resources/schema-h2.sql");

    private static final Pattern TABLE_PATTERN =
            Pattern.compile("CREATE TABLE IF NOT EXISTS\\s+`(\\w+)`", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLUMN_PATTERN = Pattern.compile("^`(\\w+)`");

    @Test
    void h2SchemaShouldMirrorMySqlSchema() throws IOException {
        Map<String, Set<String>> mysql = parse(MYSQL_SCHEMA);
        Map<String, Set<String>> h2 = parse(H2_SCHEMA);

        assertThat(mysql).as("生产 DDL 应包含 7 张表").hasSize(7);
        assertThat(h2.keySet()).as("H2 测试库表集合应与 MySQL 一致")
                .containsExactlyInAnyOrderElementsOf(mysql.keySet());

        mysql.forEach((table, columns) -> assertThat(h2.get(table))
                .as("表 %s 的列应与 MySQL 一致", table)
                .containsExactlyInAnyOrderElementsOf(columns));
    }

    private Map<String, Set<String>> parse(Path file) throws IOException {
        Map<String, Set<String>> tables = new LinkedHashMap<>();
        String current = null;
        for (String rawLine : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("--")) {
                continue;
            }
            if (line.toUpperCase(Locale.ROOT).startsWith("CREATE TABLE")) {
                Matcher matcher = TABLE_PATTERN.matcher(line);
                if (matcher.find()) {
                    current = matcher.group(1).toLowerCase(Locale.ROOT);
                    tables.put(current, new LinkedHashSet<>());
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            if (line.startsWith("`")) {
                Matcher matcher = COLUMN_PATTERN.matcher(line);
                if (matcher.find()) {
                    tables.get(current).add(matcher.group(1).toLowerCase(Locale.ROOT));
                }
            }
            if (line.startsWith(")")) {
                current = null;
            }
        }
        return tables;
    }
}
