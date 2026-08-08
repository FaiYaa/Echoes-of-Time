package com.echoes.web.domain.model.media;

/**
 * 拍摄时间的来源。
 *
 * <p>入库保留它，是为了将来排查"某张老照片为什么排错了位置"时不用靠猜。
 */
public enum CapturedAtSource {

    /** 客户端从系统相册读到的绝对时刻，最可信。 */
    CLIENT,

    /** 文件自带的 EXIF / MP4 元数据。 */
    EXIF,

    /** 前两者都拿不到，退回上传时刻。 */
    FALLBACK
}
