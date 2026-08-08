package com.echoes.web.domain.service;

import com.echoes.web.domain.model.media.CapturedAtSource;
import com.echoes.web.domain.service.CapturedAtResolver;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CapturedAtResolverTest {

    private static final Instant UPLOADED_AT = Instant.parse("2026-08-08T10:00:00Z");
    private static final Instant CLIENT_TIME = Instant.parse("2019-05-01T08:30:00Z");
    private static final Instant EXIF_TIME = Instant.parse("2019-05-01T09:30:00Z");

    @Test
    void 客户端给了拍摄时间时优先采用它() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(CLIENT_TIME, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(CLIENT_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.CLIENT);
    }

    @Test
    void 客户端没给时退回EXIF时间() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(null, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(EXIF_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.EXIF);
    }

    @Test
    void 两者都没有时退回上传时刻() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(null, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(UPLOADED_AT);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.FALLBACK);
    }

    @Test
    void 明显是未来的时间不可信应跳过以免永久钉在网格顶端() {
        Instant absurdFuture = UPLOADED_AT.plus(Duration.ofDays(30));

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(absurdFuture, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(EXIF_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.EXIF);
    }

    @Test
    void 允许一天以内的时钟误差() {
        Instant slightlyAhead = UPLOADED_AT.plus(Duration.ofHours(2));

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(slightlyAhead, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(slightlyAhead);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.CLIENT);
    }

    @Test
    void 元数据是零值这类史前时间应被跳过() {
        Instant prehistoric = Instant.parse("1899-12-31T00:00:00Z");

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(prehistoric, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(UPLOADED_AT);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.FALLBACK);
    }

    @Test
    void 客户端时间不可信而EXIF时间也不可信时应退回上传时刻() {
        Instant absurdFuture = UPLOADED_AT.plus(Duration.ofDays(30));
        Instant prehistoric = Instant.parse("1800-01-01T00:00:00Z");

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(absurdFuture, prehistoric, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(UPLOADED_AT);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.FALLBACK);
    }
}
