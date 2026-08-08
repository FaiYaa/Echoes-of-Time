package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.MediaItem;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 对外暴露的媒体项信息。
 *
 * <p>不暴露 storageKey / thumbnailKey——那是服务端内部的存储细节，客户端只需要用
 * {@code /api/media/{id}/thumbnail} 与 {@code /api/media/{id}/original} 取内容。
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

    /** 为 false 时客户端应显示占位图。 */
    private boolean thumbnailReady;

    public static MediaItemView from(MediaItem item) {
        return new MediaItemView(
                item.getId(),
                item.getKind().name(),
                item.getOriginalFilename(),
                item.getContentType(),
                item.getFileSize(),
                item.getWidth(),
                item.getHeight(),
                item.getCapturedAt(),
                item.getContentHash(),
                item.getThumbnailKey() != null);
    }
}
