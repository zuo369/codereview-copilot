package cn.csu.crc.common.api;

import cn.csu.crc.common.error.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一响应体与分页载荷的行为测试，确保与契约 {@code {code, message, data}} 一致。
 */
class ApiResponseTest {

    @Test
    void okShouldWrapDataWithSuccessCode() {
        ApiResponse<String> response = ApiResponse.ok("payload");

        assertThat(response.getCode()).isZero();
        assertThat(response.getMessage()).isEqualTo("ok");
        assertThat(response.getData()).isEqualTo("payload");
    }

    @Test
    void okWithoutDataShouldKeepNullData() {
        ApiResponse<Void> response = ApiResponse.ok();

        assertThat(response.getCode()).isZero();
        assertThat(response.getMessage()).isEqualTo("ok");
        assertThat(response.getData()).isNull();
    }

    @Test
    void failShouldUseErrorCodeDefaults() {
        ApiResponse<Void> response = ApiResponse.fail(ErrorCode.PARAM_INVALID);

        assertThat(response.getCode()).isEqualTo(2001);
        assertThat(response.getMessage()).isEqualTo("请求参数不合法");
        assertThat(response.getData()).isNull();
    }

    @Test
    void failShouldOverrideMessageWhenProvided() {
        ApiResponse<Void> response = ApiResponse.fail(ErrorCode.PARAM_INVALID, "path 不能为空");

        assertThat(response.getCode()).isEqualTo(2001);
        assertThat(response.getMessage()).isEqualTo("path 不能为空");
    }

    @Test
    void pageResultShouldCarryTotalAndComputeTotalPages() {
        PageResult<String> page = PageResult.of(21, 2, 20, List.of("a"));

        assertThat(page.getTotal()).isEqualTo(21);
        assertThat(page.getPage()).isEqualTo(2);
        assertThat(page.getPageSize()).isEqualTo(20);
        assertThat(page.getItems()).containsExactly("a");
        assertThat(page.getTotalPages()).isEqualTo(2);
    }

    @Test
    void pageResultShouldReturnZeroPagesWhenPageSizeInvalid() {
        assertThat(PageResult.of(10, 1, 0, List.of()).getTotalPages()).isZero();
    }
}
