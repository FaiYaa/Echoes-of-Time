package com.echoes.web.infrastructure.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/** Spring Security 用的用户视图。额外带上 id 与 nickname，方便登录后直接组装用户信息。 */
public record SecurityUser(Long id, String username, String password, String nickname, UserRole role, boolean enabled)
        implements UserDetails {

    public static SecurityUser from(UserAccount account) {
        return new SecurityUser(account.getId(), account.getUsername(), account.getPassword(),
                account.getNickname(), account.getRole(), account.isEnabled());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.name()));
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
