package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.MediaConstants;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 申请上传票据的请求：客户端上传字节之前先来换一张可直传的签名 URL。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadTicketRequest {

    /** 客户端算的 SHA-256，大小写均可，服务端统一转小写处理。 */
    @NotBlank(message = "内容哈希不能为空")
    @Pattern(regexp = MediaConstants.CONTENT_HASH_PATTERN, message = "内容哈希必须是 64 位十六进制的 SHA-256")
    private String contentHash;

    /** 用来定扩展名与媒体类型，不认识的扩展名会被拒收。 */
    @NotBlank(message = "文件名不能为空")
    private String filename;

    @Positive(message = "文件大小必须是正数")
    private long fileSize;

    /** 视频与 HEIC 应传 true，服务端会额外下发一个封面帧上传 URL。 */
    private boolean needPoster;
}
