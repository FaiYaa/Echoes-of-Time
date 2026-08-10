package com.echoes.web.interfaces.rest.media;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.common.exception.BusinessException;
import com.echoes.common.result.ApiResponse;
import com.echoes.web.application.media.MediaObjectService;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.port.ObjectGateway;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerMapping;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 对象读写端点：<b>本服务扮演对象存储本身</b>。
 *
 * <p>客户端拿着签发的 URL 直接来这里 PUT 字节、GET 内容。
 * 这两个端点在 {@link SecurityConstants#PUBLIC_PATHS} 里，Spring Security 完全放行——
 * <b>唯一挡住越权的是签名校验</b>，它是 {@code MediaObjectService} 里每个方法的第一句。
 *
 * <p>对象键来自 URL，是攻击面。本类<b>不解析、不拼装</b>它，原样交给应用服务，
 * 由存储实现去做根目录约束检查——路径穿越的防线只能有一处，散在两处必然对不齐。
 *
 * <p>{@code @ConditionalOnBean(ObjectGateway.class)} 表达的是意图，不是接了 OSS 之后会生效的开关：
 * {@code LocalMediaStorage} 是无条件注册的 bean，且必须继续注册（存量的 local 行要靠它读出来），
 * 所以这条恒为真，本端点恒会注册；接 OSS 之后它只是不再服务新对象。
 */
@RestController
@ConditionalOnBean(ObjectGateway.class)
@RequiredArgsConstructor
public class MediaObjectController {

    private static final Duration CACHE_TTL = Duration.ofDays(365);

    private final MediaObjectService mediaObjectService;

    /**
     * 接收一次直传。
     *
     * <p>请求体<b>不进内存</b>：传给应用服务的是 {@code request::getInputStream} 方法引用，
     * 几 GB 的视频边读边落盘边算哈希。
     */
    @PutMapping(SecurityConstants.OBJECT_PATH_PREFIX + "**")
    public ApiResponse<Void> put(HttpServletRequest request,
                                 @RequestParam long expires,
                                 @RequestParam String sig) {
        InputStreamSource content = request::getInputStream;
        mediaObjectService.put(extractObjectKey(request), expires, sig, content);
        return ApiResponse.ok();
    }

    /**
     * 读取内容；带 {@code process} 时返回按需派生图。
     *
     * <p><b>返回类型必须是 {@code ResponseEntity<Resource>}</b>：Spring MVC 的
     * HttpEntityMethodProcessor 只在这种情况下才会自动处理 {@code Range}（切成 ResourceRegion
     * 回 206）与 {@code If-None-Match}（回 304）。改成返回 {@code byte[]} 会让视频必须整段
     * 下载完才能播。同理不要手动 setContentLength，会和分段响应打架。
     */
    @GetMapping(SecurityConstants.OBJECT_PATH_PREFIX + "**")
    public ResponseEntity<Resource> get(HttpServletRequest request,
                                        @RequestParam long expires,
                                        @RequestParam String sig,
                                        @RequestParam(required = false) String process) {
        MediaObjectContent content = mediaObjectService.get(extractObjectKey(request), expires, sig, process);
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

    /**
     * 取出 {@code /media/o/} 之后的那一整段作为对象键。
     *
     * <p>用 Spring 解析好的路径而不是自己 split {@code getRequestURI()}：后者是编码过的，
     * 自己解一遍必然与签名时用的原值对不上。
     *
     * <p><b>长度守卫不是防御性编程，是必需的</b>：{@code PathPattern} 的 {@code /**} 匹配零段，
     * 所以裸路径 {@code /media/o} 也会落到本方法，此时 {@code path} 比前缀还短，
     * 直接 substring 会抛 {@code StringIndexOutOfBoundsException}——本端点是公开的，
     * 那等于让未认证请求随手刷出 500 与整页 ERROR 堆栈。抛与其它非法请求相同的错误码，
     * 不给攻击者任何可区分的信号。
     */
    private String extractObjectKey(HttpServletRequest request) {
        String path = (String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        if (path == null || path.length() <= SecurityConstants.OBJECT_PATH_PREFIX.length()) {
            throw new BusinessException(StorageErrorCode.SIGNATURE_INVALID);
        }
        return path.substring(SecurityConstants.OBJECT_PATH_PREFIX.length());
    }
}
