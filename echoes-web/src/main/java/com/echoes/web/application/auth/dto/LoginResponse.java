package com.echoes.web.application.auth.dto;

import com.echoes.web.application.user.dto.UserProfile;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 登录结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {

    /** 访问令牌。 */
    private String accessToken;

    /** 令牌类型，客户端按 {@code Authorization: Bearer <token>} 携带。 */
    private String tokenType;

    /** 有效期秒数。 */
    private long expiresIn;

    /** 登录者本人的信息，省去客户端再调一次 /api/users/me。 */
    private UserProfile user;
}
