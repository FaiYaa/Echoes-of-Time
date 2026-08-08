package com.echoes.web.infrastructure.media;

import com.echoes.web.domain.model.media.MediaMetadata;
import com.echoes.web.domain.port.MediaMetadataExtractor;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.jpeg.JpegDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.mp4.media.Mp4VideoDirectory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * 读取媒体文件自带的元数据（拍摄时间、分辨率）。
 *
 * <p><b>本类永不向外抛异常</b>：元数据读不出来只是"排序依据少了一个候选、详情少两个字段"，
 * 绝不能因此让一次已经落盘成功的上传失败（spec：不丢数据优先）。
 *
 * <p>参数用 {@link InputStreamSource} 而不是 {@code Resource}，这样已落盘的文件和
 * 刚上传的 {@code MultipartFile} 都能直接传进来。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExifMediaMetadataExtractor implements MediaMetadataExtractor {

    private final MediaProperties mediaProperties;

    @Override
    public MediaMetadata extract(InputStreamSource content) {
        try (InputStream in = content.getInputStream()) {
            Metadata metadata = ImageMetadataReader.readMetadata(in);
            return new MediaMetadata(readCapturedAt(metadata), readWidth(metadata), readHeight(metadata));
        } catch (Exception ex) {
            log.debug("读取媒体元数据失败，按无元数据处理: {}", ex.toString());
            return MediaMetadata.empty();
        }
    }

    /** EXIF 的 DateTimeOriginal 不带时区，用配置的时区解释；MP4 的创建时间本身就是 UTC。 */
    private Instant readCapturedAt(Metadata metadata) {
        ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        if (exif != null) {
            Date original = exif.getDateOriginal(TimeZone.getTimeZone(mediaProperties.getExifFallbackZone()));
            if (original != null) {
                return original.toInstant();
            }
        }
        Mp4Directory mp4 = metadata.getFirstDirectoryOfType(Mp4Directory.class);
        if (mp4 != null) {
            Date created = mp4.getDate(Mp4Directory.TAG_CREATION_TIME, TimeZone.getTimeZone("UTC"));
            if (created != null) {
                return created.toInstant();
            }
        }
        return null;
    }

    private Integer readWidth(Metadata metadata) {
        return firstInt(metadata, List.of(
                new TagRef(ExifSubIFDDirectory.class, ExifSubIFDDirectory.TAG_EXIF_IMAGE_WIDTH),
                new TagRef(JpegDirectory.class, JpegDirectory.TAG_IMAGE_WIDTH),
                new TagRef(Mp4VideoDirectory.class, Mp4VideoDirectory.TAG_WIDTH)));
    }

    private Integer readHeight(Metadata metadata) {
        return firstInt(metadata, List.of(
                new TagRef(ExifSubIFDDirectory.class, ExifSubIFDDirectory.TAG_EXIF_IMAGE_HEIGHT),
                new TagRef(JpegDirectory.class, JpegDirectory.TAG_IMAGE_HEIGHT),
                new TagRef(Mp4VideoDirectory.class, Mp4VideoDirectory.TAG_HEIGHT)));
    }

    /** 按顺序找第一个能读出正整数的 tag。 */
    private Integer firstInt(Metadata metadata, List<TagRef> candidates) {
        for (TagRef candidate : candidates) {
            Directory directory = metadata.getFirstDirectoryOfType(candidate.getDirectoryType());
            if (directory == null || !directory.containsTag(candidate.getTag())) {
                continue;
            }
            Integer value = directory.getInteger(candidate.getTag());
            if (value != null && value > 0) {
                return value;
            }
        }
        return null;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    private static class TagRef {

        private Class<? extends Directory> directoryType;

        private int tag;
    }
}
