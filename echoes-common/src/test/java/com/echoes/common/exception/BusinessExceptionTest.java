package com.echoes.common.exception;

import com.echoes.common.error.CommonErrorCode;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessExceptionTest {

    @Test
    void 只传错误码时应使用错误码的默认提示语() {
        BusinessException exception = new BusinessException(CommonErrorCode.NOT_FOUND);

        assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
        assertThat(exception.getMessage()).isEqualTo("请求的资源不存在");
        assertThat(exception.getErrorCode().getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void 传入自定义提示语时应覆盖默认提示语() {
        BusinessException exception = new BusinessException(CommonErrorCode.NOT_FOUND, "相册不存在");

        assertThat(exception.getMessage()).isEqualTo("相册不存在");
        assertThat(exception.getErrorCode().getCode()).isEqualTo("COMMON_0404");
    }

    @Test
    void 应保留异常原因() {
        Throwable cause = new IllegalStateException("底层错误");
        BusinessException exception =
                new BusinessException(CommonErrorCode.INTERNAL_ERROR, "处理失败", cause);

        assertThat(exception.getCause()).isSameAs(cause);
    }
}
