package com.echoes.web.domain.port;

import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.model.media.SignedObjectRequest;
import com.echoes.web.domain.model.media.StoredObject;

import org.springframework.core.io.InputStreamSource;

/**
 * 对象网关：<b>只有「字节由本服务自己托管」的存储实现才实现它</b>。
 *
 * <p>将来的 OSS 实现不需要这三件事——校验签名、接收字节、读字节全是 OSS 自己干的，
 * 所以它只实现 {@link MediaStorage}，不实现本接口。届时本接口的 bean 不存在，
 * 依赖它的 MediaObjectService / MediaObjectController 会靠 {@code @ConditionalOnBean} 自动不注册。
 * 这就是把它单独成端口、而不是塞进 {@link MediaStorage} 的原因。
 */
public interface ObjectGateway {

    /**
     * 校验签名与有效期。
     *
     * @throws com.echoes.common.exception.BusinessException 签名不符抛
     *         {@code StorageErrorCode.SIGNATURE_INVALID}，过期抛 {@code StorageErrorCode.SIGNATURE_EXPIRED}
     */
    void verify(SignedObjectRequest request);

    /**
     * 接收一次直传。
     *
     * <p><b>原文件</b>边写边算 SHA-256，与对象键里内嵌的哈希不符则抛
     * {@code MediaErrorCode.CONTENT_HASH_MISMATCH} 且<b>不得留下任何文件</b>——
     * 弱网传坏的字节绝不能占住那个键，用户可能据此删掉手机上的原件。
     *
     * <p><b>封面帧不做这项校验</b>：它的键内嵌的是原文件的哈希，服务端从来不知道封面帧自己的
     * 哈希，这个校验在信息上不可能成立。访问控制不受影响——能不能写某个键，由签名说了算。
     */
    StoredObject receive(String objectKey, InputStreamSource content);

    /** 读取内容；{@code transform} 非 null 时返回派生图（按需生成并缓存）。 */
    MediaObjectContent read(String objectKey, ImageTransform transform);
}
