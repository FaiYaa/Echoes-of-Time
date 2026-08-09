package com.echoes.web.domain.error;

import com.echoes.common.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 相册模块错误码。 */
@Getter
@RequiredArgsConstructor
public enum MediaErrorCode implements ErrorCode {

    UNSUPPORTED_MEDIA_KIND("MEDIA_4001", "不支持的文件类型", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    EMPTY_FILE("MEDIA_4002", "上传的文件为空", HttpStatus.BAD_REQUEST),
    CONTENT_HASH_MISMATCH("MEDIA_4003", "文件内容与校验值不一致，请重新上传", HttpStatus.BAD_REQUEST),
    INVALID_CURSOR("MEDIA_4004", "分页游标不合法", HttpStatus.BAD_REQUEST),
    /** 越权访问别人的媒体也返回它：不告诉调用方"这个 id 存在但不属于你"。 */
    MEDIA_NOT_FOUND("MEDIA_4005", "媒体不存在", HttpStatus.NOT_FOUND),
    THUMBNAIL_NOT_FOUND("MEDIA_4006", "该媒体没有缩略图", HttpStatus.NOT_FOUND),
    /** 提交入库时对象键里的 ownerId 段不是当前用户——否则能把别人的对象挂到自己名下。 */
    OBJECT_KEY_MISMATCH("MEDIA_4007", "对象键与当前用户不匹配", HttpStatus.FORBIDDEN);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
