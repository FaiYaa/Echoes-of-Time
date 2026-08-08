package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.UploadTicketStatus;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data 生成的直传票据仓储。
 *
 * <p>包级私有：它是 {@link MediaUploadTicketRepositoryImpl} 的实现细节，领域层与应用层都不该看见它，
 * 只能通过 {@code domain.repository.MediaUploadTicketRepository} 访问。
 */
interface MediaUploadTicketJpaRepository extends JpaRepository<MediaUploadTicket, Long> {

    Optional<MediaUploadTicket> findByStorageProviderAndObjectKey(String storageProvider, String objectKey);

    @Query("""
            select t from MediaUploadTicket t
            where t.status = :status and t.expiresAt < :before
            order by t.expiresAt asc
            """)
    List<MediaUploadTicket> findOrphans(@Param("status") UploadTicketStatus status,
                                        @Param("before") Instant before,
                                        Limit limit);
}
