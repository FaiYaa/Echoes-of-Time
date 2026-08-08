package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 派生图处理描述。
 *
 * <p>查询值形如 {@code resize,512}，语义是「等比缩到长边不超过 512」。这个形状刻意贴近
 * 对象存储的图片处理参数（OSS 的 {@code x-oss-process=image/resize,l_512}），
 * 将来换 CDN 只需换编码方式，客户端拿到的仍是一个能直接用的 URL。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImageTransform {

    /** 允许的最大长边，防止有人用 {@code resize,99999} 把服务器算力吃光。 */
    public static final int MAX_EDGE_LIMIT = 4096;

    private static final String RESIZE_PREFIX = "resize,";

    private int maxEdge;

    /** 解析查询值；不合法一律返回 null，由调用方当作「不做处理」。 */
    public static ImageTransform ofQuery(String raw) {
        if (raw == null || !raw.startsWith(RESIZE_PREFIX)) {
            return null;
        }
        try {
            int edge = Integer.parseInt(raw.substring(RESIZE_PREFIX.length()));
            return (edge > 0 && edge <= MAX_EDGE_LIMIT) ? new ImageTransform(edge) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public String toQueryValue() {
        return RESIZE_PREFIX + maxEdge;
    }
}
