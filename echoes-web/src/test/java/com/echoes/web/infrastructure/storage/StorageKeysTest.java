package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;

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

    @Test
    void 封面帧键应单独一棵树且固定jpg() {
        assertThat(StorageKeys.poster(12L, HASH)).isEqualTo("posters/12/6b/ba/" + HASH + ".jpg");
    }

    /** 只有原文件的键内嵌的是它自己那份字节的哈希；封面帧内嵌的是原文件的。 */
    @Test
    void 只有原文件键才是自身内容寻址的() {
        assertThat(StorageKeys.isSelfAddressed(StorageKeys.original(12L, HASH, "jpg"))).isTrue();
        assertThat(StorageKeys.isSelfAddressed(StorageKeys.poster(12L, HASH))).isFalse();
        assertThat(StorageKeys.isSelfAddressed(StorageKeys.thumbnail(12L, HASH))).isFalse();
        assertThat(StorageKeys.isSelfAddressed(null)).isFalse();
        // 前缀必须整段匹配，不能被 originalsomething/ 这种蒙混过去
        assertThat(StorageKeys.isSelfAddressed("originalsomething/12/ab/cd/x.jpg")).isFalse();
    }

    @Test
    void 派生图键应同时区分源对象与处理参数() {
        String source = StorageKeys.original(12L, HASH, "jpg");

        String small = StorageKeys.derived(source, new ImageTransform(256));
        String large = StorageKeys.derived(source, new ImageTransform(512));

        assertThat(small).startsWith("derived/").isNotEqualTo(large);
        assertThat(large).contains("512");
    }

    @Test
    void 同源同参数的派生键应稳定可复现() {
        String source = StorageKeys.original(12L, HASH, "jpg");

        assertThat(StorageKeys.derived(source, new ImageTransform(512)))
                .isEqualTo(StorageKeys.derived(source, new ImageTransform(512)));
    }
}
