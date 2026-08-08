package com.echoes.web.application.auth;

import com.echoes.web.application.auth.dto.LoginRequest;
import com.echoes.web.application.auth.dto.LoginResponse;
import com.echoes.web.application.user.dto.UserProfile;
import com.echoes.web.domain.model.user.AuthenticatedUser;
import com.echoes.web.domain.model.user.IssuedAccessToken;
import com.echoes.web.domain.port.AccessTokenIssuer;
import com.echoes.web.domain.port.CredentialAuthenticator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 登录用例。
 *
 * <p>只编排两个领域端口——校验凭证、签发令牌。「用 Spring Security 校验」「令牌是 JWT」
 * 这些技术选择全在 {@code infrastructure.security} 里，换掉它们不需要动这个类。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final CredentialAuthenticator credentialAuthenticator;
    private final AccessTokenIssuer accessTokenIssuer;

    public LoginResponse login(LoginRequest request) {
        AuthenticatedUser user = credentialAuthenticator.authenticate(request.getUsername(), request.getPassword());
        IssuedAccessToken token = accessTokenIssuer.issue(user);

        return new LoginResponse(
                token.getValue(),
                token.getType(),
                token.getExpiresInSeconds(),
                new UserProfile(user.getId(), user.getUsername(), user.getNickname(), user.getRole().name()));
    }
}
