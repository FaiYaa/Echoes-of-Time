package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.UploadTarget;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 申请上传票据的响应。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadTicketResponse {

    /** true 表示这份内容已经备份过，客户端可跳过上传与提交。 */
    private boolean alreadyExists;

    /** 仅 {@link #alreadyExists} 为 true 时非 null，是已有的那一条媒体项。 */
    private MediaItemView item;

    /** 原文件的对象键，提交入库时要回传。 */
    private String objectKey;

    /** 仅 {@link #alreadyExists} 为 false 时非 null，原文件的直传目标。 */
    private UploadTarget upload;

    /** 仅请求 needPoster 且未命中去重时非 null，封面帧的直传目标。 */
    private UploadTarget posterUpload;
}
