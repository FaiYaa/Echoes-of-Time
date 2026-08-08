package com.echoes.web.domain.port;

import com.echoes.web.domain.model.media.StagedContent;

import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;

/**
 * 媒体文件存储。
 *
 * <p><b>迭代四要把存储换成别的（大盘/对象存储）时，只需要再写一个本接口的实现</b>——
 * 所以这里的签名刻意不出现任何本地文件系统的类型（Path、File）。
 *
 * <p>写入分两阶段，因为正式存储键里含有内容哈希、而哈希必须读完整个流才知道：
 * 先 {@link #stage} 边写边算哈希，再 {@link #promote} 转正或 {@link #discard} 丢弃。
 */
public interface MediaStorage {

    /**
     * 把内容流式写入暂存区，同一遍算出 SHA-256。
     *
     * <p>内容只被读取一次，几 GB 的视频也不会进内存。
     */
    StagedContent stage(InputStreamSource content);

    /** 把暂存内容移到正式位置。目标已存在时覆盖（内容寻址下二者字节相同）。 */
    void promote(StagedContent staged, String storageKey);

    /** 丢弃暂存内容。去重命中、或流程中途失败时调用；不存在也不报错。 */
    void discard(StagedContent staged);

    /** 直接写入一小段字节。用于缩略图这类已经在内存里、无需算哈希的内容。 */
    void store(String storageKey, byte[] content);

    /** 读取内容。不存在时抛 {@link StorageErrorCode#CONTENT_MISSING}。 */
    Resource load(String storageKey);

    boolean exists(String storageKey);
}
