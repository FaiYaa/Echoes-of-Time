package com.echoes.web.domain.model.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ImageTransformTest {

    @Test
    void 应解析出长边上限() {
        assertThat(ImageTransform.ofQuery("resize,512")).isEqualTo(new ImageTransform(512));
    }

    @Test
    void 解析结果应能原样编码回查询值() {
        assertThat(new ImageTransform(512).toQueryValue()).isEqualTo("resize,512");
    }

    @ParameterizedTest
    @ValueSource(strings = {"resize", "resize,", "resize,abc", "resize,0", "resize,-1", "crop,512", "512"})
    @NullAndEmptySource
    void 不合法的处理参数应解析成null而不是抛异常(String raw) {
        assertThat(ImageTransform.ofQuery(raw)).isNull();
    }

    @Test
    void 超大的长边应被拒绝以免被拿来打服务器() {
        assertThat(ImageTransform.ofQuery("resize,99999")).isNull();
    }
}
