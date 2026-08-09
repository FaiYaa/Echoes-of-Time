package com.echoes.web.application.media.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 对外暴露的媒体项信息。
 *
 * <p><b>不暴露 storageKey / posterKey，也不暴露 provider</b>——字节存在哪、怎么分目录，
 * 全是服务端内部的事。客户端只认这里的两个 URL，直连存储取内容。
 *
 * <p>本类<b>没有静态工厂</b>：两个 URL 要向存储签发，只能由
 * {@code MediaItemViewAssembler} 组装。别再给它加 {@code from(MediaItem)}——
 * 那个入口拿不到存储，只会诱使调用方绕开按行分发。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaItemView {

    private Long id;

    private String kind;

    private String originalFilename;

    private String contentType;

    private long fileSize;

    /** 客户端拿它做网格布局，避免图片加载完才知道宽高导致的跳动。 */
    private Integer width;

    private Integer height;

    private Instant capturedAt;

    /** 回传给客户端，便于它在本地建立「这张已经备份过」的映射。 */
    private String contentHash;

    /** 原文件的签名 URL，自带鉴权，客户端不需要再带 Authorization 头。 */
    private String originalUrl;

    /**
     * 缩略图的签名 URL。
     *
     * <p>为 null 时（视频与 HEIC 又没有封面帧）该字段在 {@code non_null} 配置下
     * <b>整个不出现</b>，客户端要容忍缺失并显示占位图。
     */
    private String thumbnailUrl;
}
