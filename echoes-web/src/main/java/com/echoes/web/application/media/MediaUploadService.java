package com.echoes.web.application.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.media.dto.MediaCommitRequest;
import com.echoes.web.application.media.dto.MediaItemView;
import com.echoes.web.application.media.dto.MediaUploadResult;
import com.echoes.web.application.media.dto.UploadTicketRequest;
import com.echoes.web.application.media.dto.UploadTicketResponse;
import com.echoes.web.domain.error.MediaErrorCode;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaMetadata;
import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.StoredObject;
import com.echoes.web.domain.model.media.UploadTarget;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.port.MediaMetadataExtractor;
import com.echoes.web.domain.port.MediaStorage;
import com.echoes.web.domain.repository.MediaItemRepository;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;
import com.echoes.web.domain.service.CapturedAtResolver;
import com.echoes.web.domain.service.MediaTypeResolver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;

/**
 * 直传上传流程的服务端两端：申请票据（上传前）与提交入库（上传后）。中间那一步字节直传不经过本服务。
 *
 * <p><b>本类刻意没有 {@code @Transactional}。</b>并发提交同一份内容会撞唯一约束，
 * 我们要在捕获后重新查一次、按"去重命中"返回给客户端；如果整个方法在一个事务里，
 * 冲突会把事务标成 rollback-only，那次补查根本执行不了。方法内的写库操作各自原子，
 * 没有需要跨语句保证的一致性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    private static final int MAX_FILENAME_LENGTH = 255;
    private static final String FALLBACK_FILENAME = "unnamed";
    // 封面帧统一按 jpg/image-jpeg 处理，与 StorageKeys.poster 的约定一致
    private static final String POSTER_EXTENSION = "jpg";
    private static final String POSTER_CONTENT_TYPE = "image/jpeg";
    /** 封面帧是客户端生成的缩略图，不该超过这个；请求 DTO 里没有单独的封面帧大小字段。 */
    private static final long POSTER_MAX_BYTES = 20L * 1024 * 1024;
    /** 对象键形如 {@code originals/{ownerId}/ab/cd/{hash}.jpg}，第 2 段就是归属用户。 */
    private static final int OWNER_SEGMENT_INDEX = 1;

    private final MediaItemRepository mediaItemRepository;
    private final MediaItemViewAssembler mediaItemViewAssembler;
    private final MediaMetadataExtractor mediaMetadataExtractor;
    private final MediaStorageRegistry mediaStorageRegistry;
    private final MediaUploadTicketRepository mediaUploadTicketRepository;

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
            return new UploadTicketResponse(true, mediaItemViewAssembler.toView(item), null, null);
        }

        MediaStorage storage = mediaStorageRegistry.current();
        UploadTarget upload = storage.issueUpload(ownerId, hash, resolved.getExtension(),
                resolved.getContentType(), ObjectPurpose.ORIGINAL);
        saveTicket(ownerId, storage.provider(), hash, ObjectPurpose.ORIGINAL, upload, request.getFileSize());

        UploadTarget posterUpload = null;
        if (request.isNeedPoster()) {
            posterUpload = storage.issueUpload(ownerId, hash, POSTER_EXTENSION, POSTER_CONTENT_TYPE,
                    ObjectPurpose.POSTER);
            saveTicket(ownerId, storage.provider(), hash, ObjectPurpose.POSTER, posterUpload, POSTER_MAX_BYTES);
        }

        return new UploadTicketResponse(false, null, upload, posterUpload);
    }

    /**
     * 提交入库：字节已经直传到存储，这里把这一项登记进库。
     *
     * <p><b>幂等</b>：同一用户重复提交同一份内容不会产生第二条记录，返回值的
     * {@code deduplicated} 会是 true。客户端中断后重来一整轮是完全安全的。
     */
    public MediaUploadResult commit(Long ownerId, MediaCommitRequest request) {
        // 归属校验排在最前：先确认这些键是你的，再谈别的
        String objectKey = requireOwnedKey(ownerId, request.getObjectKey());
        String posterObjectKey = StringUtils.hasText(request.getPosterObjectKey())
                ? requireOwnedKey(ownerId, request.getPosterObjectKey())
                : null;

        String hash = request.getContentHash().toLowerCase(Locale.ROOT);
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(request.getFilename());

        MediaStorage storage = mediaStorageRegistry.current();
        // 字节没经过本服务，入库前必须回头向存储确认一次，否则库里会出现指向空气的记录
        StoredObject stored = storage.requireUploaded(objectKey, hash);
        if (posterObjectKey != null) {
            // 封面帧只校验存在性：它的键内嵌的是原文件的哈希，服务端不知道封面帧自己的哈希。
            // 不查的话，一个归属正确但根本没传的键也会落库，列表里就会出现一个死的缩略图地址
            storage.requireUploaded(posterObjectKey, null);
        }

        Optional<MediaItem> existing = mediaItemRepository.findByOwnerIdAndContentHash(ownerId, hash);
        if (existing.isPresent()) {
            log.debug("内容已备份过，跳过写入 owner={} hash={}", ownerId, hash);
            return new MediaUploadResult(mediaItemViewAssembler.toView(existing.get()), true);
        }

        MediaItemView item = persist(ownerId, request, resolved, storage, stored, posterObjectKey);

        markCommitted(storage.provider(), objectKey);
        if (posterObjectKey != null) {
            markCommitted(storage.provider(), posterObjectKey);
        }
        return new MediaUploadResult(item, false);
    }

    /**
     * 校验对象键属于当前用户。
     *
     * <p><b>这一步不能省</b>：键是客户端传回来的，不校验的话用户 A 提交用户 B 的对象键，
     * 就把别人的照片挂到了自己名下。
     *
     * @return 原样返回入参，方便链式使用
     * @throws BusinessException 归属不符时抛 {@link MediaErrorCode#OBJECT_KEY_MISMATCH}
     */
    private String requireOwnedKey(Long ownerId, String objectKey) {
        String[] segments = objectKey.split("/");
        if (segments.length <= OWNER_SEGMENT_INDEX
                || !segments[OWNER_SEGMENT_INDEX].equals(String.valueOf(ownerId))) {
            log.warn("对象键归属校验失败 owner={} objectKey={}", ownerId, objectKey);
            throw new BusinessException(MediaErrorCode.OBJECT_KEY_MISMATCH);
        }
        return objectKey;
    }

    private void saveTicket(Long ownerId, String storageProvider, String contentHash,
                            ObjectPurpose purpose, UploadTarget target, long fileSize) {
        MediaUploadTicket ticket = new MediaUploadTicket();
        ticket.setOwnerId(ownerId);
        ticket.setStorageProvider(storageProvider);
        ticket.setObjectKey(target.getObjectKey());
        ticket.setContentHash(contentHash);
        ticket.setFileSize(fileSize);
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

    /**
     * 把票据置为已提交，它就不再是待清理的孤儿了。
     *
     * <p>查不到就跳过：票据可能已经过期被清理，而对象与库里的记录都还在，不该因此让提交失败。
     */
    private void markCommitted(String storageProvider, String objectKey) {
        mediaUploadTicketRepository.findByStorageProviderAndObjectKey(storageProvider, objectKey)
                .ifPresent(ticket -> {
                    ticket.setStatus(UploadTicketStatus.COMMITTED);
                    mediaUploadTicketRepository.save(ticket);
                });
    }

    private MediaItemView persist(Long ownerId, MediaCommitRequest request,
                                  MediaTypeResolver.ResolvedMediaType resolved, MediaStorage storage,
                                  StoredObject stored, String posterObjectKey) {
        MediaMetadata metadata = mediaMetadataExtractor.extract(storage.load(stored.getObjectKey()));
        CapturedAtResolver.Resolved capturedAt =
                CapturedAtResolver.resolve(request.getCapturedAt(), metadata.getCapturedAt(), Instant.now());

        MediaItem item = new MediaItem();
        item.setOwnerId(ownerId);
        item.setContentHash(stored.getSha256Hex());
        item.setKind(resolved.getKind());
        item.setOriginalFilename(safeFilename(request.getFilename()));
        item.setContentType(resolved.getContentType());
        // 以存储里实测的大小为准，客户端说了不算
        item.setFileSize(stored.getSize());
        item.setWidth(metadata.getWidth());
        item.setHeight(metadata.getHeight());
        // 截断到毫秒，与分页游标的精度对齐
        item.setCapturedAt(capturedAt.getCapturedAt().truncatedTo(ChronoUnit.MILLIS));
        item.setCapturedAtSource(capturedAt.getSource());
        item.setStorageKey(stored.getObjectKey());
        // 按行记录写入时用的存储，读取时照它分发——这是将来切换存储不必搬数据的关键
        item.setStorageProvider(storage.provider());
        item.setPosterKey(posterObjectKey);
        item.setPosterProvider(posterObjectKey != null ? storage.provider() : null);

        try {
            return mediaItemViewAssembler.toView(mediaItemRepository.saveAndFlush(item));
        } catch (DataIntegrityViolationException ex) {
            // 并发下另一个请求先落库了。原文件内容寻址、字节相同，直接返回它已有的那条
            return mediaItemRepository.findByOwnerIdAndContentHash(ownerId, stored.getSha256Hex())
                    .map(mediaItemViewAssembler::toView)
                    .orElseThrow(() -> ex);
        }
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
