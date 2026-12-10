package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanPageView;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;
import cn.csu.crc.scan.model.ScanTaskView;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;

/**
 * 扫描接口（架构说明书 5.2「扫描」）：
 *
 * <ul>
 *   <li>{@code POST /api/v1/scans}：创建项目扫描任务，返回 {@code {scanId, streamUrl}}；</li>
 *   <li>{@code GET /api/v1/scans?page=&pageSize=}：分页任务列表（最新在前，前端列表页用）；</li>
 *   <li>{@code GET /api/v1/scans/{id}}：扫描进度与报告摘要（轮询降级用）；</li>
 *   <li>{@code GET /api/v1/scans/{id}/stream}：SSE 订阅扫描进度
 *       （事件与评审一致：stage / done / error，均携带扫描报告）。</li>
 * </ul>
 *
 * <p>骨架阶段直接返回业务 JSON；统一响应体 {@code {code, message, data}} 待模块 B 的
 * common 包就绪后经全局包装接入（README 约定）。错误码：3001 任务不存在、2xxx 参数、
 * 5xxx 系统 —— 与契约分段一致。
 */
@RestController
@RequestMapping("/api/v1/scans")
public class ScanController {

    /** 扫描为长任务：SSE 连接最长保留 30 分钟，超时后客户端可重连回放。 */
    private static final long STREAM_TIMEOUT_MS = 30 * 60 * 1000L;

    private final ScanService scanService;

    private final ObjectMapper objectMapper;

    public ScanController(ScanService scanService, ObjectMapper objectMapper) {
        this.scanService = scanService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> createScan(@RequestBody ScanCreateRequest request) {
        ScanTaskView view = scanService.createScan(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "scanId", view.scanId(),
                "streamUrl", "/api/v1/scans/" + view.scanId() + "/stream"));
    }

    @GetMapping
    public ScanPageView listScans(@RequestParam(name = "page", defaultValue = "1") int page,
                                  @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        return scanService.listScans(page, pageSize);
    }

    @GetMapping("/{scanId}")
    public ScanTaskView getTask(@PathVariable String scanId) {
        return scanService.getTask(scanId);
    }

    @GetMapping(path = "/{scanId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String scanId) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        // 任务不存在时在建立流之前抛 ScanNotFoundException → 404（由异常处理器转换）
        scanService.subscribe(scanId, new ScanEventListener() {
            @Override
            public void onStage(ScanStageEvent event) {
                send(emitter, "stage", event);
            }

            @Override
            public void onDone(ScanReport report) {
                send(emitter, "done", report);
                emitter.complete();
            }

            @Override
            public void onError(int code, String message) {
                send(emitter, "error", Map.of("code", code, "message", message));
                emitter.complete();
            }
        });
        return emitter;
    }

    @ExceptionHandler(ScanNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ScanNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("code", ScanNotFoundException.CODE, "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("code", 2001, "message", e.getMessage()));
    }

    /** 请求体反序列化失败（如缺少 repositoryUrl 时 Jackson 包装的非法参数）。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("code", 2001, "message", "请求体不合法：" + e.getMostSpecificCause().getMessage()));
    }

    private void send(SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(objectMapper.writeValueAsString(payload)));
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
    }
}
