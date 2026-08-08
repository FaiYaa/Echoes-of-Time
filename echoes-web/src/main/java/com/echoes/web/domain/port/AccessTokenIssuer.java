package com.echoes.web.domain.port;

import com.echoes.web.domain.model.user.AuthenticatedUser;
import com.echoes.web.domain.model.user.IssuedAccessToken;

/**
 * 签发访问令牌。
 *
 * <p>令牌格式（本工程是 HMAC 签名的 JWT）、有效期、claim 结构全是实现细节，
 * 应用层只拿到一个 {@link IssuedAccessToken} 原样回给客户端。
 */
public interface AccessTokenIssuer {

    IssuedAccessToken issue(AuthenticatedUser user);
}
