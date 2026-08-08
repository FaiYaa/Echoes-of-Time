package com.echoes.web.infrastructure.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.domain.model.user.AuthenticatedUser;
import com.echoes.web.domain.model.user.IssuedAccessToken;
import com.echoes.web.domain.port.AccessTokenIssuer;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * 用 HMAC 签名的 JWT 实现令牌签发。
 *
 * <p>校验由 Spring Security 的资源服务器自动完成，这里只管发。
 */
@Service
@RequiredArgsConstructor
public class JwtAccessTokenIssuer implements AccessTokenIssuer {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;

    @Override
    public IssuedAccessToken issue(AuthenticatedUser user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.getIssuer())
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.getAccessTokenTtl()))
                .claim(SecurityConstants.ROLE_CLAIM, SecurityConstants.ROLE_PREFIX + user.getRole().name())
                .claim(SecurityConstants.USER_ID_CLAIM, user.getId())
                .build();

        return new IssuedAccessToken(
                jwtEncoder.encode(JwtEncoderParameters.from(claims)).getTokenValue(),
                SecurityConstants.TOKEN_TYPE,
                jwtProperties.getAccessTokenTtl().toSeconds());
    }
}
