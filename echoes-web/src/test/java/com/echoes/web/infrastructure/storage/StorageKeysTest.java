package com.echoes.web.infrastructure.storage;

import com.echoes.web.infrastructure.storage.StorageKeys;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StorageKeysTest {

    private static final String HASH = "6bba5d7bf67384b73fc8912e29a91ef16dd843ac8efc08e98c7aedeb4295ca73";

    @Test
    void 原文件键应按哈希前四位分两级目录打散() {
        assertThat(StorageKeys.original(12L, HASH, "jpg"))
                .isEqualTo("originals/12/6b/ba/" + HASH + ".jpg");
    }

    @Test
    void 缩略图键固定为jpg且与原文件分开存放() {
        assertThat(StorageKeys.thumbnail(12L, HASH))
                .isEqualTo("thumbnails/12/6b/ba/" + HASH + ".jpg");
    }

    @Test
    void 同一份内容对不同用户应落在各自的目录下() {
        assertThat(StorageKeys.original(1L, HASH, "jpg"))
                .isNotEqualTo(StorageKeys.original(2L, HASH, "jpg"));
    }

    @Test
    void 哈希过短时应立即失败而不是生成畸形路径() {
        assertThatThrownBy(() -> StorageKeys.original(1L, "ab", "jpg"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 缺少必要参数时应立即失败() {
        assertThatThrownBy(() -> StorageKeys.original(null, HASH, "jpg"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StorageKeys.original(1L, HASH, ""))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
