package com.echoes.common.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 与具体业务无关的通用错误码。业务错误码请在各自模块中定义。 */
@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {

    INVALID_PARAM("COMMON_0400", "请求参数不合法", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED("COMMON_0401", "未登录或登录已失效", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("COMMON_0403", "没有权限执行该操作", HttpStatus.FORBIDDEN),
    NOT_FOUND("COMMON_0404", "请求的资源不存在", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("COMMON_0405", "不支持的请求方法", HttpStatus.METHOD_NOT_ALLOWED),
    CONFLICT("COMMON_0409", "数据冲突，操作未完成", HttpStatus.CONFLICT),
    INTERNAL_ERROR("COMMON_0500", "系统内部错误，请稍后再试", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
