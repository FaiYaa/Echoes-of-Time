package com.echoes.web.infrastructure.storage;

import org.springframework.util.Assert;

/**
 * 存储键生成规则。
 *
 * <p>内容寻址：文件名就是内容的 SHA-256，同样的字节永远落在同一个位置，
 * 重复上传只是覆盖成一模一样的内容，不会产生副本。
 *
 * <p>用哈希前 4 位分两级目录，避免单个目录里塞进几十万个文件拖垮文件系统。
 */
public final class StorageKeys {

    /** 缩略图统一转成 JPEG。 */
    public static final String THUMBNAIL_EXTENSION = "jpg";

    private static final String ORIGINAL_PREFIX = "originals";
    private static final String THUMBNAIL_PREFIX = "thumbnails";
    private static final int FANOUT_LENGTH = 4;

    private StorageKeys() {
    }

    /** 原文件的存储键。 */
    public static String original(Long ownerId, String contentHash, String extension) {
        return build(ORIGINAL_PREFIX, ownerId, contentHash, extension);
    }

    /** 缩略图的存储键，与原文件分树存放，方便将来单独迁移或重建。 */
    public static String thumbnail(Long ownerId, String contentHash) {
        return build(THUMBNAIL_PREFIX, ownerId, contentHash, THUMBNAIL_EXTENSION);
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
