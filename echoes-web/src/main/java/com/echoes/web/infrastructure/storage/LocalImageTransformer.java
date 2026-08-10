package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;

import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 本地按需派生图。
 *
 * <p>对象存储的图片处理服务是「首次请求时处理、之后走缓存」，这里做同一件事。
 *
 * <p><b>只产出第二份文件，永远不碰原图</b>——「原图原样、不压缩」是硬约束。
 *
 * <p>解不开源图时返回 {@code false} 而不是抛异常。这不是罕见分支：iPhone 默认拍的
 * HEIC 与所有视频，Java 的 ImageIO 都解不开，调用方据此回退到客户端上传的封面帧。
 */
@Slf4j
class LocalImageTransformer {

    private static final String OUTPUT_FORMAT = "jpg";
    private static final double OUTPUT_QUALITY = 0.8;

    /** @return 成功 true；源图无法解码 false（不留下任何半成品文件） */
    boolean transform(Path source, Path target, ImageTransform transform) {
        Path temp = null;
        try {
            Files.createDirectories(target.getParent());
            // 先写临时文件再原子改名：并发请求同一张派生图时不会读到写了一半的文件
            temp = Files.createTempFile(target.getParent(), ".derived-", ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                Thumbnails.of(source.toFile())
                        .size(transform.getMaxEdge(), transform.getMaxEdge())
                        .keepAspectRatio(true)
                        .outputFormat(OUTPUT_FORMAT)
                        .outputQuality(OUTPUT_QUALITY)
                        .toOutputStream(out);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (Exception ex) {
            log.debug("生成派生图失败，调用方应回退到封面帧: {}", ex.toString());
            deleteQuietly(temp);
            return false;
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("清理派生图临时文件失败: {}", path, ex);
        }
    }
}
