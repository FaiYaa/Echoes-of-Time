package com.echoes.web.domain.repository;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaKind;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 媒体项仓储。
 *
 * <p>领域层只声明「需要什么」，不关心用什么持久化技术。签名里刻意不出现 Spring Data 的
 * {@code Limit}/{@code Sort}/{@code Page}——那些是实现细节，出现在这里就等于把领域层
 * 绑死在 Spring Data 上。实现见 {@code infrastructure.persistence.MediaItemRepositoryImpl}。
 *
 * <p><b>约定：每个查询方法都必须带 ownerId 条件</b>，这是用户隔离的最后一道防线。
 */
public interface MediaItemRepository {

    MediaItem save(MediaItem item);

    /** 立即写库并触发约束检查。上传流程靠它捕获唯一约束冲突并转成「去重命中」。 */
    MediaItem saveAndFlush(MediaItem item);

    /** 去重查询：这个用户是不是已经有这份内容了。 */
    Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash);

    /** 按 id 取自己的媒体项。别人的会查不到，调用方据此返回 404 而不是 403。 */
    Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId);

    /** 批量去重检查：从给定哈希里挑出这个用户已经有的。 */
    Set<String> findExistingHashes(Long ownerId, Collection<String> hashes);

    /** 网格第一页，按拍摄时间倒序、id 倒序。{@code kind} 为 null 表示不筛选。 */
    List<MediaItem> findFirstPage(Long ownerId, MediaKind kind, int limit);

    /**
     * 网格后续页：取排在锚点 {@code (capturedAt, id)} 之后的项。{@code kind} 为 null 表示不筛选。
     *
     * <p>keyset 分页而非 offset 分页——后台补传会把老照片插进列表中间，
     * offset 分页在这种情况下会重复和漏项。
     */
    List<MediaItem> findAfterCursor(Long ownerId, MediaKind kind, Instant capturedAt, Long id, int limit);

    /** 这个用户一共备份了多少项。 */
    long countByOwnerId(Long ownerId);

    /** 这个用户某一类别备份了多少项。 */
    long countByOwnerIdAndKind(Long ownerId, MediaKind kind);

    /** 全部媒体项，仅测试与运维用。 */
    List<MediaItem> findAll();

    long count();

    void deleteAll();
}
