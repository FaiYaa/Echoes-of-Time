package com.echoes.web.domain.model.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.MediaErrorCode;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * 网格分页游标：上一页最后一项的 (拍摄时间, 主键)。
 *
 * <p>编码成 Base64 是为了让客户端把它当作<b>不透明字符串</b>原样回传。
 * 将来排序依据变了，只改服务端即可，客户端不用跟着改。
 *
 * <p>时间按毫秒编码；入库时 {@code capturedAt} 也已截断到毫秒，两边精度一致，
 * 不会因为数据库的微秒精度导致锚点错位。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaCursor {

    private static final String SEPARATOR = ":";
    private static final int PART_COUNT = 2;

    private Instant capturedAt;

    private Long id;

    public String encode() {
        String raw = capturedAt.toEpochMilli() + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BusinessException 游标不可解析时抛 {@link MediaErrorCode#INVALID_CURSOR}
     */
    public static MediaCursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split(SEPARATOR);
            if (parts.length != PART_COUNT) {
                throw new IllegalArgumentException("游标应由时间与主键两段组成");
            }
            return new MediaCursor(Instant.ofEpochMilli(Long.parseLong(parts[0])), Long.parseLong(parts[1]));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(MediaErrorCode.INVALID_CURSOR,
                    MediaErrorCode.INVALID_CURSOR.getMessage(), ex);
        }
    }
}
