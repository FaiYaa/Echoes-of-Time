package com.echoes.web.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.TestcontainersConfiguration;
import com.echoes.web.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JwtTokenServiceIT {

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void 签发的token应能被解码且携带用户名与角色() {
        SecurityUser user = new SecurityUser(1L, "echoes_user", "irrelevant", "小回声", UserRole.ADMIN, true);

        String token = jwtTokenService.issueToken(user);
        Jwt decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("echoes_user");
        assertThat(decoded.getClaimAsString(SecurityConstants.ROLE_CLAIM)).isEqualTo("ROLE_ADMIN");
        assertThat(decoded.getIssuer().toString()).isEqualTo("echoes-of-time");
        assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
    }
}
