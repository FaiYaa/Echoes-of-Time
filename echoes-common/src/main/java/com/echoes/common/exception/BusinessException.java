package com.echoes.common.exception;

import com.echoes.common.error.ErrorCode;

import lombok.Getter;

/**
 * 业务异常。
 *
 * <p>业务代码遇到预期内的失败时抛出本异常，由 {@link GlobalExceptionHandler}
 * 统一转换为带错误码的 HTTP 响应。<b>不要</b>在业务代码里手写 ResponseEntity 返回错误。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final transient ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
