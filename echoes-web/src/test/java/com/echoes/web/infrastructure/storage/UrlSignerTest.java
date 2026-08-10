package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.SignedObjectRequest;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlSignerTest {

    private static final String KEY = "originals/7/a9/8c/a98c.jpg";
    private static final Instant FUTURE = Instant.now().plus(Duration.ofHours(1));

    private final UrlSigner signer = new UrlSigner("test-signing-secret-at-least-32-bytes-long");

    private SignedObjectRequest request(String key, String method, ImageTransform transform,
                                        Instant expiresAt, String signature) {
        return new SignedObjectRequest(key, method, transform, expiresAt.getEpochSecond(), signature);
    }

    @Test
    void 自己签的签名应能通过校验() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatCode(() -> signer.verify(request(KEY, "GET", null, FUTURE, sig)))
                .doesNotThrowAnyException();
    }

    @Test
    void 换了对象键的签名应失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request("originals/8/a9/8c/a98c.jpg", "GET", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3003"));
    }

    @Test
    void 拿下载签名去上传应失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "PUT", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 改处理参数应使签名失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", new ImageTransform(512), FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 带处理参数的签名应能通过() {
        ImageTransform transform = new ImageTransform(512);
        String sig = signer.sign(KEY, "GET", transform, FUTURE);

        assertThatCode(() -> signer.verify(request(KEY, "GET", transform, FUTURE, sig)))
                .doesNotThrowAnyException();
    }

    @Test
    void 过期的签名应被拒绝并给出专门的错误码() {
        Instant past = Instant.now().minus(Duration.ofSeconds(1));
        String sig = signer.sign(KEY, "GET", null, past);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, past, sig)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3004"));
    }

    @Test
    void 空签名或乱码签名应被拒绝而不是抛非业务异常() {
        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, "!!!not-base64!!!")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 不同密钥签出的签名不应互认() {
        String sig = new UrlSigner("another-signing-secret-at-least-32-bytes").sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 过短或为空的密钥应在构造期就拒绝() {
        // 签名 URL 是媒体字节的唯一鉴权，短密钥等于门没锁——要在启动时就炸，而不是带病上线
        assertThatThrownBy(() -> new UrlSigner("too-short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("signing-secret");
        assertThatThrownBy(() -> new UrlSigner(null))
                .isInstanceOf(IllegalStateException.class);
    }
}
