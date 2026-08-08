package com.echoes.common.result;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 统一分页响应体。
 *
 * <p>不要直接把 Spring Data 的 {@link Page} 序列化给客户端——它的 JSON 结构
 * 会随 Spring Data 版本变化，且包含大量客户端用不到的字段。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PageResult<T> {

    /** 当前页数据。 */
    private List<T> items;

    /** 总条数。 */
    private long total;

    /** 当前页码，从 0 开始。 */
    private int page;

    /** 每页条数。 */
    private int size;

    public static <T> PageResult<T> of(Page<T> page) {
        return new PageResult<>(page.getContent(), page.getTotalElements(), page.getNumber(), page.getSize());
    }
}
