package com.echoes.web.infrastructure.media;

import com.echoes.web.domain.model.media.MediaMetadata;
import com.echoes.web.infrastructure.media.ExifMediaMetadataExtractor;
import com.echoes.web.infrastructure.media.MediaProperties;
import com.echoes.web.testsupport.MediaTestFixtures;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class ExifMediaMetadataExtractorTest {

    private final ExifMediaMetadataExtractor extractor =
            new ExifMediaMetadataExtractor(new MediaProperties(512, 0.8f, ZoneId.of("Asia/Shanghai")));

    @Test
    void 应从JPEG中读出分辨率() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.jpeg(640, 480)));

        assertThat(metadata.width()).isEqualTo(640);
        assertThat(metadata.height()).isEqualTo(480);
    }

    @Test
    void 没有EXIF拍摄时间时应返回null而不是当前时间() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.jpeg(64, 64)));

        assertThat(metadata.capturedAt()).isNull();
    }

    @Test
    void 解析不了的内容应返回空元数据而不是抛异常() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.fakeVideo()));

        assertThat(metadata).isEqualTo(MediaMetadata.EMPTY);
    }

    @Test
    void 空内容也不应抛异常() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(new byte[0]));

        assertThat(metadata).isEqualTo(MediaMetadata.EMPTY);
    }
}
