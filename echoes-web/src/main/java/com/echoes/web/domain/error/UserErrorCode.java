package com.echoes.web.domain.error;

import com.echoes.common.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 用户模块错误码。 */
@Getter
@RequiredArgsConstructor
public enum UserErrorCode implements ErrorCode {

    USER_NOT_FOUND("USER_2001", "用户不存在", HttpStatus.NOT_FOUND),
    USERNAME_ALREADY_EXISTS("USER_2002", "用户名已被占用", HttpStatus.CONFLICT),
    PASSWORD_INCORRECT("USER_2003", "原密码不正确", HttpStatus.UNAUTHORIZED),
    NEW_PASSWORD_SAME_AS_OLD("USER_2004", "新密码不能与原密码相同", HttpStatus.BAD_REQUEST);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
