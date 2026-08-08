package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.testsupport.MediaTestFixtures;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class LocalImageTransformerTest {

    private final LocalImageTransformer transformer = new LocalImageTransformer();

    @TempDir
    Path dir;

    private Path write(String name, byte[] bytes) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, bytes);
        return p;
    }

    /** 匹配 LocalImageTransformer 用 {@code Files.createTempFile(..., ".derived-", ".tmp")} 建的临时文件。 */
    private long leftoverTempFileCount() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().startsWith(".derived-")).count();
        }
    }

    @Test
    void 应把大图等比缩到长边上限() throws IOException {
        Path source = write("src.jpg", MediaTestFixtures.jpeg(2000, 1000));
        Path target = dir.resolve("out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(512))).isTrue();

        BufferedImage image = ImageIO.read(target.toFile());
        assertThat(image.getWidth()).isEqualTo(512);
        assertThat(image.getHeight()).isEqualTo(256);
    }

    @Test
    void 派生图应显著小于源图() throws IOException {
        byte[] original = MediaTestFixtures.jpeg(2000, 1000);
        Path source = write("src.jpg", original);
        Path target = dir.resolve("out.jpg");

        transformer.transform(source, target, new ImageTransform(512));

        assertThat(Files.size(target)).isLessThan(original.length);
    }

    @Test
    void 解不开的源应返回false且不留下半成品() throws IOException {
        Path source = write("fake.mp4", MediaTestFixtures.fakeVideo());
        Path target = dir.resolve("out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(512))).isFalse();
        assertThat(Files.exists(target)).isFalse();
        assertThat(leftoverTempFileCount()).isZero();
    }

    @Test
    void 目标目录不存在时应自动建出来() throws IOException {
        Path source = write("src.jpg", MediaTestFixtures.jpeg(800, 600));
        Path target = dir.resolve("a/b/c/out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(256))).isTrue();
        assertThat(Files.isRegularFile(target)).isTrue();
    }
}
