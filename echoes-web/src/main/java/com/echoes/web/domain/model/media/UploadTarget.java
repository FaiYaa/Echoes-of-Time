package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * 一次直传的目标。
 *
 * <p>拿到它的客户端<b>不再把字节发给本服务</b>，而是照着 {@link #method} 与 {@link #headers}
 * 直接往 {@link #url} 上传——URL 自带签名，存储或 CDN 凭它放行。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadTarget {

    /** 完整的、可直接 PUT 的 URL（含签名与过期参数）。 */
    private String url;

    /** 固定 {@code PUT}。签名对方法敏感，拿去做别的动作会失效。 */
    private String method;

    /** 客户端必须原样带上的请求头，如 {@code Content-Type}。 */
    private Map<String, String> headers;

    /**
     * 这次上传对应的对象键，客户端提交入库时要回传。
     *
     * <p>键由存储实现自己决定，调用方不参与拼装。
     */
    private String objectKey;

    /** URL 失效时刻。过了就得重新申请，不能续期。 */
    private Instant expiresAt;
}
