package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.repository.MediaItemRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 把领域仓储接口适配到 Spring Data。
 *
 * <p>这里是「int limit → Spring Data 的 {@link Limit}」这类技术转换的唯一落点，
 * 领域层因此完全不知道 Spring Data 的存在。
 */
@Repository
@RequiredArgsConstructor
class MediaItemRepositoryImpl implements MediaItemRepository {

    private final MediaItemJpaRepository jpaRepository;

    @Override
    public MediaItem save(MediaItem item) {
        return jpaRepository.save(item);
    }

    @Override
    public MediaItem saveAndFlush(MediaItem item) {
        return jpaRepository.saveAndFlush(item);
    }

    @Override
    public Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash) {
        return jpaRepository.findByOwnerIdAndContentHash(ownerId, contentHash);
    }

    @Override
    public Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId) {
        return jpaRepository.findByIdAndOwnerId(id, ownerId);
    }

    @Override
    public Set<String> findExistingHashes(Long ownerId, Collection<String> hashes) {
        return jpaRepository.findExistingHashes(ownerId, hashes);
    }

    @Override
    public List<MediaItem> findFirstPage(Long ownerId, int limit) {
        return jpaRepository.findFirstPage(ownerId, Limit.of(limit));
    }

    @Override
    public List<MediaItem> findAfterCursor(Long ownerId, Instant capturedAt, Long id, int limit) {
        return jpaRepository.findAfterCursor(ownerId, capturedAt, id, Limit.of(limit));
    }

    @Override
    public List<MediaItem> findAll() {
        return jpaRepository.findAll();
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
