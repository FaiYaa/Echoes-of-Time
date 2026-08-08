package com.echoes.web.testsupport;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

/**
 * 测试用媒体字节。
 *
 * <p>刻意用程序生成而不是往仓库里塞二进制夹具：生成的 JPEG 有真实的分辨率信息，
 * 足以覆盖本工程需要的分支，也不会让仓库随测试增长而变胖。
 *
 * <p>注意它<b>不含 EXIF</b>，所以"EXIF 里有拍摄时间时能读出来"这条路径无法在单测里覆盖，
 * 改由端到端验证用真机照片人工确认；取值顺序本身已由 {@link CapturedAtResolverTest} 全覆盖。
 */
public final class MediaTestFixtures {

    private MediaTestFixtures() {
    }

    /** 生成一张指定尺寸的 JPEG（无 EXIF）。 */
    public static byte[] jpeg(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(32, 96, 160));
        graphics.fillRect(0, 0, width, height);
        graphics.setColor(Color.WHITE);
        graphics.fillOval(width / 4, height / 4, width / 2, height / 2);
        graphics.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "jpg", out);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }

    /** 一段不是真视频的字节，用来验证"解不开的内容不会把上传搞挂"。 */
    public static byte[] fakeVideo() {
        return "这不是一个真正的 mp4，解析器应该优雅地放弃".getBytes(StandardCharsets.UTF_8);
    }
}
