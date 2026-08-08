package com.echoes.web.infrastructure.media;

import com.echoes.web.domain.port.ThumbnailGenerator;

import com.echoes.web.infrastructure.media.MediaProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Optional;

/**
 * 生成网格用的 JPEG 缩略图。
 *
 * <p><b>只生成第二份文件，永远不碰原图</b>——spec 的"原图原样、不压缩"是硬约束。
 *
 * <p>解不开源图时返回 {@link Optional#empty()} 而不是抛异常。这不是罕见分支：
 * iPhone 默认拍的 HEIC、以及所有视频，Java 的 ImageIO 都解不开。这些情况下客户端应当
 * 随原文件带一张封面帧（{@code poster}），由 {@code MediaUploadService} 改用它作为源图。
 *
 * <p>Thumbnailator 会自动按 EXIF Orientation 旋转，竖拍照片的缩略图不会躺倒。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ThumbnailatorThumbnailGenerator implements ThumbnailGenerator {

    private static final String OUTPUT_FORMAT = "jpg";

    private final MediaProperties mediaProperties;

    @Override
    public Optional<byte[]> generate(InputStreamSource source) {
        try (InputStream in = source.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thumbnails.of(in)
                    .size(mediaProperties.thumbnailMaxEdge(), mediaProperties.thumbnailMaxEdge())
                    .keepAspectRatio(true)
                    .outputFormat(OUTPUT_FORMAT)
                    .outputQuality(mediaProperties.thumbnailQuality())
                    .toOutputStream(out);
            return Optional.of(out.toByteArray());
        } catch (Exception ex) {
            log.debug("生成缩略图失败，该项将没有缩略图: {}", ex.toString());
            return Optional.empty();
        }
    }
}
