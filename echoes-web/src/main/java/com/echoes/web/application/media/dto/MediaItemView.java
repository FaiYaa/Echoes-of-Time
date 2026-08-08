package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.MediaItem;

import java.time.Instant;

/**
 * 对外暴露的媒体项信息。
 *
 * <p>不暴露 storageKey / thumbnailKey——那是服务端内部的存储细节，客户端只需要用
 * {@code /api/media/{id}/thumbnail} 与 {@code /api/media/{id}/original} 取内容。
 *
 * @param width          客户端拿它做网格布局，避免图片加载完才知道宽高导致的跳动
 * @param contentHash    回传给客户端，便于它在本地建立"这张已经备份过"的映射
 * @param thumbnailReady 为 false 时客户端应显示占位图
 */
public record MediaItemView(Long id,
                            String kind,
                            String originalFilename,
                            String contentType,
                            long fileSize,
                            Integer width,
                            Integer height,
                            Instant capturedAt,
                            String contentHash,
                            boolean thumbnailReady) {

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
