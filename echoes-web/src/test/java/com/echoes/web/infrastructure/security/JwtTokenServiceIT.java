package com.echoes.web.infrastructure.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.infrastructure.security.JwtTokenService;
import com.echoes.web.infrastructure.security.SecurityUser;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class JwtTokenServiceIT {

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void 签发的token应能被解码且携带用户id用户名与角色() {
        SecurityUser user = new SecurityUser(1L, "echoes_user", "irrelevant", "小回声", UserRole.ADMIN, true);

        String token = jwtTokenService.issueToken(user);
        Jwt decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("echoes_user");
        assertThat(decoded.getClaimAsString(SecurityConstants.ROLE_CLAIM)).isEqualTo("ROLE_ADMIN");
        // 用 getClaimAsString 而不是 getIssuer()：后者会强行把 iss 转成 java.net.URL，
        // 而 JWT 规范允许 iss 是任意 StringOrURI，本工程用的 "echoes-of-time" 并不是 URL
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("echoes-of-time");
        assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
        assertThat(((Number) decoded.getClaim(SecurityConstants.USER_ID_CLAIM)).longValue()).isEqualTo(1L);
    }
}
