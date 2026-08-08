package com.echoes.web.domain.error;

import com.echoes.common.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 存储层错误码。 */
@Getter
@RequiredArgsConstructor
public enum StorageErrorCode implements ErrorCode {

    STORAGE_FAILURE("STORAGE_3001", "文件存储失败，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR),
    CONTENT_MISSING("STORAGE_3002", "文件内容已丢失", HttpStatus.NOT_FOUND),
    SIGNATURE_INVALID("STORAGE_3003", "访问凭证无效", HttpStatus.FORBIDDEN),
    SIGNATURE_EXPIRED("STORAGE_3004", "访问凭证已过期，请重新获取", HttpStatus.FORBIDDEN),
    OBJECT_NOT_UPLOADED("STORAGE_3005", "文件尚未上传完成", HttpStatus.CONFLICT),
    UNKNOWN_PROVIDER("STORAGE_3006", "存储配置有误，请联系管理员", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
