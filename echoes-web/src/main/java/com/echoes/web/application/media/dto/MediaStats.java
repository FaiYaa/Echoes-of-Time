package com.echoes.web.application.media.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 相册规模统计。
 *
 * <p>相册列表页的条目数量与「我的·用户信息」的已备份数量共用这一个接口——
 * 两个数字来自同一份数据，做成两个接口只会让它们有机会对不上。
 *
 * <p>{@code total} 单独查而不是 imageCount + videoCount：将来若新增媒体大类，
 * 加出来的总数会悄悄少一块。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaStats {

    private long total;

    private long imageCount;

    private long videoCount;
}
