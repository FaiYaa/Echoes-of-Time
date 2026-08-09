package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.MediaErrorCode;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.SignedObjectRequest;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.model.media.StoredObject;
import com.echoes.web.domain.model.media.UploadTarget;
import com.echoes.web.domain.port.MediaStorage;
import com.echoes.web.domain.port.ObjectGateway;
import com.echoes.web.domain.service.MediaTypeResolver;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 本地磁盘实现：内容直接以文件形式放在 {@code echoes.storage.local.root} 下。
 *
 * <p>它同时实现 {@link ObjectGateway}，也就是<b>由本服务自己扮演对象存储</b>：
 * 签发的 URL 指回本服务，字节由 {@code /media/o/**} 端点收发。换成 OSS 之后
 * 那部分由 OSS 承担，所以 OSS 实现只需要实现 {@link MediaStorage}。
 */
@Slf4j
@Component
public class LocalMediaStorage implements MediaStorage, ObjectGateway {

    /** 与 {@code media_item.storage_provider} 的取值一致。 */
    public static final String PROVIDER = "local";

    private static final String STAGING_PREFIX = "staging";
    private static final String DIGEST_ALGORITHM = "SHA-256";
    private static final String OBJECT_PATH = "/media/o/";
    private static final String METHOD_PUT = "PUT";
    private static final String METHOD_GET = "GET";
    private static final String CONTENT_TYPE_HEADER = "Content-Type";
    private static final String DERIVED_CONTENT_TYPE = "image/jpeg";
    private static final String FALLBACK_CONTENT_TYPE = "application/octet-stream";

    /**
     * 本机 ImageIO 能解开的扩展名。
     *
     * <p>iPhone 默认拍的 HEIC 与所有视频都不在其中——对它们签发缩略图 URL 只会换来一个 404，
     * 不如当场返回空，让调用方回退到客户端上传的封面帧。
     */
    private static final Set<String> TRANSFORMABLE_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "gif", "bmp", "webp");

    private final StorageProperties storageProperties;
    private final UrlSigner urlSigner;
    private final LocalImageTransformer imageTransformer;

    public LocalMediaStorage(StorageProperties storageProperties) {
        this.storageProperties = storageProperties;
        // 两者都是同包的包级私有工具，没有自己的依赖，做成 bean 只会多一层间接
        this.urlSigner = new UrlSigner(storageProperties.getLocal().getSigningSecret());
        this.imageTransformer = new LocalImageTransformer();
    }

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

    // ===== URL 直传路径 =====

    @Override
    public String provider() {
        return PROVIDER;
    }

    @Override
    public UploadTarget issueUpload(Long ownerId, String contentHash, String extension,
                                    String contentType, ObjectPurpose purpose) {
        String objectKey = purpose == ObjectPurpose.POSTER
                ? StorageKeys.poster(ownerId, contentHash)
                : StorageKeys.original(ownerId, contentHash, extension);
        Instant expiresAt = expiresIn(storageProperties.getUploadUrlTtl());
        return new UploadTarget(
                signedUrl(objectKey, METHOD_PUT, null, expiresAt),
                METHOD_PUT,
                Map.of(CONTENT_TYPE_HEADER, contentType),
                objectKey,
                expiresAt);
    }

    @Override
    public String issueDownloadUrl(String objectKey) {
        return signedUrl(objectKey, METHOD_GET, null, expiresIn(storageProperties.getDownloadUrlTtl()));
    }

    @Override
    public Optional<String> issueThumbnailUrl(String objectKey, int maxEdge) {
        if (!TRANSFORMABLE_EXTENSIONS.contains(extensionOf(objectKey))) {
            return Optional.empty();
        }
        ImageTransform transform = new ImageTransform(maxEdge);
        return Optional.of(signedUrl(objectKey, METHOD_GET, transform,
                expiresIn(storageProperties.getDownloadUrlTtl())));
    }

    @Override
    public StoredObject requireUploaded(String objectKey, String expectedHash) {
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(StorageErrorCode.OBJECT_NOT_UPLOADED);
        }
        String actualHash = digestOf(path);
        if (StringUtils.hasText(expectedHash) && !actualHash.equalsIgnoreCase(expectedHash)) {
            // 字节没经过本服务，这是唯一一次能拦下"传坏的文件被记成已备份"的机会
            throw new BusinessException(MediaErrorCode.CONTENT_HASH_MISMATCH);
        }
        return new StoredObject(objectKey, actualHash, sizeOf(path));
    }

    @Override
    public void verify(SignedObjectRequest request) {
        urlSigner.verify(request);
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>哈希校验只对原文件执行，封面帧刻意跳过</b>，两种待遇不是漏写：
     * <ul>
     *   <li><b>原文件</b>是「不丢数据」的最后一道闸，一个字节都不放松：用户可能据此删掉手机上的
     *       原件，传坏了却被记成已备份就是真丢数据。</li>
     *   <li><b>封面帧</b>的键内嵌的是<b>原文件</b>的哈希（见 {@link StorageKeys#poster}），
     *       服务端从来不知道封面帧自己的哈希，这个校验在信息上根本不可能成立——不跳过的话，
     *       任何一张真实的封面帧都会被拒收，视频与 HEIC 就永远不会有缩略图。封面帧是派生的、
     *       装饰性的，传坏了最多是网格里那张图花了，重传一次即可。</li>
     * </ul>
     *
     * <p>放松的只是内容校验，<b>访问控制一点没松</b>：谁能往某个键写字节，仍然由签名管着，
     * 而签名只由后端在确认归属之后签发。
     */
    @Override
    public StoredObject receive(String objectKey, InputStreamSource content) {
        // 先落暂存区边写边算哈希：不核对完就往正式位置写，等于让任何人覆盖任意对象
        StagedContent staged = stage(content);
        if (StorageKeys.isSelfAddressed(objectKey)
                && !staged.getSha256Hex().equalsIgnoreCase(embeddedHash(objectKey))) {
            discard(staged);
            throw new BusinessException(MediaErrorCode.CONTENT_HASH_MISMATCH);
        }
        Path target = resolve(objectKey);
        try {
            Files.createDirectories(target.getParent());
            Files.move(resolve(staged.getStagingKey()), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            discard(staged);
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "保存文件失败", ex);
        }
        return new StoredObject(objectKey, staged.getSha256Hex(), staged.getSize());
    }

    @Override
    public MediaObjectContent read(String objectKey, ImageTransform transform) {
        String hash = embeddedHash(objectKey);
        if (transform == null) {
            return new MediaObjectContent(load(objectKey), contentTypeOf(objectKey),
                    filenameOf(objectKey), hash);
        }

        String derivedKey = StorageKeys.derived(objectKey, transform);
        Path derived = resolve(derivedKey);
        if (!Files.isRegularFile(derived)) {
            Path source = resolve(objectKey);
            if (!Files.isRegularFile(source)) {
                throw new BusinessException(StorageErrorCode.CONTENT_MISSING);
            }
            if (!imageTransformer.transform(source, derived, transform)) {
                // 解不开原图。调用方本就不该为这类对象签发缩略图 URL，能走到这里说明是伪造的 URL
                throw new BusinessException(StorageErrorCode.CONTENT_MISSING);
            }
        }
        // ETag 带上尺寸：同一份原图的不同派生尺寸不能共用缓存标识
        return new MediaObjectContent(new FileSystemResource(derived), DERIVED_CONTENT_TYPE,
                hash + "." + StorageKeys.THUMBNAIL_EXTENSION, hash + "-" + transform.getMaxEdge());
    }

    // ===== 老的 multipart 路径（Task 9 会删除）=====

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
        String storageKey = StorageKeys.original(ownerId, staged.getSha256Hex(), extension);
        Path source = resolve(staged.getStagingKey());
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
            Files.deleteIfExists(resolve(staged.getStagingKey()));
        } catch (IOException ex) {
            // 暂存文件残留不影响正确性，记日志即可，不要让上传因此失败
            log.warn("清理暂存文件失败: {}", staged.getStagingKey(), ex);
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

    // ===== 内部 =====

    /**
     * 拼出一个自带鉴权的 URL。
     *
     * <p><b>签名用编码前的原值，URL 里放编码后的值</b>：{@code process} 的值形如
     * {@code resize,512}，逗号在查询串里必须编码；而对象端点从 {@code @RequestParam} 拿到的
     * 是已解码的原值，它会拿那个值来验签。两边不一致的话签名永远对不上。
     */
    private String signedUrl(String objectKey, String method, ImageTransform transform, Instant expiresAt) {
        String signature = urlSigner.sign(objectKey, method, transform, expiresAt);
        StringBuilder url = new StringBuilder(baseUrl()).append(OBJECT_PATH).append(objectKey).append('?');
        if (transform != null) {
            url.append("process=")
                    .append(URLEncoder.encode(transform.toQueryValue(), StandardCharsets.UTF_8))
                    .append('&');
        }
        return url.append("expires=").append(expiresAt.getEpochSecond())
                .append("&sig=").append(signature)
                .toString();
    }

    /** 截到秒：URL 里只带 epochSecond，返回给调用方的时刻必须与它完全一致。 */
    private Instant expiresIn(Duration ttl) {
        return Instant.now().plus(ttl).truncatedTo(ChronoUnit.SECONDS);
    }

    private String baseUrl() {
        String base = storageProperties.getLocal().getPublicBaseUrl();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 对象键内嵌的内容哈希：键形如 {@code originals/{owner}/{ab}/{cd}/{hash}.{ext}}。 */
    private String embeddedHash(String objectKey) {
        String filename = filenameOf(objectKey);
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private String filenameOf(String objectKey) {
        return objectKey.substring(objectKey.lastIndexOf('/') + 1);
    }

    private String extensionOf(String objectKey) {
        String filename = filenameOf(objectKey);
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 按扩展名推断，复用上传时那份白名单；白名单外的一律当作二进制流。 */
    private String contentTypeOf(String objectKey) {
        try {
            return MediaTypeResolver.resolve(objectKey).getContentType();
        } catch (BusinessException ex) {
            return FALLBACK_CONTENT_TYPE;
        }
    }

    private String digestOf(Path path) {
        MessageDigest digest = newDigest();
        try (InputStream in = new DigestInputStream(Files.newInputStream(path), digest)) {
            // 流式读完即可，摘要在读的过程中就算好了
            in.transferTo(OutputStream.nullOutputStream());
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "读取文件失败", ex);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "读取文件失败", ex);
        }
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
        return storageProperties.getLocal().getRoot().toAbsolutePath().normalize();
    }

    private MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(DIGEST_ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 不支持 " + DIGEST_ALGORITHM, ex);
        }
    }
}
