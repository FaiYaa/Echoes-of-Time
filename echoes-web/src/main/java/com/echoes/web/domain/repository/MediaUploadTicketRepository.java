package com.echoes.web.domain.repository;

import com.echoes.web.domain.model.media.MediaUploadTicket;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 直传票据仓储。
 *
 * <p>领域层只声明「需要什么」，不关心用什么持久化技术。签名里刻意不出现 Spring Data 的
 * {@code Limit}/{@code Sort}/{@code Page}——那些是实现细节，出现在这里就等于把领域层
 * 绑死在 Spring Data 上。实现见 {@code infrastructure.persistence.MediaUploadTicketRepositoryImpl}。
 */
public interface MediaUploadTicketRepository {

    /** 幂等写入：同一 {@code (storageProvider, objectKey)} 重复申请会走更新而不是插入第二行。 */
    MediaUploadTicket save(MediaUploadTicket ticket);

    Optional<MediaUploadTicket> findByStorageProviderAndObjectKey(String storageProvider, String objectKey);

    /** 孤儿对象：{@code status = PENDING} 且已过期的票据，可安全清理。 */
    List<MediaUploadTicket> findOrphans(Instant before, int limit);

    void deleteAll();
}
