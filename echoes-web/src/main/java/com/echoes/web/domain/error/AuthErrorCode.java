package com.echoes.web.domain.error;

import com.echoes.common.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 认证模块错误码。这是"业务模块自定义错误码"的范例：只需实现 ErrorCode，无需改动公共代码。 */
@Getter
@RequiredArgsConstructor
public enum AuthErrorCode implements ErrorCode {

    BAD_CREDENTIALS("AUTH_1001", "用户名或密码不正确", HttpStatus.UNAUTHORIZED),
    ACCOUNT_DISABLED("AUTH_1002", "账号已被停用，请联系管理员", HttpStatus.FORBIDDEN);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
