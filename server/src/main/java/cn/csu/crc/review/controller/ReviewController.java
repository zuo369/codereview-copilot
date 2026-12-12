package cn.csu.crc.review.controller;

import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.common.dto.PageResponse;
import cn.csu.crc.review.dto.ReviewCreateRequest;
import cn.csu.crc.review.dto.ReviewCreateResponse;
import cn.csu.crc.review.dto.ReviewDetailResponse;
import cn.csu.crc.review.dto.ReviewListItem;
import cn.csu.crc.review.service.ReviewService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 评审接口（契约见架构说明书 5.2 节「评审」；需认证，按用户隔离）。
 *
 * <p>创建返回 HTTP 202 与 {@code {reviewId, streamUrl}}；SSE 端点协议见
 * shared/contracts/sse-events.md（stage / finding / done / error / ping）。</p>
 */
@RestController
@RequestMapping("/api/v1/reviews")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    /** 创建评审任务（选区/文件/保存），202 Accepted。 */
    @PostMapping
    public ResponseEntity<ApiResponse<ReviewCreateResponse>> create(@Valid @RequestBody ReviewCreateRequest request) {
        ReviewCreateResponse response = reviewService.create(UserContext.require().userId(), request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(response));
    }

    /** 任务详情与完整结果（SSE 断线后的轮询降级端点）。 */
    @GetMapping("/{id}")
    public ApiResponse<ReviewDetailResponse> get(@PathVariable("id") Long id) {
        return ApiResponse.ok(reviewService.get(UserContext.require().userId(), id));
    }

    /** 历史列表（按状态过滤，分页，按创建时间倒序）。 */
    @GetMapping
    public ApiResponse<PageResponse<ReviewListItem>> list(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        return ApiResponse.ok(reviewService.list(UserContext.require().userId(), status, page, pageSize));
    }

    /** SSE 订阅评审进度与结果。 */
    @GetMapping(value = "/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable("id") Long id) {
        return reviewService.stream(UserContext.require().userId(), id);
    }
}
