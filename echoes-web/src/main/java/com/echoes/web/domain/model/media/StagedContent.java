package com.echoes.web.domain.model.media;

/**
 * 已写入暂存区、但还没转正的内容。
 *
 * @param stagingKey 暂存位置的不透明标识，只有 {@link MediaStorage} 自己认识
 * @param sha256Hex  内容的 SHA-256（小写十六进制），既是去重依据也是完整性校验值
 * @param size       字节数
 */
public record StagedContent(String stagingKey, String sha256Hex, long size) {
}
