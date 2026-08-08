package com.echoes.web.domain.repository;

import com.echoes.web.domain.model.media.MediaItem;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 媒体项仓储。
 *
 * <p><b>约定：每个查询方法都必须带 ownerId 条件</b>，这是用户隔离的最后一道防线。
 */
public interface MediaItemRepository extends JpaRepository<MediaItem, Long> {

    /** 去重查询：这个用户是不是已经有这份内容了。 */
    Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash);

    /** 按 id 取自己的媒体项。别人的会查不到，调用方据此返回 404 而不是 403。 */
    Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId);

    /** 批量去重检查：从给定哈希里挑出这个用户已经有的。 */
    @Query("select m.contentHash from MediaItem m where m.ownerId = :ownerId and m.contentHash in :hashes")
    Set<String> findExistingHashes(@Param("ownerId") Long ownerId,
                                   @Param("hashes") Collection<String> hashes);

    /** 网格第一页。 */
    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findFirstPage(@Param("ownerId") Long ownerId, Limit limit);

    /**
     * 网格后续页：取排在锚点之后的项。
     *
     * <p>keyset 分页而非 offset 分页——后台补传会把老照片插进列表中间，
     * offset 分页在这种情况下会重复和漏项。
     */
    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
              and (m.capturedAt < :capturedAt
                   or (m.capturedAt = :capturedAt and m.id < :id))
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findAfterCursor(@Param("ownerId") Long ownerId,
                                    @Param("capturedAt") Instant capturedAt,
                                    @Param("id") Long id,
                                    Limit limit);
}
