package com.echoes.web.domain.model.media;

import com.echoes.common.jpa.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 直传票据：客户端申请了签名 URL、可能已经把字节传上去，但还没提交入库。
 *
 * <p>直传流程天然会产生孤儿对象（申请了 URL、传了字节、从没提交），靠这张表能查出来：
 * {@code status = PENDING} 且 {@code expiresAt} 已过的即孤儿，可安全清理。
 */
@Getter
@Setter
@Entity
@Table(name = "media_upload_ticket")
public class MediaUploadTicket extends BaseEntity {

    /** 申请票据的用户。 */
    @Column(name = "owner_id", nullable = false, updatable = false)
    private Long ownerId;

    @Column(name = "storage_provider", nullable = false, length = 32)
    private String storageProvider;

    @Column(name = "object_key", nullable = false, length = 512)
    private String objectKey;

    /** 客户端申请票据时提供的内容哈希，用于幂等与后续校验。 */
    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    /**
     * 声明的字节数，用作 {@code receive} 阶段的写入上限。
     *
     * <p>可为 null（历史行或将来某种签发路径没有可靠的大小来源）——查到票据但这一列是 null，
     * 与压根查不到票据一样，都要退回调用方的兜底上限，不能当作"无限"处理。
     */
    @Column(name = "file_size")
    private Long fileSize;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ObjectPurpose purpose;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private UploadTicketStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
}
