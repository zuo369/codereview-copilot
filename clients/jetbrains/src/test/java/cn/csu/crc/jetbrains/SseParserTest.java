package cn.csu.crc.jetbrains;

import cn.csu.crc.jetbrains.service.SseParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SSE 解析器单元测试：字段解析、多行 data、注释、EOF 补发与停止读取。
 */
class SseParserTest {

    private static List<String[]> parse(String content) throws IOException {
        List<String[]> events = new ArrayList<>();
        SseParser.parse(new StringReader(content), (event, data) -> {
            events.add(new String[]{event, data});
            return true;
        });
        return events;
    }

    @Test
    void parsesStageEvents() throws IOException {
        List<String[]> events = parse("""
                event: stage
                data: {"stage":"QUEUED","progress":0}

                event: finding
                data: {"filePath":"a.ts"}

                """);
        assertEquals(2, events.size());
        assertEquals("stage", events.get(0)[0]);
        assertEquals("{\"stage\":\"QUEUED\",\"progress\":0}", events.get(0)[1]);
        assertEquals("finding", events.get(1)[0]);
    }

    @Test
    void joinsMultilineDataWithNewline() throws IOException {
        List<String[]> events = parse("""
                event: stage
                data: line1
                data: line2
                data: line3

                """);
        assertEquals(1, events.size());
        assertEquals("line1\nline2\nline3", events.get(0)[1]);
    }

    @Test
    void ignoresCommentLinesAndUnknownFields() throws IOException {
        List<String[]> events = parse("""
                # 注释行
                : 心跳注释
                id: 7
                retry: 1000
                event: ping
                data: {}

                """);
        assertEquals(1, events.size());
        assertEquals("ping", events.get(0)[0]);
        assertEquals("{}", events.get(0)[1]);
    }

    @Test
    void flushesEventWithoutTrailingBlankLine() throws IOException {
        List<String[]> events = parse("event: done\ndata: {\"reviewId\":1}");
        assertEquals(1, events.size());
        assertEquals("done", events.get(0)[0]);
    }

    @Test
    void stopsWhenConsumerReturnsFalse() throws IOException {
        List<String> seen = new ArrayList<>();
        SseParser.parse(new StringReader("""
                event: a
                data: 1

                event: b
                data: 2

                event: c
                data: 3

                """), (event, data) -> {
            seen.add(event);
            return !"b".equals(event);
        });
        assertEquals(List.of("a", "b"), seen);
    }

    @Test
    void defaultsToMessageEventWhenEventFieldMissing() throws IOException {
        List<String[]> events = parse("data: hello\n\n");
        assertEquals(1, events.size());
        assertEquals("message", events.get(0)[0]);
        assertEquals("hello", events.get(0)[1]);
    }

    @Test
    void toleratesBlankLinesBetweenComments() throws IOException {
        List<String[]> events = parse("\n\n\n:\n\n");
        assertTrue(events.isEmpty());
    }
}
