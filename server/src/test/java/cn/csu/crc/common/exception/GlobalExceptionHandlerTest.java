package cn.csu.crc.common.exception;

import cn.csu.crc.common.error.ErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全局异常处理测试：验证各类异常都被收敛为 {@code {code, message, data}} 统一响应体。
 */
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new StubController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void bizExceptionShouldMapToErrorCodeAndHttpStatus() throws Exception {
        mockMvc.perform(get("/stub/task-missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.message").value("评审任务不存在"));
    }

    @Test
    void invalidRequestBodyShouldMapToParamInvalid() throws Exception {
        mockMvc.perform(post("/stub/echo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAM_INVALID.getCode()))
                .andExpect(jsonPath("$.message").value(containsString("name")));
    }

    @Test
    void unreadableBodyShouldMapToBodyUnreadable() throws Exception {
        mockMvc.perform(post("/stub/echo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.BODY_UNREADABLE.getCode()));
    }

    @Test
    void missingRequestParamShouldMapToParamMissing() throws Exception {
        mockMvc.perform(get("/stub/param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAM_MISSING.getCode()))
                .andExpect(jsonPath("$.message").value(containsString("required")));
    }

    @Test
    void unexpectedExceptionShouldMapToInternalErrorWithoutLeakingDetail() throws Exception {
        mockMvc.perform(get("/stub/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(ErrorCode.INTERNAL_ERROR.getCode()))
                .andExpect(jsonPath("$.message").value("系统内部错误"));
    }

    /** 仅用于触发各类异常的测试桩。 */
    @RestController
    @RequestMapping("/stub")
    static class StubController {

        @GetMapping("/task-missing")
        void taskMissing() {
            throw new BizException(ErrorCode.TASK_NOT_FOUND);
        }

        @PostMapping("/echo")
        void echo(@Valid @RequestBody EchoRequest request) {
            // 校验通过即返回 200，测试中不关注
        }

        @GetMapping("/param")
        void param(@RequestParam String required) {
            // 缺少必填参数时由框架抛出 MissingServletRequestParameterException
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("unexpected error");
        }
    }

    static class EchoRequest {

        @NotBlank(message = "不能为空")
        private String name;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}
