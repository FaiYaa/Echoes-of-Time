package com.echoes.web.infrastructure.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/** 媒体处理配置。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ConfigurationProperties(prefix = "echoes.media")
public class MediaProperties {

    /** 缩略图长边像素上限，等比缩放。只影响缩略图，原图永远原样保存。 */
    private int thumbnailMaxEdge;

    /** 缩略图 JPEG 质量，0-1。 */
    private float thumbnailQuality;

    /** EXIF 的 DateTimeOriginal 不带时区，取不到偏移量时按这个时区解释。 */
    private ZoneId exifFallbackZone;
}
