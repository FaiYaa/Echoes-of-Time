package com.echoes.web.interfaces.rest.media;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.application.media.MediaQueryService;
import com.echoes.web.application.media.MediaUploadService;
import com.echoes.web.application.media.dto.MediaPage;
import com.echoes.web.application.media.dto.MediaUploadResult;
import com.echoes.web.application.media.dto.SyncCheckRequest;
import com.echoes.web.application.media.dto.SyncCheckResponse;
import com.echoes.web.application.media.dto.UploadTicketRequest;
import com.echoes.web.application.media.dto.UploadTicketResponse;
import com.echoes.web.interfaces.rest.support.CurrentUserId;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;

/** 相册的 JSON 接口。二进制内容读取在 {@code MediaContentController}。 */
@RestController
@RequestMapping("/api/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaUploadService mediaUploadService;
    private final MediaQueryService mediaQueryService;

    /**
     * 上传一份照片或视频，原图原样保存。
     *
     * <p><b>幂等</b>：同一用户重复上传同一份内容不会产生第二条记录，返回值的
     * {@code deduplicated} 会是 true。客户端中断后重传整项是完全安全的。
     *
     * @param file        原文件，必填
     * @param poster      封面帧，可选。视频必须提供，HEIC 强烈建议提供，否则不会有缩略图
     * @param capturedAt  客户端读到的拍摄时刻（ISO-8601，如 {@code 2019-05-01T08:30:00Z}），可选但强烈建议
     * @param contentHash 客户端算的 SHA-256，可选；提供后服务端会核对，能挡住传输过程中损坏的文件
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MediaUploadResult> upload(
            @CurrentUserId Long ownerId,
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "poster", required = false) MultipartFile poster,
            @RequestParam(value = "capturedAt", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant capturedAt,
            @RequestParam(value = "contentHash", required = false) String contentHash) {
        return ApiResponse.ok(mediaUploadService.upload(ownerId, file, poster, capturedAt, contentHash));
    }

    /**
     * 申请上传：客户端上传前先来这里换一张票据，拿到可直接 PUT 的签名 URL。
     *
     * <p>已经备份过的内容会返回 alreadyExists=true，客户端据此跳过上传与提交。
     */
    @PostMapping("/uploads")
    public ApiResponse<UploadTicketResponse> issueUploadTicket(@CurrentUserId Long ownerId,
                                                                @Valid @RequestBody UploadTicketRequest request) {
        return ApiResponse.ok(mediaUploadService.issueTicket(ownerId, request));
    }

    /**
     * 查缺：客户端报上本机相册每一项的 SHA-256，服务端回答哪些还没备份。
     *
     * <p>App 每次启动调一次即可完成"补传 + 去重 + 续传剩余项"，服务端不保存同步会话状态。
     * 用 POST 而不是 GET，是因为一次要提交几百个 64 字符的哈希，URL 装不下。
     */
    @PostMapping("/sync/check")
    public ApiResponse<SyncCheckResponse> checkMissing(@CurrentUserId Long ownerId,
                                                       @Valid @RequestBody SyncCheckRequest request) {
        return ApiResponse.ok(mediaQueryService.findMissing(ownerId, request.getHashes()));
    }

    /**
     * 网格列表：按拍摄时间从新到旧，游标分页。
     *
     * @param cursor 上一页返回的 nextCursor，原样回传即可；首页不传
     * @param size   每页条数，不传或越界会被收敛到 [1, 100]，默认 20
     */
    @GetMapping
    public ApiResponse<MediaPage> list(@CurrentUserId Long ownerId,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(mediaQueryService.list(ownerId, cursor, size));
    }
}
