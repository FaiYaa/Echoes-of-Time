package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 存储里一个确实存在的对象。
 *
 * <p>它是「字节真的到位了」的凭据：直传路径下服务端没经手字节，入库前必须先拿到它，
 * 否则库里会出现指向空气的记录。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StoredObject {

    private String objectKey;

    /** 存储侧实测的内容 SHA-256（小写十六进制）。 */
    private String sha256Hex;

    private long size;
}
