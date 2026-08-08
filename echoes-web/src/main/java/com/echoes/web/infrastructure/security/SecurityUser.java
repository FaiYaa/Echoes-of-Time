package com.echoes.web.infrastructure.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * Spring Security 用的用户视图。额外带上 id 与 nickname，方便登录后直接组装用户信息。
 *
 * <p>{@code UserDetails} 要求的 {@code getUsername()}/{@code getPassword()}/{@code isEnabled()}
 * 由 Lombok 依字段生成，无需手写。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SecurityUser implements UserDetails {

    private Long id;

    private String username;

    /** 不进 toString：否则一行日志就能把 BCrypt 密码哈希打出去。 */
    @ToString.Exclude
    private String password;

    private String nickname;

    private UserRole role;

    private boolean enabled;

    public static SecurityUser from(UserAccount account) {
        return new SecurityUser(account.getId(), account.getUsername(), account.getPassword(),
                account.getNickname(), account.getRole(), account.isEnabled());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.name()));
    }
}
