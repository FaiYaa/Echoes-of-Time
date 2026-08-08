package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.port.MediaStorage;
import com.echoes.web.infrastructure.storage.StorageProperties;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** 本地磁盘实现：内容直接以文件形式放在 {@code echoes.storage.root} 下。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalFileSystemMediaStorage implements MediaStorage {

    private static final String STAGING_PREFIX = "staging";
    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final StorageProperties storageProperties;

    /** 启动时就把根目录建好，避免第一次上传才发现磁盘不可写。 */
    @PostConstruct
    public void prepareDirectories() {
        Path root = root();
        try {
            Files.createDirectories(root.resolve(STAGING_PREFIX));
        } catch (IOException ex) {
            throw new IllegalStateException("无法创建存储根目录: " + root, ex);
        }
        log.info("媒体存储根目录: {}", root);
    }

    @Override
    public StagedContent stage(InputStreamSource content) {
        String stagingKey = STAGING_PREFIX + "/" + UUID.randomUUID();
        Path target = resolve(stagingKey);
        MessageDigest digest = newDigest();
        long size;
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = new DigestInputStream(content.getInputStream(), digest)) {
                size = Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "写入暂存文件失败", ex);
        }
        return new StagedContent(stagingKey, HexFormat.of().formatHex(digest.digest()), size);
    }

    @Override
    public String promoteOriginal(StagedContent staged, Long ownerId, String extension) {
        String storageKey = StorageKeys.original(ownerId, staged.sha256Hex(), extension);
        Path source = resolve(staged.stagingKey());
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "保存文件失败", ex);
        }
        return storageKey;
    }

    @Override
    public void discard(StagedContent staged) {
        try {
            Files.deleteIfExists(resolve(staged.stagingKey()));
        } catch (IOException ex) {
            // 暂存文件残留不影响正确性，记日志即可，不要让上传因此失败
            log.warn("清理暂存文件失败: {}", staged.stagingKey(), ex);
        }
    }

    @Override
    public String storeThumbnail(Long ownerId, String contentHash, byte[] content) {
        String thumbnailKey = StorageKeys.thumbnail(ownerId, contentHash);
        Path target = resolve(thumbnailKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "保存文件失败", ex);
        }
        return thumbnailKey;
    }

    @Override
    public Resource load(String storageKey) {
        Path path = resolve(storageKey);
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(StorageErrorCode.CONTENT_MISSING);
        }
        return new FileSystemResource(path);
    }

    @Override
    public boolean exists(String storageKey) {
        return Files.isRegularFile(resolve(storageKey));
    }

    /** 解析存储键并做路径穿越防护：结果必须仍在根目录之内。 */
    private Path resolve(String storageKey) {
        Path root = root();
        Path resolved = root.resolve(storageKey).normalize();
        if (!resolved.startsWith(root)) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "非法的存储路径");
        }
        return resolved;
    }

    private Path root() {
        return storageProperties.root().toAbsolutePath().normalize();
    }

    private MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(DIGEST_ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 不支持 " + DIGEST_ALGORITHM, ex);
        }
    }
}
