package com.echoes.web.application.media.dto;

import org.springframework.core.io.Resource;

/**
 * 待回传给客户端的一份二进制内容。
 *
 * @param etag 用内容哈希做 ETag：内容寻址下，哈希变了内容一定变了，反之亦然
 */
public record MediaContent(Resource resource, String contentType, String filename, String etag) {
}
