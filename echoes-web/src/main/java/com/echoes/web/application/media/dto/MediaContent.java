package com.echoes.web.application.media.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.core.io.Resource;

/** 待回传给客户端的一份二进制内容。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaContent {

    private Resource resource;

    private String contentType;

    private String filename;

    /** 用内容哈希做 ETag：内容寻址下，哈希变了内容一定变了，反之亦然。 */
    private String etag;
}
