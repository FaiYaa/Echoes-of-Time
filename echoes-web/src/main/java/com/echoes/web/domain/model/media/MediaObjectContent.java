package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.core.io.Resource;

/**
 * 待回传给客户端的一份二进制内容（由 {@code ObjectGateway.read} 产出）。
 *
 * <p>{@code Resource} 是端口层已备案的例外：字节传输交给 Spring MVC，
 * 领域层不该为了「一个可读的流」自造一套抽象。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaObjectContent {

    private Resource resource;

    private String contentType;

    private String filename;

    /** 内容寻址下哈希就是 ETag：哈希变了内容一定变了，反之亦然。 */
    private String etag;
}
