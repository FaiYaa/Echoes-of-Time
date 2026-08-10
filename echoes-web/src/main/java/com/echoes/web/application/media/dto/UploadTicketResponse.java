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

    /**
     * 仅 {@link #alreadyExists} 为 false 时非 null，原文件的直传目标。
     *
     * <p>对象键在 {@link UploadTarget#getObjectKey()} 里，提交入库时回传那一个——本类<b>刻意没有</b>
     * 顶层 {@code objectKey} 字段。以前有过一个，去重命中分支（{@link #alreadyExists} 为
     * true）会把它填成内部存储键 {@code MediaItem.storageKey}，而那个字段本不该离开服务端；
     * 且非去重分支里它与这里的值完全重复。
     */
    private UploadTarget upload;

    /** 仅请求 needPoster 且未命中去重时非 null，封面帧的直传目标。 */
    private UploadTarget posterUpload;
}
