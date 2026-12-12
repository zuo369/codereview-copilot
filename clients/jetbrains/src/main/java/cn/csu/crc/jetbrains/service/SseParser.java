package cn.csu.crc.jetbrains.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;

/**
 * 最小 SSE（text/event-stream）解析器。
 *
 * <p>按行解析 {@code event:} / {@code data:} 字段，多行 data 以 {@code \n} 连接；
 * 冒号开头的注释行（含心跳）与未知字段忽略；事件在空行处分发，EOF 前未闭合的事件也补发一次。</p>
 *
 * <p>仅实现评审流所需子集，不引入额外依赖，便于单元测试。</p>
 */
public final class SseParser {

    /** 事件消费者，返回 {@code false} 表示停止读取（例如已收到 done / error）。 */
    public interface EventConsumer {
        boolean onEvent(String event, String data);
    }

    private SseParser() {
    }

    public static void parse(Reader reader, EventConsumer consumer) throws IOException {
        BufferedReader in = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        String event = null;
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isEmpty()) {
                if (!dispatch(event, data, consumer)) {
                    return;
                }
                event = null;
                data.setLength(0);
                continue;
            }
            if (line.startsWith(":")) {
                continue;
            }
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            switch (field) {
                case "event" -> event = value;
                case "data" -> {
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(value);
                }
                default -> {
                    // 未知字段（id / retry 等）忽略
                }
            }
        }
        dispatch(event, data, consumer);
    }

    private static boolean dispatch(String event, StringBuilder data, EventConsumer consumer) {
        if (event == null && data.length() == 0) {
            return true;
        }
        return consumer.onEvent(event == null ? "message" : event, data.toString());
    }
}
