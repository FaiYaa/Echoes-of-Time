package com.echoes.web.infrastructure.security;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** JWT 配置。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ConfigurationProperties(prefix = "echoes.security.jwt")
public class JwtProperties {

    /** HMAC-SHA256 签名密钥，<b>至少 32 字节</b>，生产环境务必用环境变量注入。 */
    @ToString.Exclude
    private String secret;

    /** 签发者标识。 */
    private String issuer;

    /** token 有效期。 */
    private Duration accessTokenTtl;
}
