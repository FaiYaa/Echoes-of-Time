package com.echoes.web.domain.service;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.MediaErrorCode;
import com.echoes.web.domain.model.media.MediaKind;

import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;

/**
 * 按文件扩展名识别媒体类型。
 *
 * <p>不用 multipart part 上的 Content-Type：各端填得五花八门，很多直接是
 * {@code application/octet-stream}，反倒是文件名后缀稳定。
 *
 * <p>白名单之外的一律拒收——宁可 415 让客户端知道，也不要往库里塞一个不知道怎么渲染的东西。
 */
public final class MediaTypeResolver {

    private static final Map<String, ResolvedMediaType> BY_EXTENSION = Map.ofEntries(
            image("jpg", "image/jpeg"),
            image("jpeg", "image/jpeg"),
            image("png", "image/png"),
            image("gif", "image/gif"),
            image("webp", "image/webp"),
            image("bmp", "image/bmp"),
            image("heic", "image/heic"),
            image("heif", "image/heif"),
            image("dng", "image/x-adobe-dng"),
            video("mp4", "video/mp4"),
            video("mov", "video/quicktime"),
            video("m4v", "video/x-m4v"),
            video("3gp", "video/3gpp"),
            video("avi", "video/x-msvideo"),
            video("mkv", "video/x-matroska"));

    private MediaTypeResolver() {
    }

    /**
     * @param originalFilename 客户端提交的文件名，可以带路径
     * @throws BusinessException 扩展名不在白名单内时抛 {@link MediaErrorCode#UNSUPPORTED_MEDIA_KIND}
     */
    public static ResolvedMediaType resolve(String originalFilename) {
        String extension = StringUtils.getFilenameExtension(StringUtils.getFilename(originalFilename));
        if (!StringUtils.hasText(extension)) {
            throw new BusinessException(MediaErrorCode.UNSUPPORTED_MEDIA_KIND);
        }
        ResolvedMediaType resolved = BY_EXTENSION.get(extension.toLowerCase(Locale.ROOT));
        if (resolved == null) {
            throw new BusinessException(MediaErrorCode.UNSUPPORTED_MEDIA_KIND);
        }
        return resolved;
    }

    private static Map.Entry<String, ResolvedMediaType> image(String extension, String contentType) {
        return Map.entry(extension, new ResolvedMediaType(MediaKind.IMAGE, contentType, extension));
    }

    private static Map.Entry<String, ResolvedMediaType> video(String extension, String contentType) {
        return Map.entry(extension, new ResolvedMediaType(MediaKind.VIDEO, contentType, extension));
    }

    /** 识别结果。 */
    @lombok.Data
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class ResolvedMediaType {

        /** 大类。 */
        private MediaKind kind;

        /** 回传给客户端的 MIME 类型。 */
        private String contentType;

        /** 小写扩展名，参与存储键的生成。 */
        private String extension;
    }
}
