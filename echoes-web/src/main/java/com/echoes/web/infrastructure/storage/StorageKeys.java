package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;

import org.springframework.util.Assert;

/**
 * 存储键生成规则（本地存储实现的内部细节）。
 *
 * <p>内容寻址：文件名就是内容的 SHA-256，同样的字节永远落在同一个位置，
 * 重复上传只是覆盖成一模一样的内容，不会产生副本。
 *
 * <p>用哈希前 4 位分两级目录，避免单个目录里塞进几十万个文件拖垮文件系统。
 */
final class StorageKeys {

    /** 缩略图统一转成 JPEG。 */
    static final String THUMBNAIL_EXTENSION = "jpg";

    private static final String ORIGINAL_PREFIX = "originals";
    private static final String THUMBNAIL_PREFIX = "thumbnails";
    private static final String POSTER_PREFIX = "posters";
    private static final String DERIVED_PREFIX = "derived";
    private static final int FANOUT_LENGTH = 4;

    private StorageKeys() {
    }

    /** 原文件的存储键。 */
    static String original(Long ownerId, String contentHash, String extension) {
        return build(ORIGINAL_PREFIX, ownerId, contentHash, extension);
    }

    /** 缩略图的存储键，与原文件分树存放，方便将来单独迁移或重建。 */
    static String thumbnail(Long ownerId, String contentHash) {
        return build(THUMBNAIL_PREFIX, ownerId, contentHash, THUMBNAIL_EXTENSION);
    }

    /**
     * 客户端上传的封面帧：视频与 HEIC 的缩略图来源，Java 解不开它们的原文件。
     *
     * <p><b>键里内嵌的是原文件的哈希，不是封面帧自己的</b>——服务端根本不知道封面帧的哈希
     * （申请票据时客户端只报了原文件的）。这样定还有个好处：同一个视频重复上传拿到同一个
     * 封面帧键，去重天然成立。代价是这个键不能用来校验封面帧自身的内容，见 {@link #isSelfAddressed}。
     */
    static String poster(Long ownerId, String contentHash) {
        return build(POSTER_PREFIX, ownerId, contentHash, THUMBNAIL_EXTENSION);
    }

    /**
     * 这个键内嵌的哈希，是否就是它自己那份字节的哈希。
     *
     * <p>只有原文件是。写入时能不能拿键里的哈希去核对刚收到的字节，全看这一条。
     */
    static boolean isSelfAddressed(String objectKey) {
        return objectKey != null && objectKey.startsWith(ORIGINAL_PREFIX + "/");
    }

    /**
     * 按需派生图的缓存位置。
     *
     * <p>键里同时含源对象键与处理参数——换个尺寸必须是另一个文件，否则会读到旧图。
     * 源对象键本身内容寻址，所以源变了派生键也跟着变，不存在陈旧缓存。
     */
    static String derived(String sourceObjectKey, ImageTransform transform) {
        Assert.hasText(sourceObjectKey, "sourceObjectKey 不能为空");
        Assert.notNull(transform, "transform 不能为空");
        return "%s/%d/%s.%s".formatted(DERIVED_PREFIX, transform.getMaxEdge(),
                sourceObjectKey.replace('/', '_'), THUMBNAIL_EXTENSION);
    }

    private static String build(String prefix, Long ownerId, String contentHash, String extension) {
        Assert.notNull(ownerId, "ownerId 不能为空");
        Assert.hasText(contentHash, "contentHash 不能为空");
        Assert.isTrue(contentHash.length() >= FANOUT_LENGTH, "contentHash 至少需要 4 个字符");
        Assert.hasText(extension, "extension 不能为空");
        return "%s/%d/%s/%s/%s.%s".formatted(prefix, ownerId,
                contentHash.substring(0, 2), contentHash.substring(2, 4), contentHash, extension);
    }
}
