package com.echoes.web.application.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.port.MediaStorage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 存储实现的注册表：<b>写用配置开关指定的那个，读用每行记录上的那个</b>。
 *
 * <p>这条分工是「本地与对象存储来回切换、且不必先搬数据」的全部秘密：翻开关之后新上传
 * 落到新存储，存量行仍按各自的 {@code media_item.storage_provider} 从老存储读出来。
 *
 * <p>类名以 {@code Registry} 结尾而不是 {@code Service}：它不是业务用例，只是一张按名字取实现的表。
 *
 * <p>开关值用 {@code @Value} 直接注入而不是注入 {@code StorageProperties}——后者住在
 * infrastructure，应用层依赖它会被 ArchUnit 的分层门禁打红。
 */
@Service
public class MediaStorageRegistry {

    private final Map<String, MediaStorage> byProvider;
    private final String currentProvider;

    public MediaStorageRegistry(List<MediaStorage> storages,
                                @Value("${echoes.storage.provider}") String currentProvider) {
        this.byProvider = new LinkedHashMap<>();
        storages.forEach(storage -> {
            // 同名 provider 静默覆盖会让其中一个实现悄悄失踪：读取按行分发靠的就是名字唯一，
            // 这里必须在启动时就炸，不能留到某一行悄悄读到了错的实现才被发现
            MediaStorage previous = this.byProvider.put(storage.provider(), storage);
            if (previous != null) {
                throw new IllegalStateException(
                        "provider '%s' 被 %s 与 %s 两个 MediaStorage 实现同时注册，provider 名字必须唯一"
                                .formatted(storage.provider(), previous.getClass().getSimpleName(),
                                        storage.getClass().getSimpleName()));
            }
        });
        this.currentProvider = currentProvider;
        if (!byProvider.containsKey(currentProvider)) {
            // 启动就失败，而不是等第一次上传才炸：配错存储属于必须立刻被发现的事故
            throw new IllegalStateException(
                    "echoes.storage.provider 配置为 '%s'，但没有对应的 MediaStorage 实现；当前可用: %s"
                            .formatted(currentProvider, byProvider.keySet()));
        }
    }

    /** 取配置开关 {@code echoes.storage.provider} 指定的那个。<b>所有新上传走它。</b> */
    public MediaStorage current() {
        return byProvider.get(currentProvider);
    }

    /**
     * 按某一行记录的 provider 取。<b>所有读取走它。</b>
     *
     * @throws BusinessException 未知 provider 抛 {@link StorageErrorCode#UNKNOWN_PROVIDER}
     */
    public MediaStorage of(String provider) {
        MediaStorage storage = byProvider.get(provider);
        if (storage == null) {
            throw new BusinessException(StorageErrorCode.UNKNOWN_PROVIDER,
                    "未知的存储 provider: " + provider);
        }
        return storage;
    }
}
