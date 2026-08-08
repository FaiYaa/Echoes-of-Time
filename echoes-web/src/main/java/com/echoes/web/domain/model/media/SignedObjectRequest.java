package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 一次带签名的对象读写请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SignedObjectRequest {

    private String objectKey;

    /** HTTP 方法，签名对它敏感——下载签名不能拿去上传。 */
    private String method;

    /** 派生处理；为 null 表示取原始对象。 */
    private ImageTransform transform;

    private long expiresAtEpochSecond;

    private String signature;
}
