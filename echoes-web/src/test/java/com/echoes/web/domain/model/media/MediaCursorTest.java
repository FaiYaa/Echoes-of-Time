package com.echoes.web.domain.model.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.MediaCursor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaCursorTest {

    @Test
    void 编码后再解码应还原出原值() {
        MediaCursor original = new MediaCursor(Instant.parse("2019-05-01T08:30:00.123Z"), 4321L);

        assertThat(MediaCursor.decode(original.encode())).isEqualTo(original);
    }

    @Test
    void 游标应是对客户端不透明的URL安全字符串() {
        String encoded = new MediaCursor(Instant.parse("2019-05-01T08:30:00Z"), 1L).encode();

        assertThat(encoded)
                .doesNotContain("=", "+", "/")
                .doesNotContain("2019");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-base64!!", "", "YWJj", "MTIzNDU2"})
    void 非法游标应转成明确的业务错误而不是500(String cursor) {
        assertThatThrownBy(() -> MediaCursor.decode(cursor))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4004"));
    }
}
