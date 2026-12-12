package cn.csu.crc.rule.controller;

import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.common.exception.GlobalExceptionHandler;
import cn.csu.crc.rule.dto.RuleResponse;
import cn.csu.crc.rule.service.RuleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RuleController 契约测试：列表/创建/更新/删除形状、参数校验 2001、未认证 1001。
 */
class RuleControllerTest {

    private static final Long USER_ID = 7L;

    private RuleService ruleService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ruleService = mock(RuleService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new RuleController(ruleService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        UserContext.set(new AuthPrincipal(USER_ID, "admin", AuthPrincipal.AuthType.JWT));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void listShouldReturnUnifiedEnvelope() throws Exception {
        when(ruleService.listRules(USER_ID)).thenReturn(List.of(
                new RuleResponse(1L, "空指针", "说明", Severity.BLOCKER, true, "片段")));

        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].name").value("空指针"))
                .andExpect(jsonPath("$.data[0].severity").value("BLOCKER"))
                .andExpect(jsonPath("$.data[0].enabled").value(true));
    }

    @Test
    void createShouldReturnCreatedRule() throws Exception {
        when(ruleService.createRule(eq(USER_ID), any())).thenReturn(
                new RuleResponse(10L, "命名规范", null, Severity.MINOR, true, "检查命名"));

        mockMvc.perform(post("/api/v1/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"命名规范\",\"promptFragment\":\"检查命名\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.enabled").value(true));
    }

    @Test
    void createWithBlankNameShouldReturn2001() throws Exception {
        mockMvc.perform(post("/api/v1/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \",\"promptFragment\":\"片段\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void updateShouldPassIdAndReturnPatchedRule() throws Exception {
        when(ruleService.updateRule(eq(USER_ID), eq(1L), any())).thenReturn(
                new RuleResponse(1L, "空指针", "说明", Severity.INFO, false, "片段"));

        mockMvc.perform(put("/api/v1/rules/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"severity\":\"INFO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.severity").value("INFO"));
    }

    @Test
    void deleteShouldInvokeServiceWithCurrentUser() throws Exception {
        mockMvc.perform(delete("/api/v1/rules/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(ruleService).deleteRule(USER_ID, 3L);
    }

    @Test
    void requestWithoutPrincipalShouldReturn1001() throws Exception {
        UserContext.clear();

        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
