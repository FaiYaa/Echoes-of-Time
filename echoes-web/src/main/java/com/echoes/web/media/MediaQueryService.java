package com.echoes.web.media;

import com.echoes.web.media.dto.SyncCheckResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 相册的读取侧逻辑。 */
@Service
@RequiredArgsConstructor
public class MediaQueryService {

    private final MediaItemRepository mediaItemRepository;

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
