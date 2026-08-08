package com.echoes.web.domain.model.media;

/**
 * 媒体大类。
 *
 * <p>刻意不叫 MediaType——那个名字会和 {@code org.springframework.http.MediaType} 撞车。
 */
public enum MediaKind {

    /** 照片。 */
    IMAGE,

    /** 视频。 */
    VIDEO
}
