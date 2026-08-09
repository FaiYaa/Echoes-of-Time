package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.MediaConstants;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 提交入库的请求：客户端已经把字节 PUT 到对象存储，来把这一项登记进库。
 *
 * <p>请求里不带文件大小——那以存储里实测的为准，客户端说了不算。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaCommitRequest {

    /** 申请票据时服务端给出的对象键，原样回传。 */
    @NotBlank(message = "对象键不能为空")
    private String objectKey;

    /** 客户端算的 SHA-256，大小写均可，服务端统一转小写处理。 */
    @NotBlank(message = "内容哈希不能为空")
    @Pattern(regexp = MediaConstants.CONTENT_HASH_PATTERN, message = "内容哈希必须是 64 位十六进制的 SHA-256")
    private String contentHash;

    /** 用来定扩展名与媒体类型，不认识的扩展名会被拒收。 */
    @NotBlank(message = "文件名不能为空")
    private String filename;

    /** 客户端从系统相册读到的拍摄时刻（ISO-8601 绝对时刻），可选但强烈建议。 */
    private Instant capturedAt;

    /** 封面帧的对象键，可选；只有申请票据时 needPoster=true 才会有。 */
    private String posterObjectKey;
}
