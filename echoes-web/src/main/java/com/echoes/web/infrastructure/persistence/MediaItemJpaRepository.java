package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaKind;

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
 * Spring Data 生成的媒体项仓储。
 *
 * <p>包级私有：它是 {@link MediaItemRepositoryImpl} 的实现细节，领域层与应用层都不该看见它，
 * 只能通过 {@code domain.repository.MediaItemRepository} 访问。
 */
interface MediaItemJpaRepository extends JpaRepository<MediaItem, Long> {

    Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash);

    Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId);

    @Query("select m.contentHash from MediaItem m where m.ownerId = :ownerId and m.contentHash in :hashes")
    Set<String> findExistingHashes(@Param("ownerId") Long ownerId,
                                   @Param("hashes") Collection<String> hashes);

    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
              and (:kind is null or m.kind = :kind)
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findFirstPage(@Param("ownerId") Long ownerId,
                                  @Param("kind") MediaKind kind,
                                  Limit limit);

    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
              and (:kind is null or m.kind = :kind)
              and (m.capturedAt < :capturedAt
                   or (m.capturedAt = :capturedAt and m.id < :id))
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findAfterCursor(@Param("ownerId") Long ownerId,
                                    @Param("kind") MediaKind kind,
                                    @Param("capturedAt") Instant capturedAt,
                                    @Param("id") Long id,
                                    Limit limit);

    long countByOwnerId(Long ownerId);

    long countByOwnerIdAndKind(Long ownerId, MediaKind kind);
}
