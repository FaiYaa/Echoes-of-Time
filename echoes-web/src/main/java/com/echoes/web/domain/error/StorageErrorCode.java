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
    CONTENT_MISSING("STORAGE_3002", "文件内容已丢失", HttpStatus.NOT_FOUND);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
