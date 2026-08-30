package com.echoes.web.application.media;

import com.echoes.common.constants.ApiConstants;
import com.echoes.web.application.media.dto.MediaPage;
import com.echoes.web.application.media.dto.MediaStats;
import com.echoes.web.application.media.dto.SyncCheckResponse;
import com.echoes.web.domain.model.media.MediaCursor;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaKind;
import com.echoes.web.domain.repository.MediaItemRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 相册的读取侧逻辑。 */
@Service
@RequiredArgsConstructor
public class MediaQueryService {

    private final MediaItemRepository mediaItemRepository;
    private final MediaItemViewAssembler mediaItemViewAssembler;

    /**
     * 网格列表：按拍摄时间倒序、游标分页。
     *
     * <p>向数据库多要一条来判断"还有没有下一页"，一次查询同时拿到本页数据与翻页状态，
     * 不需要额外的 count 查询——而 count 在几十万行上恰恰是最慢的那个。
     */
    @Transactional(readOnly = true)
    public MediaPage list(Long ownerId, String cursor, Integer size, MediaKind kind) {
        int pageSize = normalizeSize(size);
        int limit = pageSize + 1;

        List<MediaItem> rows;
        if (StringUtils.hasText(cursor)) {
            MediaCursor anchor = MediaCursor.decode(cursor);
            rows = mediaItemRepository.findAfterCursor(ownerId, kind, anchor.getCapturedAt(), anchor.getId(), limit);
        } else {
            rows = mediaItemRepository.findFirstPage(ownerId, kind, limit);
        }

        boolean hasMore = rows.size() > pageSize;
        List<MediaItem> page = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasMore
                ? new MediaCursor(page.getLast().getCapturedAt(), page.getLast().getId()).encode()
                : null;

        return new MediaPage(mediaItemViewAssembler.toViews(page), nextCursor, hasMore);
    }

    /** 相册规模。三个数字一次查完，客户端不必发三次请求。 */
    @Transactional(readOnly = true)
    public MediaStats stats(Long ownerId) {
        return new MediaStats(
                mediaItemRepository.countByOwnerId(ownerId),
                mediaItemRepository.countByOwnerIdAndKind(ownerId, MediaKind.IMAGE),
                mediaItemRepository.countByOwnerIdAndKind(ownerId, MediaKind.VIDEO));
    }

    /** 越界的每页条数静默收敛到合理值——翻页参数越界不是用户能理解的错误，没必要打断浏览。 */
    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return ApiConstants.DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, ApiConstants.MAX_PAGE_SIZE);
    }

    /**
     * 从客户端报上来的哈希里挑出还没备份的。
     *
     * <p>这是"打开即同步""不重复上传""中断后续传剩余项"三条需求共同的机制：
     * 服务端不保存任何同步会话，客户端每次打开重新问一遍即可。
     */
    @Transactional(readOnly = true)
    public SyncCheckResponse findMissing(Long ownerId, List<String> hashes) {
        // 入库的哈希一律小写，请求里给了大写就必须先归一，否则会误判成"没备份过"而重复上传
        List<String> normalized = hashes.stream()
                .map(hash -> hash.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();

        Set<String> existing = mediaItemRepository.findExistingHashes(ownerId, normalized);
        return new SyncCheckResponse(normalized.stream()
                .filter(hash -> !existing.contains(hash))
                .toList());
    }
}
