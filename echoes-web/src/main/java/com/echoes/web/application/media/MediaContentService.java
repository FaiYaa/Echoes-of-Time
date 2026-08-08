package com.echoes.web.application.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.media.dto.MediaContent;
import com.echoes.web.domain.error.MediaErrorCode;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.port.MediaStorage;
import com.echoes.web.domain.repository.MediaItemRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 定位并校验媒体内容的归属，真正的字节传输交给 Spring MVC。 */
@Service
@RequiredArgsConstructor
public class MediaContentService {

    private static final String THUMBNAIL_ETAG_SUFFIX = "-thumb";
    /** 缩略图一律是 JPEG，见 ThumbnailGenerator 端口约定。 */
    private static final String THUMBNAIL_FILENAME_SUFFIX = ".jpg";

    private final MediaItemRepository mediaItemRepository;
    private final MediaStorage mediaStorage;

    @Transactional(readOnly = true)
    public MediaContent loadOriginal(Long ownerId, Long mediaId) {
        MediaItem item = requireOwned(ownerId, mediaId);
        return new MediaContent(
                mediaStorage.load(item.getStorageKey()),
                item.getContentType(),
                item.getOriginalFilename(),
                item.getContentHash());
    }

    @Transactional(readOnly = true)
    public MediaContent loadThumbnail(Long ownerId, Long mediaId) {
        MediaItem item = requireOwned(ownerId, mediaId);
        if (item.getThumbnailKey() == null) {
            throw new BusinessException(MediaErrorCode.THUMBNAIL_NOT_FOUND);
        }
        return new MediaContent(
                mediaStorage.load(item.getThumbnailKey()),
                MediaType.IMAGE_JPEG_VALUE,
                item.getContentHash() + THUMBNAIL_FILENAME_SUFFIX,
                item.getContentHash() + THUMBNAIL_ETAG_SUFFIX);
    }

    /**
     * 取自己的媒体项。
     *
     * <p>别人的一律按"不存在"处理：返回 403 等于确认"这个 id 存在，只是不属于你"，
     * 那是可以用来枚举别人有多少内容的信息泄漏。
     */
    private MediaItem requireOwned(Long ownerId, Long mediaId) {
        return mediaItemRepository.findByIdAndOwnerId(mediaId, ownerId)
                .orElseThrow(() -> new BusinessException(MediaErrorCode.MEDIA_NOT_FOUND));
    }
}
