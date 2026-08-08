package com.echoes.web.domain.model.media;

/**
 * 相册模块常量。
 *
 * <p>只在本 feature 内使用的常量放这里；跨 feature 复用的才进 {@code com.echoes.common.constants}。
 */
public final class MediaConstants {

    /** 一次去重检查最多允许提交的哈希个数，防止客户端一把梭几万条把 SQL 打爆。 */
    public static final int SYNC_CHECK_MAX_HASHES = 500;

    /** SHA-256 的十六进制表示。 */
    public static final String CONTENT_HASH_PATTERN = "^[0-9a-fA-F]{64}$";

    private MediaConstants() {
    }
}
