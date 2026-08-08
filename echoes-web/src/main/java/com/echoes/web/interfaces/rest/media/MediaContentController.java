package com.echoes.web.interfaces.rest.media;

import com.echoes.web.application.media.MediaContentService;
import com.echoes.web.application.media.dto.MediaContent;
import com.echoes.web.interfaces.rest.support.CurrentUserId;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 媒体二进制内容接口。
 *
 * <p>和 {@link MediaController} 分开，是因为这两类接口的关注点完全不同：那边返回统一的
 * {@code ApiResponse} JSON，这边返回裸字节流并要处理 Range、ETag、缓存头。
 */
@RestController
@RequestMapping("/api/media")
@RequiredArgsConstructor
public class MediaContentController {

    private static final Duration CACHE_TTL = Duration.ofDays(365);

    private final MediaContentService mediaContentService;

    /** 网格用的缩略图。没有缩略图的项返回 {@code MEDIA_4006}，客户端显示占位图。 */
    @GetMapping("/{mediaId}/thumbnail")
    public ResponseEntity<Resource> thumbnail(@CurrentUserId Long ownerId, @PathVariable Long mediaId) {
        return respond(mediaContentService.loadThumbnail(ownerId, mediaId));
    }

    /** 大图 / 视频原文件，与上传时字节完全一致。 */
    @GetMapping("/{mediaId}/original")
    public ResponseEntity<Resource> original(@CurrentUserId Long ownerId, @PathVariable Long mediaId) {
        return respond(mediaContentService.loadOriginal(ownerId, mediaId));
    }

    /**
     * 统一组装二进制响应。
     *
     * <p><b>返回类型必须是 {@code ResponseEntity<Resource>}</b>：Spring MVC 的
     * HttpEntityMethodProcessor 只在这种情况下才会自动处理 {@code Range} 请求
     * （切成 ResourceRegion 并回 206），视频拖拽播放全靠它。改成返回 {@code byte[]}
     * 会让视频必须整段下载完才能播。
     *
     * <p>同理，设了 ETag 之后 304 也是它自动比对 {@code If-None-Match} 完成的。
     * 不要手动 setContentLength，会和分段响应打架。
     */
    private ResponseEntity<Resource> respond(MediaContent content) {
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(content.getFilename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .eTag("\"" + content.getEtag() + "\"")
                // private：私人照片绝不能被中间代理缓存；immutable：内容寻址下内容永不改变
                .cacheControl(CacheControl.maxAge(CACHE_TTL).cachePrivate().immutable())
                .body(content.getResource());
    }
}
