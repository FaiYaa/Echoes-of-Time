package com.echoes.web.domain.port;

import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.model.media.StoredObject;
import com.echoes.web.domain.model.media.UploadTarget;

import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;

import java.util.Optional;

/**
 * 媒体文件存储。
 *
 * <p><b>要把存储换成别的（对象存储 + CDN）时，只需要再写一个本接口的实现</b>——
 * 所以这里的签名刻意不出现任何本地文件系统的类型（Path、File）。
 *
 * <p><b>存储键由实现自己决定并返回，调用方不参与拼装。</b>路径怎么分目录、怎么内容寻址，
 * 全是存储实现的内部事务；应用层只负责把返回的键存进 {@code MediaItem}，之后凭它取内容。
 *
 * <p>本接口目前承载两条路径：
 * <ul>
 *   <li><b>URL 直传路径</b>（{@link #issueUpload} 等）：字节不穿过本服务，客户端拿签名 URL 直连存储；</li>
 *   <li><b>老的 multipart 路径</b>（{@link #stage} 等）：字节经由本服务落盘，Task 9 会删除。</li>
 * </ul>
 */
public interface MediaStorage {

    // ===== URL 直传路径 =====

    /** 本实现的名字，与 {@code media_item.storage_provider} 的取值一致（如 {@code local}、{@code oss}）。 */
    String provider();

    /**
     * 签发一个直传 URL。
     *
     * <p>属于 URL 直传路径。存储键由实现自己决定并放进返回值——调用方不参与拼装路径。
     *
     * @param extension   小写扩展名，如 {@code jpg}
     * @param contentType 回传给客户端、要求它 PUT 时带上的 Content-Type
     */
    UploadTarget issueUpload(Long ownerId, String contentHash, String extension,
                             String contentType, ObjectPurpose purpose);

    /**
     * 签发该对象的下载 URL。
     *
     * <p>属于 URL 直传路径。
     */
    String issueDownloadUrl(String objectKey);

    /**
     * 签发该对象的缩略图 URL。
     *
     * <p>属于 URL 直传路径。
     *
     * <p>本实现无法为这个对象产出缩略图时返回 {@link Optional#empty()}——调用方据此回退到封面帧。
     */
    Optional<String> issueThumbnailUrl(String objectKey, int maxEdge);

    /**
     * 校验对象确实已上传且内容哈希相符。
     *
     * <p>属于 URL 直传路径：字节没经过本服务，入库前必须回头向存储确认一次，
     * 否则库里会出现指向空气的记录。
     *
     * @param expectedHash 期望的内容 SHA-256；<b>为空表示只校验存在性</b>，
     *                     用于封面帧这类服务端根本不知道其哈希的对象
     * @throws com.echoes.common.exception.BusinessException 对象不存在时抛
     *         {@code StorageErrorCode.OBJECT_NOT_UPLOADED}；实际内容哈希与期望不符时抛
     *         {@code MediaErrorCode.CONTENT_HASH_MISMATCH}
     */
    StoredObject requireUploaded(String objectKey, String expectedHash);

    // ===== 老的 multipart 路径 =====

    /**
     * 把内容流式写入暂存区，同一遍算出 SHA-256。
     *
     * <p>内容只被读取一次，几 GB 的视频也不会进内存。
     *
     * @deprecated 老的 multipart 路径专用，Task 9 会删除
     */
    StagedContent stage(InputStreamSource content);

    /**
     * 把暂存内容转为某个用户的正式原文件。
     *
     * @param extension 小写扩展名，实现可用它保留文件类型信息
     * @return 该内容的存储键，调用方需持久化它
     * @deprecated 老的 multipart 路径专用，Task 9 会删除
     */
    String promoteOriginal(StagedContent staged, Long ownerId, String extension);

    /**
     * 丢弃暂存内容。去重命中、或流程中途失败时调用；不存在也不报错。
     *
     * @deprecated 老的 multipart 路径专用，Task 9 会删除
     */
    void discard(StagedContent staged);

    /**
     * 存放一张已在内存里的缩略图。
     *
     * @return 缩略图的存储键，调用方需持久化它
     * @deprecated 老的 multipart 路径专用，Task 9 会删除
     */
    String storeThumbnail(Long ownerId, String contentHash, byte[] content);

    /** 按存储键读取内容。不存在时抛 {@code StorageErrorCode.CONTENT_MISSING}。 */
    Resource load(String storageKey);

    boolean exists(String storageKey);
}
