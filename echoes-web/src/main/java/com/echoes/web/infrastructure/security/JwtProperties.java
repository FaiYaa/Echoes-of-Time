package com.echoes.web.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * JWT 配置。
 *
 * @param secret         HMAC-SHA256 签名密钥，<b>至少 32 字节</b>，生产环境务必用环境变量注入
 * @param issuer         签发者标识
 * @param accessTokenTtl token 有效期
 */
@ConfigurationProperties(prefix = "echoes.security.jwt")
public record JwtProperties(String secret, String issuer, Duration accessTokenTtl) {
}
