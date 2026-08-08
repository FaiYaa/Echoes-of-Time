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
 * 一份已备份的照片或视频。
 *
 * <p>{@code ownerId} 用普通 Long 而不是 {@code @ManyToOne}：本模块从不需要用户对象，
 * 用关联只会引入懒加载与 N+1 的风险（本工程 open-in-view 已关闭）。外键约束仍由数据库保证。
 */
@Getter
@Setter
@Entity
@Table(name = "media_item")
public class MediaItem extends BaseEntity {

    /** 归属用户。所有查询都必须带上它，这是用户隔离的落点。 */
    @Column(name = "owner_id", nullable = false, updatable = false)
    private Long ownerId;

    /** 原文件内容的 SHA-256（小写十六进制）。与 ownerId 组成唯一键，是去重的依据。 */
    @Column(name = "content_hash", nullable = false, updatable = false, length = 64)
    private String contentHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MediaKind kind;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column
    private Integer width;

    @Column
    private Integer height;

    /** 排序依据。已截断到毫秒，与分页游标的精度保持一致。 */
    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "captured_at_source", nullable = false, length = 16)
    private CapturedAtSource capturedAtSource;

    @Column(name = "storage_key", nullable = false, length = 512)
    private String storageKey;

    /** 原文件所在存储；读取时按它分发，不看全局配置。 */
    @Column(name = "storage_provider", nullable = false, length = 32)
    private String storageProvider;

    /** 客户端上传的封面帧对象键；仅视频与 HEIC 需要，为空表示没有。 */
    @Column(name = "poster_key", length = 512)
    private String posterKey;

    /** 封面帧所在存储；为空表示没有封面帧。 */
    @Column(name = "poster_provider", length = 32)
    private String posterProvider;
}
