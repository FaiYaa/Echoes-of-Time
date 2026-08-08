package com.echoes.web.domain.model.media;

import java.time.Instant;

/**
 * 从文件里读到的元数据，读不到的字段一律为 null。
 *
 * @param capturedAt 元数据中的拍摄时间
 * @param width      像素宽
 * @param height     像素高
 */
public record MediaMetadata(Instant capturedAt, Integer width, Integer height) {

    /** 什么都没读到。 */
    public static final MediaMetadata EMPTY = new MediaMetadata(null, null, null);
}
