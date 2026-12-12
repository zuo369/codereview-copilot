package cn.csu.crc.review.controller;

import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.dto.PageResponse;
import cn.csu.crc.common.exception.GlobalExceptionHandler;
import cn.csu.crc.review.dto.ReviewCreateRequest;
import cn.csu.crc.review.dto.ReviewCreateResponse;
import cn.csu.crc.review.dto.ReviewDetailResponse;
import cn.csu.crc.review.dto.ReviewListItem;
import cn.csu.crc.review.service.ReviewService;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ReviewController 契约测试（standalone + GlobalExceptionHandler）：
 * 202 创建形状、参数校验 2001、详情/列表形状、未认证 1001。
 */
@ExtendWith(MockitoExtension.class)
class ReviewControllerTest {

    private static final String VALID_BODY = """
            {"trigger":"selection",
             "files":[{"path":"src/Test.java","languageId":"java","content":"class Test {}"}]}
            """;

    @Mock
    private ReviewService reviewService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ReviewController(reviewService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(
                        Jackson2ObjectMapperBuilder.json()
                                .modules(new JavaTimeModule())
                                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                                .build()))
                .build();
        UserContext.set(new AuthPrincipal(7L, "reviewer", AuthPrincipal.AuthType.JWT));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void createShouldReturn202WithReviewIdAndStreamUrl() throws Exception {
        when(reviewService.create(eq(7L), any()))
                .thenReturn(new ReviewCreateResponse(101L, "/api/v1/reviews/101/stream"));

        mockMvc.perform(post("/api/v1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.reviewId").value(101))
                .andExpect(jsonPath("$.data.streamUrl").value("/api/v1/reviews/101/stream"));
        verify(reviewService).create(eq(7L), any(ReviewCreateRequest.class));
    }

    @Test
    void createShouldRejectInvalidTrigger() throws Exception {
        mockMvc.perform(post("/api/v1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trigger\":\"unknown\",\"files\":[{\"path\":\"a\",\"languageId\":\"java\",\"content\":\"x\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void createShouldRejectEmptyFiles() throws Exception {
        mockMvc.perform(post("/api/v1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trigger\":\"selection\",\"files\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void getShouldReturnDetailShape() throws Exception {
        when(reviewService.get(7L, 101L)).thenReturn(new ReviewDetailResponse(
                101L, "DONE", "selection", null, null,
                LocalDateTime.of(2026, 12, 12, 16, 0),
                LocalDateTime.of(2026, 12, 12, 16, 0, 2),
                List.of(new ReviewDetailResponse.FindingDto("src/Test.java", 1, 1, "MAJOR", "BUG",
                        "空指针风险", "存在空指针", "加判空", "review-agent")),
                "共发现 1 个问题（1 严重）",
                new ReviewDetailResponse.UsageDto(1200, 300, new BigDecimal("0.0500"), 1600L)));

        mockMvc.perform(get("/api/v1/reviews/101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.trigger").value("selection"))
                .andExpect(jsonPath("$.data.findings[0].severity").value("MAJOR"))
                .andExpect(jsonPath("$.data.summary").value("共发现 1 个问题（1 严重）"))
                .andExpect(jsonPath("$.data.usage.promptTokens").value(1200));
    }

    @Test
    void listShouldReturnPageShape() throws Exception {
        ReviewListItem item = new ReviewListItem(101L, "DONE", "selection", null, null,
                1200, 300, new BigDecimal("0.0500"), 3, 1600L,
                LocalDateTime.of(2026, 12, 12, 16, 0), null);
        when(reviewService.list(7L, "DONE", 2, 10)).thenReturn(new PageResponse<>(List.of(item), 11, 2, 10));

        mockMvc.perform(get("/api/v1/reviews").param("status", "DONE").param("page", "2").param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.items[0].id").value(101))
                .andExpect(jsonPath("$.data.items[0].status").value("DONE"))
                .andExpect(jsonPath("$.data.items[0].findingsCount").value(3));
    }

    @Test
    void shouldRejectUnauthenticatedRequest() throws Exception {
        UserContext.clear();

        mockMvc.perform(get("/api/v1/reviews/101"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
