package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 从文件里读到的元数据，读不到的字段一律为 null。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaMetadata {

    /** 元数据中的拍摄时间。 */
    private Instant capturedAt;

    /** 像素宽。 */
    private Integer width;

    /** 像素高。 */
    private Integer height;

    /** 什么都没读到。注意它是可变对象，调用方不得修改。 */
    public static MediaMetadata empty() {
        return new MediaMetadata(null, null, null);
    }
}
