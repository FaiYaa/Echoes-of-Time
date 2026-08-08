package com.echoes.web.infrastructure.security;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.AuthErrorCode;
import com.echoes.web.domain.model.user.AuthenticatedUser;
import com.echoes.web.domain.port.CredentialAuthenticator;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/** 用 Spring Security 的 {@link AuthenticationManager} 实现凭证校验。 */
@Service
@RequiredArgsConstructor
public class SpringSecurityCredentialAuthenticator implements CredentialAuthenticator {

    private final AuthenticationManager authenticationManager;

    @Override
    public AuthenticatedUser authenticate(String username, String rawPassword) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(username, rawPassword));
        } catch (DisabledException ex) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_DISABLED);
        } catch (AuthenticationException ex) {
            // 统一返回"用户名或密码不正确"，不区分用户不存在与密码错误，避免账号枚举
            throw new BusinessException(AuthErrorCode.BAD_CREDENTIALS);
        }

        SecurityUser user = (SecurityUser) authentication.getPrincipal();
        return new AuthenticatedUser(user.getId(), user.getUsername(), user.getNickname(), user.getRole());
    }
}
