package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.infrastructure.storage.LocalFileSystemMediaStorage;
import com.echoes.web.infrastructure.storage.StorageKeys;
import com.echoes.web.infrastructure.storage.StorageProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileSystemMediaStorageTest {

    /** "echoes" 的 SHA-256。 */
    private static final String ECHOES_SHA256 =
            "6bba5d7bf67384b73fc8912e29a91ef16dd843ac8efc08e98c7aedeb4295ca73";

    @TempDir
    Path root;

    private LocalFileSystemMediaStorage storage;

    @BeforeEach
    void setUp() {
        storage = new LocalFileSystemMediaStorage(new StorageProperties(root));
        storage.prepareDirectories();
    }

    private long stagingFileCount() throws IOException {
        try (Stream<Path> files = Files.list(root.resolve("staging"))) {
            return files.count();
        }
    }

    @Test
    void 暂存时应算出内容的SHA256与字节数() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        assertThat(staged.size()).isEqualTo(6);
        assertThat(staged.sha256Hex()).hasSize(64).isEqualTo(ECHOES_SHA256);
    }

    @Test
    void 转正后内容应能按返回的存储键原样读出且暂存文件消失() throws IOException {
        byte[] content = "原图原样".getBytes(StandardCharsets.UTF_8);
        StagedContent staged = storage.stage(new ByteArrayResource(content));

        String key = storage.promoteOriginal(staged, 7L, "jpg");

        assertThat(storage.exists(key)).isTrue();
        Resource loaded = storage.load(key);
        assertThat(loaded.getContentAsByteArray()).isEqualTo(content);
        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 存储键应由实现自己决定并内容寻址() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        String key = storage.promoteOriginal(staged, 7L, "jpg");

        // 调用方不参与拼装，但键里必然含内容哈希——同样的字节永远落在同一个位置
        assertThat(key).contains(ECHOES_SHA256).endsWith(".jpg");
    }

    @Test
    void 丢弃暂存内容后文件应被删除() throws IOException {
        StagedContent staged = storage.stage(new ByteArrayResource("待丢弃".getBytes(StandardCharsets.UTF_8)));

        storage.discard(staged);

        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 重复丢弃不应报错() {
        StagedContent staged = storage.stage(new ByteArrayResource("待丢弃".getBytes(StandardCharsets.UTF_8)));

        storage.discard(staged);

        // 幂等：上传流程的 finally 里可能重复调用，不能因此让请求失败
        storage.discard(staged);
    }

    @Test
    void 同样的内容转正两次应覆盖成同一份而不是产生副本() throws IOException {
        byte[] content = "同一份内容".getBytes(StandardCharsets.UTF_8);
        StagedContent first = storage.stage(new ByteArrayResource(content));
        StagedContent second = storage.stage(new ByteArrayResource(content));

        String firstKey = storage.promoteOriginal(first, 7L, "jpg");
        String secondKey = storage.promoteOriginal(second, 7L, "jpg");

        assertThat(secondKey).isEqualTo(firstKey);
        assertThat(storage.load(firstKey).getContentAsByteArray()).isEqualTo(content);
        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 缩略图可直接按字节写入并读出() throws IOException {
        byte[] thumbnail = {1, 2, 3, 4};

        String key = storage.storeThumbnail(7L, ECHOES_SHA256, thumbnail);

        assertThat(storage.load(key).getContentAsByteArray()).isEqualTo(thumbnail);
    }

    @Test
    void 同一份内容的原文件与缩略图应分树存放() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        String originalKey = storage.promoteOriginal(staged, 7L, "jpg");
        String thumbnailKey = storage.storeThumbnail(7L, ECHOES_SHA256, new byte[]{1, 2});

        assertThat(originalKey).isNotEqualTo(thumbnailKey);
    }

    @Test
    void 读取不存在的键应抛出内容缺失业务异常() {
        assertThatThrownBy(() -> storage.load("originals/7/aa/bb/nope.jpg"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3002"));
    }

    @Test
    void 不存在的键exists应返回false() {
        assertThat(storage.exists("originals/7/aa/bb/nope.jpg")).isFalse();
    }

    @Test
    void 越出根目录的存储键应被拒绝() {
        assertThatThrownBy(() -> storage.load("../../etc/passwd"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3001"));
    }
}
