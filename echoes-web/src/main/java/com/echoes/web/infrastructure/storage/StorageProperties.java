package com.echoes.web.infrastructure.storage;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/**
 * 存储配置。
 *
 * <p>各 provider 的连接信息<b>各占一段、可同时配置</b>——这是「本地与对象存储来回切换」
 * 的前提：切换只改 {@code provider} 一个开关，存量对象仍能从它原来的存储读出来。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ConfigurationProperties(prefix = "echoes.storage")
public class StorageProperties {

    /**
     * <b>存储模式开关</b>：{@code local} 用本地文件系统，{@code oss} 用对象存储 + CDN。
     * 改这一个配置并重启即全面生效——新上传写进它、下发的 URL 也从它的源出。
     *
     * <p>存量对象仍按各自行上的 {@code media_item.storage_provider} 读取，
     * 所以翻开关之后老照片照常显示，不需要先搬数据。
     *
     * <p><b>这个字段本身生产代码里没人读</b>——真正生效的开关是
     * {@code MediaStorageRegistry} 构造器上那个直接 {@code @Value("${echoes.storage.provider}")}
     * 注入的字符串（应用层不能依赖住在 infrastructure 的本类，见 ArchUnit 分层门禁）。这个字段
     * 只是留给 {@code @ConfigurationProperties} 校验配置结构、以及给人读代码时当文档用，
     * 配置项改名时两边必须一起同步，不会有编译器帮你检查。
     */
    private String provider;

    /** 上传 URL 有效期。短一些：拿到就该立刻传。 */
    private Duration uploadUrlTtl;

    /** 下载 URL 有效期。要长于用户一次浏览会话，否则翻着翻着图就裂了。 */
    private Duration downloadUrlTtl;

    private Local local = new Local();

    /** 本地文件系统存储。 */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Local {

        /** 媒体文件根目录。 */
        private Path root;

        /**
         * 下发给客户端的 URL 前缀。
         *
         * <p><b>这就是「换个源只改配置」的旋钮</b>：今天指向本服务，将来放个 CDN 在前面
         * 就指向 CDN 域名，客户端与业务代码一行不用动。
         */
        private String publicBaseUrl;

        /** URL 签名密钥，至少 32 字节，生产必须用环境变量注入。 */
        @ToString.Exclude
        private String signingSecret;
    }
}
