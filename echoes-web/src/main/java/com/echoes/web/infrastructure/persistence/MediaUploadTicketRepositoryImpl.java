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

    /**
     * {@inheritDoc}
     *
     * <p>传入实体不带 id 时（客户端重试的典型形态），先按唯一键把已有行找出来，
     * 把新值合并进那一行再保存——绝不能对一个不带 id、但唯一键已存在的实体直接
     * {@code save}，那会被 JPA 当成 INSERT，撞上 {@code uk_media_upload_ticket_object}。
     */
    @Override
    public MediaUploadTicket save(MediaUploadTicket ticket) {
        if (ticket.getId() == null) {
            Optional<MediaUploadTicket> existing = jpaRepository
                    .findByStorageProviderAndObjectKey(ticket.getStorageProvider(), ticket.getObjectKey());
            if (existing.isPresent()) {
                MediaUploadTicket toUpdate = existing.get();
                mergeInto(toUpdate, ticket);
                return jpaRepository.save(toUpdate);
            }
        }
        return jpaRepository.save(ticket);
    }

    /** 把新申请的业务字段覆盖到已有行上；{@code id}/{@code createdAt} 留在已有行上不动。 */
    private void mergeInto(MediaUploadTicket target, MediaUploadTicket source) {
        target.setOwnerId(source.getOwnerId());
        target.setContentHash(source.getContentHash());
        target.setFileSize(source.getFileSize());
        target.setPurpose(source.getPurpose());
        target.setStatus(source.getStatus());
        target.setExpiresAt(source.getExpiresAt());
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
    public long count() {
        return jpaRepository.count();
    }

    @Override
    public void deleteAll() {
        jpaRepository.deleteAll();
    }
}
