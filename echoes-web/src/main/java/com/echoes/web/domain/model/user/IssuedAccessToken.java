package com.echoes.web.domain.model.user;

/**
 * 已签发的访问令牌。
 *
 * @param value            令牌本身
 * @param type             令牌类型，客户端按 {@code Authorization: <type> <value>} 携带
 * @param expiresInSeconds 有效期秒数
 */
public record IssuedAccessToken(String value, String type, long expiresInSeconds) {
}
