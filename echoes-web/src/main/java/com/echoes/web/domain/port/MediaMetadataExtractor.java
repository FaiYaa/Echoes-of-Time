package com.echoes.web.domain.port;

import com.echoes.web.domain.model.media.MediaMetadata;

import org.springframework.core.io.InputStreamSource;

/**
 * 读取媒体文件自带的元数据（拍摄时间、分辨率）。
 *
 * <p>实现<b>永不向外抛异常</b>：元数据读不出来只是「排序依据少了一个候选、详情少两个字段」，
 * 绝不能因此让一次已经落盘成功的上传失败（spec：不丢数据优先）。读不到时返回
 * {@link MediaMetadata#EMPTY}。
 *
 * <p>参数用 {@link InputStreamSource}：{@code Resource} 与 {@code MultipartFile} 都实现了它，
 * 已落盘文件与刚上传的字节流都能直接传入。
 */
public interface MediaMetadataExtractor {

    MediaMetadata extract(InputStreamSource content);
}
