package cn.csu.crc.usage.controller;

import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.exception.GlobalExceptionHandler;
import cn.csu.crc.usage.dto.UsageSummaryResponse;
import cn.csu.crc.usage.service.UsageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UsageController 契约测试：响应形状、日期参数透传、日期格式错误 2001、未认证 1001。
 */
class UsageControllerTest {

    private static final Long USER_ID = 7L;

    private UsageService usageService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        usageService = mock(UsageService.class);
        // 与 Spring Boot 生产环境一致：LocalDate 序列化为 ISO 字符串而非时间戳数组
        ObjectMapper mvcMapper = Jackson2ObjectMapperBuilder.json()
                .modules(new JavaTimeModule())
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        mockMvc = MockMvcBuilders.standaloneSetup(new UsageController(usageService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mvcMapper))
                .build();
        UserContext.set(new AuthPrincipal(USER_ID, "admin", AuthPrincipal.AuthType.JWT));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void summaryShouldReturnUnifiedEnvelope() throws Exception {
        when(usageService.summary(USER_ID, null, null)).thenReturn(new UsageSummaryResponse(
                LocalDate.of(2026, 11, 13), LocalDate.of(2026, 12, 12),
                new UsageSummaryResponse.Totals(8, 350, new BigDecimal("0.4200")),
                List.of(new UsageSummaryResponse.DailyPoint(
                        LocalDate.of(2026, 12, 1), 8, 350, new BigDecimal("0.4200")))));

        mockMvc.perform(get("/api/v1/usage/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.from").value("2026-11-13"))
                .andExpect(jsonPath("$.data.to").value("2026-12-12"))
                .andExpect(jsonPath("$.data.totals.requests").value(8))
                .andExpect(jsonPath("$.data.totals.tokens").value(350))
                .andExpect(jsonPath("$.data.totals.cost").value(0.42))
                .andExpect(jsonPath("$.data.daily[0].date").value("2026-12-01"));
    }

    @Test
    void summaryShouldPassDateRangeToService() throws Exception {
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 5);
        when(usageService.summary(eq(USER_ID), eq(from), eq(to))).thenReturn(new UsageSummaryResponse(
                from, to, new UsageSummaryResponse.Totals(0, 0, new BigDecimal("0.0000")), List.of()));

        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-12-01"))
                .andExpect(jsonPath("$.data.daily.length()").value(0));

        verify(usageService).summary(USER_ID, from, to);
    }

    @Test
    void invalidDateFormatShouldReturn2001() throws Exception {
        mockMvc.perform(get("/api/v1/usage/summary").param("from", "2026-13-99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001))
                .andExpect(jsonPath("$.message").value("from 参数格式不正确"));
    }

    @Test
    void requestWithoutPrincipalShouldReturn1001() throws Exception {
        UserContext.clear();

        mockMvc.perform(get("/api/v1/usage/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
