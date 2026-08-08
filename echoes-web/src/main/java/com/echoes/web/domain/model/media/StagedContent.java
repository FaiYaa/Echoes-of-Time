package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 已写入暂存区、但还没转正的内容。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StagedContent {

    /** 暂存位置的不透明标识，只有 {@code MediaStorage} 自己认识。 */
    private String stagingKey;

    /** 内容的 SHA-256（小写十六进制），既是去重依据也是完整性校验值。 */
    private String sha256Hex;

    /** 字节数。 */
    private long size;
}
