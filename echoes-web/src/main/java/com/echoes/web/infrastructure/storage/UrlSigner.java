package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.SignedObjectRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * URL 签名。
 *
 * <p>签名让 URL <b>自带鉴权</b>——CDN 与对象存储不认识我们的 JWT，客户端拿到 URL 后是
 * 直连存储的，中间没有我们的过滤器链。
 *
 * <p>规范串覆盖每一个会影响响应的要素，任何一个被改动签名都会失效：
 * <pre>{method}\n{objectKey}\n{transform}\n{expiresAtEpochSecond}</pre>
 */
class UrlSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    /** HS256 要求密钥至少与摘要等长（32 字节），短密钥会显著削弱签名强度。 */
    private static final int MIN_SECRET_BYTES = 32;

    UrlSigner(String secret) {
        byte[] key = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < MIN_SECRET_BYTES) {
            // 签名 URL 是媒体字节的唯一鉴权，密钥太短等于门没锁。宁可起不来也不要带病上线
            throw new IllegalStateException(
                    "echoes.storage.local.signing-secret 至少需要 " + MIN_SECRET_BYTES
                            + " 字节，当前只有 " + key.length + " 字节");
        }
        this.secret = key;
    }

    String sign(String objectKey, String method, ImageTransform transform, Instant expiresAt) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac(canonical(objectKey, method, transform, expiresAt.getEpochSecond())));
    }

    /**
     * @throws BusinessException 签名不符抛 {@link StorageErrorCode#SIGNATURE_INVALID}，
     *                           过期抛 {@link StorageErrorCode#SIGNATURE_EXPIRED}
     */
    void verify(SignedObjectRequest request) {
        byte[] expected = mac(canonical(request.getObjectKey(), request.getMethod(),
                request.getTransform(), request.getExpiresAtEpochSecond()));

        // 常量时间比较：String.equals 会因短路比较泄漏「前几位对了」
        if (!MessageDigest.isEqual(expected, decode(request.getSignature()))) {
            throw new BusinessException(StorageErrorCode.SIGNATURE_INVALID);
        }
        // 先验签名再验过期：这样错误码才能区分「签名对但过期」与「签名错」
        if (Instant.now().getEpochSecond() > request.getExpiresAtEpochSecond()) {
            throw new BusinessException(StorageErrorCode.SIGNATURE_EXPIRED);
        }
    }

    private String canonical(String objectKey, String method, ImageTransform transform, long expiresAt) {
        return method + "\n" + objectKey + "\n"
                + (transform == null ? "" : transform.toQueryValue()) + "\n" + expiresAt;
    }

    private byte[] mac(String canonical) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("URL 签名失败", ex);
        }
    }

    private byte[] decode(String signature) {
        if (signature == null || signature.isBlank()) {
            return new byte[0];
        }
        try {
            return Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException ex) {
            return new byte[0];
        }
    }
}
