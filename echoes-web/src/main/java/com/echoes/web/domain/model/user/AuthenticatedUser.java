package com.echoes.web.domain.model.user;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已通过身份校验的用户。
 *
 * <p>它是「认证」这件事的领域结果，刻意不带密码、不实现 Spring Security 的
 * {@code UserDetails}——那是 {@code infrastructure.security.SecurityUser} 的活儿。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthenticatedUser {

    private Long id;

    private String username;

    private String nickname;

    private UserRole role;
}
