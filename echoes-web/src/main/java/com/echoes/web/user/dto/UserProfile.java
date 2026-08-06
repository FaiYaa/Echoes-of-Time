package com.echoes.web.user.dto;

import com.echoes.web.user.UserAccount;

/** 对外暴露的用户信息，绝不包含密码。 */
public record UserProfile(Long id, String username, String nickname, String role) {

    public static UserProfile from(UserAccount account) {
        return new UserProfile(account.getId(), account.getUsername(), account.getNickname(),
                account.getRole().name());
    }
}
