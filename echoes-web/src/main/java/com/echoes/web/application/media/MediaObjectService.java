package com.echoes.web.application.media;

import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.SignedObjectRequest;
import com.echoes.web.domain.port.ObjectGateway;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;

/**
 * 对象读写：本服务扮演对象存储时的收发字节用例。
 *
 * <p><b>这两个方法都没有 ownerId 参数，也不该有</b>——调用它们的端点在
 * {@code SecurityConstants.PUBLIC_PATHS} 里，请求根本没有登录态。挡住越权的全部力量
 * 来自签名：签名覆盖了 objectKey，而 objectKey 里嵌着 ownerId，换个用户的键签名立刻失效。
 * 所以<b>验签必须是每个方法的第一句</b>，验不过就抛，绝不能在那之前碰任何文件。
 *
 * <p>{@code @ConditionalOnBean(ObjectGateway.class)} 表达的是意图——「没有自己托管字节的存储实现时，
 * 就不该暴露对象端点」——而不是一个会在接 OSS 后生效的开关：{@code LocalMediaStorage} 是无条件注册的
 * bean，且必须继续注册（存量的 local 行要靠它读出来），所以这条恒为真，本类恒会注册。
 */
@Service
@ConditionalOnBean(ObjectGateway.class)
@RequiredArgsConstructor
public class MediaObjectService {

    private static final String METHOD_PUT = "PUT";
    private static final String METHOD_GET = "GET";

    /**
     * 查不到对应票据时的兜底写入上限（票据可能已经过期被清理）。取得比手机拍的视频宽松，
     * 但绝不能是"无限"——这道闸就是为了不让一个签名 URL 被拿去写任意大的文件。
     */
    private static final long DEFAULT_MAX_UPLOAD_BYTES = 4L * 1024 * 1024 * 1024;

    private final ObjectGateway objectGateway;
    private final MediaUploadTicketRepository mediaUploadTicketRepository;

    /**
     * 接收一次直传。先验签，再按签发时落的票据取出声明大小当上限，最后才收字节。
     *
     * <p>取上限这一步特意排在验签<b>之后</b>：查库不是免费的，未认证请求应该先被签名挡掉，
     * 不该让每一次伪造请求都触发一次数据库查询。
     */
    public void put(String objectKey, long expiresAtEpochSecond, String signature, InputStreamSource content) {
        objectGateway.verify(new SignedObjectRequest(objectKey, METHOD_PUT, null, expiresAtEpochSecond, signature));
        objectGateway.receive(objectKey, content, maxBytesFor(objectKey));
    }

    /**
     * 票据查不到、或查到了但没记大小（历史行）时，一律退回兜底上限，不放任无限。
     *
     * <p>{@code Optional.map} 在映射结果为 null 时自动折叠成空 {@code Optional}，
     * 所以「查到票据但 {@code fileSize} 是 null」与「压根查不到票据」在这里走的是同一条兜底。
     */
    private long maxBytesFor(String objectKey) {
        return mediaUploadTicketRepository.findByStorageProviderAndObjectKey(objectGateway.provider(), objectKey)
                .map(MediaUploadTicket::getFileSize)
                .orElse(DEFAULT_MAX_UPLOAD_BYTES);
    }

    /**
     * 读取内容。先验签，再读。
     *
     * <p>{@code process} 必须<b>在验签之前</b>解析成 {@link ImageTransform} 并放进
     * {@link SignedObjectRequest}：签名覆盖了 transform，验签得用同一个值。
     * 解析不出来（null 或不合法）就等于「取原始对象」，签名里的 transform 段也是空串，两边自然一致。
     */
    public MediaObjectContent get(String objectKey, long expiresAtEpochSecond, String signature, String process) {
        ImageTransform transform = ImageTransform.ofQuery(process);
        objectGateway.verify(
                new SignedObjectRequest(objectKey, METHOD_GET, transform, expiresAtEpochSecond, signature));
        return objectGateway.read(objectKey, transform);
    }
}
