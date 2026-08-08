package com.echoes.web.domain.model.user;

/**
 * 已通过身份校验的用户。
 *
 * <p>它是「认证」这件事的领域结果，刻意不带密码、不实现 Spring Security 的
 * {@code UserDetails}——那是 {@code infrastructure.security.SecurityUser} 的活儿。
 */
public record AuthenticatedUser(Long id, String username, String nickname, UserRole role) {
}
