package com.echoes.web.application.media.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 查缺结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SyncCheckResponse {

    /** 还没备份、需要上传的哈希。顺序与请求一致且已去重，客户端可直接当作上传队列。 */
    private List<String> missing;
}
