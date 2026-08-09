package com.echoes.web.application.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.media.dto.MediaItemView;
import com.echoes.web.application.media.dto.MediaUploadResult;
import com.echoes.web.application.media.dto.UploadTicketRequest;
import com.echoes.web.application.media.dto.UploadTicketResponse;
import com.echoes.web.domain.error.MediaErrorCode;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaMetadata;
import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.model.media.UploadTarget;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.port.MediaMetadataExtractor;
import com.echoes.web.domain.port.MediaStorage;
import com.echoes.web.domain.port.ThumbnailGenerator;
import com.echoes.web.domain.repository.MediaItemRepository;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;
import com.echoes.web.domain.service.CapturedAtResolver;
import com.echoes.web.domain.service.MediaTypeResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;

/**
 * 上传一份照片或视频。
 *
 * <p><b>本方法刻意没有 {@code @Transactional}。</b>并发上传同一份内容会撞唯一约束，
 * 我们要在捕获后重新查一次、按"去重命中"返回给客户端；如果整个方法在一个事务里，
 * 冲突会把事务标成 rollback-only，那次补查根本执行不了。方法内只有一次写库操作，
 * 它自身就是原子的，没有需要跨语句保证的一致性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    private static final int MAX_FILENAME_LENGTH = 255;
    private static final String FALLBACK_FILENAME = "unnamed";
    // 封面帧统一按 jpg/image-jpeg 处理，与 LocalMediaStorage.storeThumbnail 的约定一致
    private static final String POSTER_EXTENSION = "jpg";
    private static final String POSTER_CONTENT_TYPE = "image/jpeg";
    // TODO(URL Task 4): 存储注册表落地后改成从当前 provider 取，这里先固定成本地存储，
    // 与 V3 迁移把存量行回填成 'local' 保持一致。
    private static final String LOCAL_STORAGE_PROVIDER = "local";

    private final MediaStorage mediaStorage;
    private final MediaItemRepository mediaItemRepository;
    private final MediaMetadataExtractor mediaMetadataExtractor;
    private final ThumbnailGenerator thumbnailGenerator;
    private final MediaStorageRegistry mediaStorageRegistry;
    private final MediaUploadTicketRepository mediaUploadTicketRepository;

    /**
     * @param poster           客户端提供的封面帧，可为 null。一旦提供就用它生成缩略图——
     *                         视频和 iPhone 的 HEIC，Java 都解不开原文件
     * @param clientCapturedAt 客户端从系统相册读到的拍摄时刻，可为 null
     * @param expectedHash     客户端算的 SHA-256，可为 null；提供时服务端会核对，不一致直接拒收
     */
    public MediaUploadResult upload(Long ownerId, MultipartFile file, MultipartFile poster,
                                    Instant clientCapturedAt, String expectedHash) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(MediaErrorCode.EMPTY_FILE);
        }
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(file.getOriginalFilename());

        // 一遍流式读取：边写暂存文件边算哈希，几 GB 的视频也不进内存
        StagedContent staged = mediaStorage.stage(file);
        boolean promoted = false;
        try {
            verifyHash(staged, expectedHash);

            Optional<MediaItem> existing =
                    mediaItemRepository.findByOwnerIdAndContentHash(ownerId, staged.getSha256Hex());
            if (existing.isPresent()) {
                log.debug("内容已备份过，跳过写入 owner={} hash={}", ownerId, staged.getSha256Hex());
                return new MediaUploadResult(MediaItemView.from(existing.get()), true);
            }

            String storageKey = mediaStorage.promoteOriginal(staged, ownerId, resolved.getExtension());
            promoted = true;

            return new MediaUploadResult(
                    persist(ownerId, file, poster, clientCapturedAt, resolved, staged, storageKey),
                    false);
        } finally {
            if (!promoted) {
                mediaStorage.discard(staged);
            }
        }
    }

    /**
     * 申请一张上传票据：命中去重就告诉客户端"已经有了"，否则签发直传 URL 并落一条 PENDING 票据。
     *
     * <p>未命中分支里对每个对象各写一次票据。{@code save()} 的幂等是「先查后插」，不是原子的，
     * 两个并发重试可能双双 INSERT 撞 {@code uk_media_upload_ticket_object} 的唯一约束——
     * 处理方式与 {@link #persist} 对 {@code media_item} 的做法一致：捕获后回查一次，
     * 查到就当作成功，查不到才把异常抛出去。
     */
    public UploadTicketResponse issueTicket(Long ownerId, UploadTicketRequest request) {
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(request.getFilename());
        String hash = request.getContentHash().toLowerCase(Locale.ROOT);

        Optional<MediaItem> existing = mediaItemRepository.findByOwnerIdAndContentHash(ownerId, hash);
        if (existing.isPresent()) {
            // 已经有了：连传都不用传，不签发任何 URL，也不写票据——否则就是凭空制造孤儿记录
            MediaItem item = existing.get();
            return new UploadTicketResponse(true, MediaItemView.from(item), item.getStorageKey(), null, null);
        }

        MediaStorage storage = mediaStorageRegistry.current();
        UploadTarget upload = storage.issueUpload(ownerId, hash, resolved.getExtension(),
                resolved.getContentType(), ObjectPurpose.ORIGINAL);
        saveTicket(ownerId, storage.provider(), hash, ObjectPurpose.ORIGINAL, upload);

        UploadTarget posterUpload = null;
        if (request.isNeedPoster()) {
            posterUpload = storage.issueUpload(ownerId, hash, POSTER_EXTENSION, POSTER_CONTENT_TYPE,
                    ObjectPurpose.POSTER);
            saveTicket(ownerId, storage.provider(), hash, ObjectPurpose.POSTER, posterUpload);
        }

        return new UploadTicketResponse(false, null, upload.getObjectKey(), upload, posterUpload);
    }

    private void saveTicket(Long ownerId, String storageProvider, String contentHash,
                            ObjectPurpose purpose, UploadTarget target) {
        MediaUploadTicket ticket = new MediaUploadTicket();
        ticket.setOwnerId(ownerId);
        ticket.setStorageProvider(storageProvider);
        ticket.setObjectKey(target.getObjectKey());
        ticket.setContentHash(contentHash);
        ticket.setPurpose(purpose);
        ticket.setStatus(UploadTicketStatus.PENDING);
        ticket.setExpiresAt(target.getExpiresAt());
        try {
            mediaUploadTicketRepository.save(ticket);
        } catch (DataIntegrityViolationException ex) {
            // 并发重试双双查不到已有行、双双 INSERT 撞了唯一约束。内容寻址下签发的 URL 与已有票据
            // 指向同一个对象键，完全等价，回查到就当作成功
            mediaUploadTicketRepository.findByStorageProviderAndObjectKey(storageProvider, target.getObjectKey())
                    .orElseThrow(() -> ex);
        }
    }

    private void verifyHash(StagedContent staged, String expectedHash) {
        if (StringUtils.hasText(expectedHash) && !expectedHash.equalsIgnoreCase(staged.getSha256Hex())) {
            // 弱网传坏的文件绝不能被记成"已备份"——用户可能据此删掉手机上的原件
            throw new BusinessException(MediaErrorCode.CONTENT_HASH_MISMATCH);
        }
    }

    private MediaItemView persist(Long ownerId, MultipartFile file, MultipartFile poster,
                                  Instant clientCapturedAt, MediaTypeResolver.ResolvedMediaType resolved,
                                  StagedContent staged, String storageKey) {
        MediaMetadata metadata = mediaMetadataExtractor.extract(mediaStorage.load(storageKey));
        String posterKey = buildThumbnail(ownerId, poster, staged, storageKey);

        CapturedAtResolver.Resolved capturedAt =
                CapturedAtResolver.resolve(clientCapturedAt, metadata.getCapturedAt(), Instant.now());

        MediaItem item = new MediaItem();
        item.setOwnerId(ownerId);
        item.setContentHash(staged.getSha256Hex());
        item.setKind(resolved.getKind());
        item.setOriginalFilename(safeFilename(file.getOriginalFilename()));
        item.setContentType(resolved.getContentType());
        item.setFileSize(staged.getSize());
        item.setWidth(metadata.getWidth());
        item.setHeight(metadata.getHeight());
        // 截断到毫秒，与分页游标的精度对齐
        item.setCapturedAt(capturedAt.getCapturedAt().truncatedTo(ChronoUnit.MILLIS));
        item.setCapturedAtSource(capturedAt.getSource());
        item.setStorageKey(storageKey);
        item.setStorageProvider(LOCAL_STORAGE_PROVIDER);
        item.setPosterKey(posterKey);
        item.setPosterProvider(posterKey != null ? LOCAL_STORAGE_PROVIDER : null);

        try {
            return MediaItemView.from(mediaItemRepository.saveAndFlush(item));
        } catch (DataIntegrityViolationException ex) {
            // 并发下另一个请求先落库了。原文件内容寻址、字节相同，直接返回它已有的那条
            return mediaItemRepository.findByOwnerIdAndContentHash(ownerId, staged.getSha256Hex())
                    .map(MediaItemView::from)
                    .orElseThrow(() -> ex);
        }
    }

    /** 有封面帧就用封面帧，没有才拿原文件试。都生成不了就返回 null，客户端显示占位图。 */
    private String buildThumbnail(Long ownerId, MultipartFile poster,
                                  StagedContent staged, String storageKey) {
        InputStreamSource source = (poster != null && !poster.isEmpty())
                ? poster
                : mediaStorage.load(storageKey);
        Optional<byte[]> thumbnail = thumbnailGenerator.generate(source);
        if (thumbnail.isEmpty()) {
            return null;
        }
        return mediaStorage.storeThumbnail(ownerId, staged.getSha256Hex(), thumbnail.get());
    }

    /** 只留文件名本身，去掉任何路径成分，并截到列长度上限。 */
    private String safeFilename(String originalFilename) {
        String filename = StringUtils.getFilename(originalFilename);
        if (!StringUtils.hasText(filename)) {
            return FALLBACK_FILENAME;
        }
        return filename.length() > MAX_FILENAME_LENGTH
                ? filename.substring(0, MAX_FILENAME_LENGTH)
                : filename;
    }
}
