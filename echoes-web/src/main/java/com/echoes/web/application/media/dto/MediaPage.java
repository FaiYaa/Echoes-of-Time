package com.echoes.web.application.media.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 网格的一页。
 *
 * <p>刻意不返回总条数：网格是无限滚动，客户端用不上总数，而 {@code count(*)} 在几十万行上
 * 恰恰是最慢的查询。存储用量是迭代二的独立接口。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaPage {

    private List<MediaItemView> items;

    /** 取下一页时原样回传；为 null 表示已经到底。 */
    private String nextCursor;

    /** 等价于 {@code nextCursor != null}，给客户端一个更直白的判断字段。 */
    private boolean hasMore;
}
