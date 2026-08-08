package com.echoes.web.domain.port;

import org.springframework.core.io.InputStreamSource;

import java.util.Optional;

/**
 * 生成网格用的 JPEG 缩略图。
 *
 * <p><b>只产出第二份文件，永远不碰原图</b>——spec 的「原图原样、不压缩」是硬约束。
 *
 * <p>实现必须<b>优雅降级</b>：源图解不开时返回 {@link Optional#empty()} 而不是抛异常。
 * 这不是罕见分支——iPhone 默认拍的 HEIC 和所有视频，Java 的 ImageIO 都解不开。
 * 这些情况下客户端应随原文件带一张封面帧（poster），由上传流程改用它作源图。
 *
 * <p>参数用 {@link InputStreamSource} 而不是领域自造的流抽象：{@code Resource} 与
 * {@code MultipartFile} 都实现了它，已落盘文件和刚上传的 part 都能直接传入。
 * 这是本工程有意保留的一处 Spring 依赖，详见 README「分层约定」。
 */
public interface ThumbnailGenerator {

    Optional<byte[]> generate(InputStreamSource source);
}
