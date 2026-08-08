package com.echoes.web.application.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.model.media.StoredObject;
import com.echoes.web.domain.model.media.UploadTarget;
import com.echoes.web.domain.port.MediaStorage;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaStorageRegistryTest {

    private final MediaStorage local = new FakeStorage("local");
    private final MediaStorage oss = new FakeStorage("oss");

    @Test
    void 应按provider名字取到对应实现() {
        MediaStorageRegistry registry = new MediaStorageRegistry(List.of(local, oss), "local");

        assertThat(registry.of("local")).isSameAs(local);
        assertThat(registry.of("oss")).isSameAs(oss);
    }

    @Test
    void 取未知provider应抛出存储配置有误() {
        MediaStorageRegistry registry = new MediaStorageRegistry(List.of(local), "local");

        assertThatThrownBy(() -> registry.of("s3"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3006"));
    }

    @Test
    void current应取到配置开关指定的那个() {
        MediaStorageRegistry registry = new MediaStorageRegistry(List.of(local, oss), "oss");

        assertThat(registry.current()).isSameAs(oss);
    }

    @Test
    void 配置开关指向不存在的实现时应在构造时就失败() {
        // 启动即失败远好过第一次上传才炸：配错了要立刻知道
        assertThatThrownBy(() -> new MediaStorageRegistry(List.of(local), "oss"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("oss")
                .hasMessageContaining("local");
    }

    /** 只认名字的假实现：注册表只关心 {@link MediaStorage#provider()}，其余方法不该被碰。 */
    @RequiredArgsConstructor
    private static final class FakeStorage implements MediaStorage {

        private final String provider;

        @Override
        public String provider() {
            return provider;
        }

        @Override
        public UploadTarget issueUpload(Long ownerId, String contentHash, String extension,
                                        String contentType, ObjectPurpose purpose) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String issueDownloadUrl(String objectKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<String> issueThumbnailUrl(String objectKey, int maxEdge) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StoredObject requireUploaded(String objectKey, String expectedHash) {
            throw new UnsupportedOperationException();
        }

        @Override
        public StagedContent stage(InputStreamSource content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String promoteOriginal(StagedContent staged, Long ownerId, String extension) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void discard(StagedContent staged) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String storeThumbnail(Long ownerId, String contentHash, byte[] content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Resource load(String storageKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean exists(String storageKey) {
            throw new UnsupportedOperationException();
        }
    }
}
