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



    /** EXIF 的 DateTimeOriginal 不带时区，取不到偏移量时按这个时区解释。 */
    private ZoneId exifFallbackZone;
}
