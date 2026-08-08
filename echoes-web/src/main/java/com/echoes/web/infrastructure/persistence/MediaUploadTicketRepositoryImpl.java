package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 把领域仓储接口适配到 Spring Data。
 *
 * <p>这里是「int limit → Spring Data 的 {@link Limit}」这类技术转换的唯一落点，
 * 领域层因此完全不知道 Spring Data 的存在。
 */
@Repository
@RequiredArgsConstructor
class MediaUploadTicketRepositoryImpl implements MediaUploadTicketRepository {

    private final MediaUploadTicketJpaRepository jpaRepository;

    @Override
    public MediaUploadTicket save(MediaUploadTicket ticket) {
        return jpaRepository.save(ticket);
    }

    @Override
    public Optional<MediaUploadTicket> findByStorageProviderAndObjectKey(String storageProvider, String objectKey) {
        return jpaRepository.findByStorageProviderAndObjectKey(storageProvider, objectKey);
    }

    @Override
    public List<MediaUploadTicket> findOrphans(Instant before, int limit) {
        return jpaRepository.findOrphans(UploadTicketStatus.PENDING, before, Limit.of(limit));
    }

    @Override
    public void deleteAll() {
        jpaRepository.deleteAll();
    }
}
