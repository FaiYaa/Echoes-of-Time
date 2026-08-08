package com.echoes.web.infrastructure.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** 从安全上下文里取当前登录用户。 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<String> currentUsername() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(Authentication::isAuthenticated)
                .map(Authentication::getName);
    }
}
