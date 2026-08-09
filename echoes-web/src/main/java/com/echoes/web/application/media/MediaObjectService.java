package com.echoes.web.application.media;

import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.model.media.SignedObjectRequest;
import com.echoes.web.domain.port.ObjectGateway;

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
 * <p>{@code @ConditionalOnBean(ObjectGateway.class)}：将来接 OSS 时不会有这个 bean
 * （字节由 OSS 自己收发），本服务就不该再暴露对象端点。
 */
@Service
@ConditionalOnBean(ObjectGateway.class)
@RequiredArgsConstructor
public class MediaObjectService {

    private static final String METHOD_PUT = "PUT";
    private static final String METHOD_GET = "GET";

    private final ObjectGateway objectGateway;

    /** 接收一次直传。先验签，再收字节。 */
    public void put(String objectKey, long expiresAtEpochSecond, String signature, InputStreamSource content) {
        objectGateway.verify(new SignedObjectRequest(objectKey, METHOD_PUT, null, expiresAtEpochSecond, signature));
        objectGateway.receive(objectKey, content);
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
