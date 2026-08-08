package com.echoes.web.application.media.dto;

import com.echoes.web.domain.model.media.MediaConstants;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 查缺请求：客户端报上本机相册里每一项的内容哈希。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SyncCheckRequest {

    /**
     * SHA-256 的十六进制串，大小写均可。单次上限见
     * {@link MediaConstants#SYNC_CHECK_MAX_HASHES}，超出请分批提交。
     */
    @NotEmpty(message = "至少要提交一个内容哈希")
    @Size(max = MediaConstants.SYNC_CHECK_MAX_HASHES,
            message = "单次最多提交 " + MediaConstants.SYNC_CHECK_MAX_HASHES + " 个内容哈希")
    private List<@Pattern(regexp = MediaConstants.CONTENT_HASH_PATTERN,
            message = "内容哈希必须是 64 位十六进制的 SHA-256") String> hashes;
}
