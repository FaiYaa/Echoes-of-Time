package com.echoes.common.result;

import com.echoes.common.constants.ApiConstants;
import com.echoes.common.error.ErrorCode;

/**
 * 统一响应体。所有接口一律返回本类型。
 *
 * @param success 是否成功，客户端优先判断此字段
 * @param code    业务码，成功固定为 {@code OK}，失败为 {@link ErrorCode#getCode()}
 * @param message 用户可读提示语
 * @param data    业务数据；失败时可放错误明细（如字段校验结果），无数据时为 null
 */
public record ApiResponse<T>(boolean success, String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, ApiConstants.SUCCESS_CODE, ApiConstants.SUCCESS_MESSAGE, data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, ApiConstants.SUCCESS_CODE, ApiConstants.SUCCESS_MESSAGE, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return new ApiResponse<>(false, errorCode.getCode(), errorCode.getMessage(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return new ApiResponse<>(false, errorCode.getCode(), message, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message, T data) {
        return new ApiResponse<>(false, errorCode.getCode(), message, data);
    }
}
