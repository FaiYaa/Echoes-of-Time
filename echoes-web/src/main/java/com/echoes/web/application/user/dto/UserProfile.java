package com.echoes.web.application.user.dto;

import com.echoes.web.domain.model.user.UserAccount;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 对外暴露的用户信息，绝不包含密码。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserProfile {

    private Long id;

    private String username;

    private String nickname;

    private String role;

    public static UserProfile from(UserAccount account) {
        return new UserProfile(account.getId(), account.getUsername(), account.getNickname(),
                account.getRole().name());
    }
}
