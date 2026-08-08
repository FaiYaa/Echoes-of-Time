package com.echoes.web.infrastructure.media;

import com.echoes.web.infrastructure.media.MediaProperties;
import com.echoes.web.infrastructure.media.ThumbnailatorThumbnailGenerator;
import com.echoes.web.testsupport.MediaTestFixtures;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.ZoneId;
import java.util.Optional;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;

class ThumbnailatorThumbnailGeneratorTest {

    private final ThumbnailatorThumbnailGenerator generator =
            new ThumbnailatorThumbnailGenerator(new MediaProperties(512, 0.8f, ZoneId.of("Asia/Shanghai")));

    @Test
    void 大图应被等比缩到长边不超过配置上限() throws IOException {
        Optional<byte[]> thumbnail = generator.generate(new ByteArrayResource(MediaTestFixtures.jpeg(2000, 1000)));

        assertThat(thumbnail).isPresent();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(thumbnail.get()));
        assertThat(image.getWidth()).isEqualTo(512);
        assertThat(image.getHeight()).isEqualTo(256);
    }

    @Test
    void 缩略图应显著小于原图() {
        byte[] original = MediaTestFixtures.jpeg(2000, 1000);

        Optional<byte[]> thumbnail = generator.generate(new ByteArrayResource(original));

        assertThat(thumbnail).isPresent();
        assertThat(thumbnail.get().length).isLessThan(original.length);
    }

    @Test
    void 解不开的内容应返回空而不是抛异常() {
        assertThat(generator.generate(new ByteArrayResource(MediaTestFixtures.fakeVideo()))).isEmpty();
    }

    @Test
    void 空内容应返回空() {
        assertThat(generator.generate(new ByteArrayResource(new byte[0]))).isEmpty();
    }
}
