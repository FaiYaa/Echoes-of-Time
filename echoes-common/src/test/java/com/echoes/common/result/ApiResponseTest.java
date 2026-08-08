package com.echoes.common.result;

import com.echoes.common.error.CommonErrorCode;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void 成功响应应带固定的成功码与数据() {
        ApiResponse<String> response = ApiResponse.ok("hello");

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getCode()).isEqualTo("OK");
        assertThat(response.getMessage()).isEqualTo("success");
        assertThat(response.getData()).isEqualTo("hello");
    }

    @Test
    void 无数据的成功响应data应为null() {
        ApiResponse<Void> response = ApiResponse.ok();

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getData()).isNull();
    }

    @Test
    void 失败响应应带错误码与默认提示语() {
        ApiResponse<Void> response = ApiResponse.fail(CommonErrorCode.NOT_FOUND);

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.getCode()).isEqualTo("COMMON_0404");
        assertThat(response.getMessage()).isEqualTo("请求的资源不存在");
    }

    @Test
    void 失败响应可携带自定义提示语与明细数据() {
        ApiResponse<Map<String, String>> response = ApiResponse.fail(
                CommonErrorCode.INVALID_PARAM, "参数校验未通过", Map.of("username", "不能为空"));

        assertThat(response.getMessage()).isEqualTo("参数校验未通过");
        assertThat(response.getData()).containsEntry("username", "不能为空");
    }
}
