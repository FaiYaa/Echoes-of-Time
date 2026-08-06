package com.echoes.common.error;

import org.springframework.http.HttpStatus;

/**
 * 错误码契约。
 *
 * <p>各业务模块自行定义枚举实现本接口（例如 AuthErrorCode、UserErrorCode），
 * 全局异常处理器只依赖本接口，新增错误码无需改动公共代码。
 *
 * <p>编码约定：{@code 模块前缀_四位数字}，如 {@code COMMON_0404}、{@code AUTH_1001}。
 */
public interface ErrorCode {

    /** 对外暴露的错误码，客户端据此做分支处理，一旦发布不要修改。 */
    String getCode();

    /** 默认的用户可读提示语。 */
    String getMessage();

    /** 该错误对应的 HTTP 状态码。 */
    HttpStatus getHttpStatus();
}
