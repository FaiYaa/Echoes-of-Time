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
 * 所以它只实现 {@link MediaStorage}，不实现本接口。这就是把它单独成端口、
 * 而不是塞进 {@link MediaStorage} 的原因。
 *
 * <p>{@code MediaObjectService} / {@code MediaObjectController} 上的
 * {@code @ConditionalOnBean(ObjectGateway.class)} <b>不是</b>「接了 OSS 之后这个 bean 就消失、
 * 端点跟着自动不注册」的部署开关——{@code LocalMediaStorage} 是无条件注册的 bean，且<b>必须</b>
 * 继续注册（存量的 {@code storage_provider = local} 行要靠它读出来），所以本接口的实现恒在，
 * 这条注解在可预见的将来恒为真。保留它是为了表达意图、给将来某个真正不托管任何字节的部署形态
 * 留一个钩子，不要把它当成一层会生效的安全边界。
 */
public interface ObjectGateway {

    /**
     * 本实现的名字，与 {@link MediaStorage#provider()} 取同一个值。
     *
     * <p>只用于一件事：{@code MediaObjectService} 拿它去按 {@code (provider, objectKey)}
     * 查出签发时落的那张 {@code media_upload_ticket}，从中取出 {@code fileSize} 当 {@link #receive}
     * 的写入上限。之所以单独声明一次而不是让调用方把 {@link ObjectGateway} 强转成
     * {@link MediaStorage}，是因为这两个端口刻意分开（见类注释），调用方不该关心某个
     * {@code ObjectGateway} 实例是不是也实现了 {@link MediaStorage}。
     */
    String provider();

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
     *
     * <p><b>{@code maxBytes} 是另一道独立的闸</b>：签发票据时声明的大小上限，累计写入字节数一旦
     * 超过它就必须立刻中断、不留下任何文件，同样抛 {@code MediaErrorCode.CONTENT_HASH_MISMATCH}
     * ——语义上这也是"实际内容与声明不符"，不新开一个错误码。没有这道闸的话，一个只声明了
     * 几 KB 的签名 URL 能被拿去写一个任意大的文件，磁盘配额形同虚设。
     *
     * @param maxBytes 允许写入的最大字节数；调用方查不到对应票据时应传一个合理的兜底值，
     *                 不能传"无限"
     */
    StoredObject receive(String objectKey, InputStreamSource content, long maxBytes);

    /** 读取内容；{@code transform} 非 null 时返回派生图（按需生成并缓存）。 */
    MediaObjectContent read(String objectKey, ImageTransform transform);
}
