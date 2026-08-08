package com.echoes.web.application.media.dto;

/**
 * 上传结果。
 *
 * @param deduplicated true 表示服务端本来就有这份内容，本次没有新增。
 *                     迭代一不要求把它展示给用户（去重的界面提示属于迭代二），
 *                     但机制必须存在，客户端可据此跳过后续处理。
 */
public record MediaUploadResult(MediaItemView item, boolean deduplicated) {
}
