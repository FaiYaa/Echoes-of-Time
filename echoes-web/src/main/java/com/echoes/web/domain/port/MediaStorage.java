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
 * <p>写入分两阶段，因为存放位置由内容哈希决定、而哈希必须读完整个流才知道：
 * 先 {@link #stage} 边写边算哈希，再 {@link #promoteOriginal} 转正或 {@link #discard} 丢弃。
 *
 * <p><b>存储键由实现自己决定并返回，调用方不参与拼装。</b>路径怎么分目录、怎么内容寻址，
 * 全是存储实现的内部事务；应用层只负责把返回的键存进 {@code MediaItem}，
 * 之后凭它 {@link #load}。
 */
public interface MediaStorage {

    /**
     * 把内容流式写入暂存区，同一遍算出 SHA-256。
     *
     * <p>内容只被读取一次，几 GB 的视频也不会进内存。
     */
    StagedContent stage(InputStreamSource content);

    /**
     * 把暂存内容转为某个用户的正式原文件。
     *
     * @param extension 小写扩展名，实现可用它保留文件类型信息
     * @return 该内容的存储键，调用方需持久化它
     */
    String promoteOriginal(StagedContent staged, Long ownerId, String extension);

    /** 丢弃暂存内容。去重命中、或流程中途失败时调用；不存在也不报错。 */
    void discard(StagedContent staged);

    /**
     * 存放一张已在内存里的缩略图。
     *
     * @return 缩略图的存储键，调用方需持久化它
     */
    String storeThumbnail(Long ownerId, String contentHash, byte[] content);

    /** 按存储键读取内容。不存在时抛 {@code StorageErrorCode.CONTENT_MISSING}。 */
    Resource load(String storageKey);

    boolean exists(String storageKey);
}
