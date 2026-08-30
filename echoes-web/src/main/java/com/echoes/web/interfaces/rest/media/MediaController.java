package com.echoes.web.interfaces.rest.media;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.application.media.MediaQueryService;
import com.echoes.web.application.media.MediaUploadService;
import com.echoes.web.application.media.dto.MediaCommitRequest;
import com.echoes.web.application.media.dto.MediaPage;
import com.echoes.web.application.media.dto.MediaStats;
import com.echoes.web.application.media.dto.MediaUploadResult;
import com.echoes.web.application.media.dto.SyncCheckRequest;
import com.echoes.web.application.media.dto.SyncCheckResponse;
import com.echoes.web.application.media.dto.UploadTicketRequest;
import com.echoes.web.application.media.dto.UploadTicketResponse;
import com.echoes.web.domain.model.media.MediaKind;
import com.echoes.web.interfaces.rest.support.CurrentUserId;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 相册的 JSON 接口。二进制内容由客户端凭下发的签名 URL 直接向 {@code /media/o/**} 取。 */
@RestController
@RequestMapping("/api/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaUploadService mediaUploadService;
    private final MediaQueryService mediaQueryService;

    /**
     * 提交入库：客户端把字节 PUT 到对象存储之后，来这里登记这一项。
     *
     * <p>幂等：重复提交同一份内容返回 deduplicated=true，不会产生第二条记录。
     */
    @PostMapping
    public ApiResponse<MediaUploadResult> commit(@CurrentUserId Long ownerId,
                                                 @Valid @RequestBody MediaCommitRequest request) {
        return ApiResponse.ok(mediaUploadService.commit(ownerId, request));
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
     * @param kind   可选的类别筛选，IMAGE / VIDEO；不传即全部。取值非法由框架转成 400
     */
    @GetMapping
    public ApiResponse<MediaPage> list(@CurrentUserId Long ownerId,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(required = false) Integer size,
                                       @RequestParam(required = false) MediaKind kind) {
        return ApiResponse.ok(mediaQueryService.list(ownerId, cursor, size, kind));
    }

    /** 相册规模：总数、图片数、视频数。相册列表页与个人信息页共用。 */
    @GetMapping("/stats")
    public ApiResponse<MediaStats> stats(@CurrentUserId Long ownerId) {
        return ApiResponse.ok(mediaQueryService.stats(ownerId));
    }
}
