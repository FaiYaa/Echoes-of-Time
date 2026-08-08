package com.echoes.web.application.auth;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.auth.dto.LoginRequest;
import com.echoes.web.application.auth.dto.LoginResponse;
import com.echoes.web.application.user.dto.UserProfile;
import com.echoes.web.domain.error.AuthErrorCode;
import com.echoes.web.infrastructure.security.JwtProperties;
import com.echoes.web.infrastructure.security.JwtTokenService;
import com.echoes.web.infrastructure.security.SecurityUser;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;
    private final JwtProperties jwtProperties;

    public LoginResponse login(LoginRequest request) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (DisabledException ex) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_DISABLED);
        } catch (AuthenticationException ex) {
            // 统一返回"用户名或密码不正确"，不区分用户不存在与密码错误，避免账号枚举
            throw new BusinessException(AuthErrorCode.BAD_CREDENTIALS);
        }

        SecurityUser user = (SecurityUser) authentication.getPrincipal();
        return new LoginResponse(
                jwtTokenService.issueToken(user),
                SecurityConstants.TOKEN_TYPE,
                jwtProperties.accessTokenTtl().toSeconds(),
                new UserProfile(user.id(), user.username(), user.nickname(), user.role().name()));
    }
}
