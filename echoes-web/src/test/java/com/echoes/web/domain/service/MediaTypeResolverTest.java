package com.echoes.web.domain.service;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.MediaKind;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaTypeResolverTest {

    @ParameterizedTest
    @CsvSource({
            "IMG_0001.JPG,     IMAGE, image/jpeg,      jpg",
            "photo.jpeg,       IMAGE, image/jpeg,      jpeg",
            "shot.png,         IMAGE, image/png,       png",
            "IMG_0002.HEIC,    IMAGE, image/heic,      heic",
            "clip.mp4,         VIDEO, video/mp4,       mp4",
            "IMG_0003.MOV,     VIDEO, video/quicktime, mov"
    })
    void 应按扩展名识别类型且大小写不敏感(String filename, String kind, String contentType, String extension) {
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(filename);

        assertThat(resolved.getKind()).isEqualTo(MediaKind.valueOf(kind));
        assertThat(resolved.getContentType()).isEqualTo(contentType);
        assertThat(resolved.getExtension()).isEqualTo(extension);
    }

    @Test
    void 扩展名应统一转成小写以保证同一内容只有一个存储键() {
        assertThat(MediaTypeResolver.resolve("A.JPG").getExtension()).isEqualTo("jpg");
    }

    @ParameterizedTest
    @ValueSource(strings = {"notes.txt", "archive.zip", "noextension", "trailingdot."})
    @NullAndEmptySource
    void 无法识别的文件应被拒绝(String filename) {
        assertThatThrownBy(() -> MediaTypeResolver.resolve(filename))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4001"));
    }

    @Test
    void 带路径的文件名应只取最后一段() {
        assertThat(MediaTypeResolver.resolve("DCIM/100APPLE/IMG_0004.jpg").getExtension()).isEqualTo("jpg");
    }
}
