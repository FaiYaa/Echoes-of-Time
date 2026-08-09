package com.echoes.web.application.media;

import com.echoes.web.application.media.dto.MediaItemView;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.port.MediaStorage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * 把一行 {@link MediaItem} 组装成客户端要的 {@link MediaItemView}，其中两个 URL 现签发。
 *
 * <p><b>存储一律用 {@code registry.of(行上的 provider)} 取，绝不用 {@code registry.current()}。</b>
 * {@code current()} 是给写用的（新上传落到配置开关指定的存储），读必须按行——否则把开关从
 * {@code local} 翻到 {@code oss} 的那一刻，所有存量照片的 URL 都会指向 OSS 上根本不存在的对象，
 * 整个相册当场全白。用错了功能表面完全正常，只在切换存储那天才炸，所以这条不变式值得单列一个类看着。
 *
 * <p>产出 {@code MediaItemView} 的地方只有本类一处，{@code MediaItemView} 也刻意没有静态工厂：
 * 入口收敛成一个，上面那条不变式才守得住。
 */
@Service
@RequiredArgsConstructor
public class MediaItemViewAssembler {

    /**
     * 缩略图的长边像素。
     *
     * <p>取 512 是为了在高清屏的网格里放大也不糊，同时远小于原图；派生图按尺寸缓存，
     * 改这个值等于让所有缩略图重新生成一遍，不要随手动。
     */
    private static final int THUMBNAIL_EDGE = 512;

    private final MediaStorageRegistry mediaStorageRegistry;

    /**
     * @throws com.echoes.common.exception.BusinessException 行上的 provider 没有对应实现时抛
     *         {@code StorageErrorCode.UNKNOWN_PROVIDER}——宁可整页报错，也不能静默下发一个
     *         由别的存储签出的、必然 404 的 URL
     */
    public MediaItemView toView(MediaItem item) {
        MediaStorage storage = mediaStorageRegistry.of(item.getStorageProvider());
        String originalUrl = storage.issueDownloadUrl(item.getStorageKey());

        // 先问原文件所在的存储能不能就地派生缩略图（JPEG/PNG 这类能），不能才回退到客户端传的封面帧。
        // 回退这一支用 getPosterProvider() 而不是 getStorageProvider()：两列独立就是为了将来
        // 允许原文件与封面帧分别迁移，写死成同一个的话迁移到一半就会取错存储
        String thumbnailUrl = storage.issueThumbnailUrl(item.getStorageKey(), THUMBNAIL_EDGE)
                .or(() -> Optional.ofNullable(item.getPosterKey())
                        .flatMap(posterKey -> mediaStorageRegistry.of(item.getPosterProvider())
                                .issueThumbnailUrl(posterKey, THUMBNAIL_EDGE)))
                .orElse(null);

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
                originalUrl,
                thumbnailUrl);
    }

    public List<MediaItemView> toViews(List<MediaItem> items) {
        return items.stream().map(this::toView).toList();
    }
}
