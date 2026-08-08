package com.echoes.web.domain.service;

import com.echoes.web.domain.model.media.CapturedAtSource;

import java.time.Duration;
import java.time.Instant;

/**
 * 决定一个媒体项最终用哪个"拍摄时间"排序。
 *
 * <p>spec 要求"补传的老照片按拍摄时间排在正确的历史位置，而不是堆在今天"，
 * 这个类就是那条需求的全部实现，所以刻意做成不依赖任何框架的纯函数，便于覆盖各种边界。
 *
 * <p>取值顺序：客户端时间 → 文件元数据时间 → 上传时刻。客户端排在前面，是因为
 * iOS 的 {@code PHAsset.creationDate} 与安卓的 {@code MediaStore.DATE_TAKEN} 都是带时区的
 * 绝对时刻；EXIF 的 {@code DateTimeOriginal} 反而不带时区、需要猜时区。
 */
public final class CapturedAtResolver {

    /** 允许的时钟误差：手机时间比服务器快一点是常事，超过一天就当它坏了。 */
    private static final Duration MAX_CLOCK_SKEW = Duration.ofDays(1);

    /** 早于此时间的候选值一律视为脏数据（元数据缺失时常见的 0 值）。 */
    private static final Instant EARLIEST_PLAUSIBLE = Instant.parse("1900-01-01T00:00:00Z");

    private CapturedAtResolver() {
    }

    public static Resolved resolve(Instant clientCapturedAt, Instant exifCapturedAt, Instant uploadedAt) {
        Instant upperBound = uploadedAt.plus(MAX_CLOCK_SKEW);
        if (isPlausible(clientCapturedAt, upperBound)) {
            return new Resolved(clientCapturedAt, CapturedAtSource.CLIENT);
        }
        if (isPlausible(exifCapturedAt, upperBound)) {
            return new Resolved(exifCapturedAt, CapturedAtSource.EXIF);
        }
        return new Resolved(uploadedAt, CapturedAtSource.FALLBACK);
    }

    private static boolean isPlausible(Instant candidate, Instant upperBound) {
        return candidate != null
                && candidate.isAfter(EARLIEST_PLAUSIBLE)
                && candidate.isBefore(upperBound);
    }

    @lombok.Data
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class Resolved {

        private Instant capturedAt;

        private CapturedAtSource source;
    }
}
