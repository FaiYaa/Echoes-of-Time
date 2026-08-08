package com.echoes.web.application.auth.dto;

import com.echoes.web.application.user.dto.UserProfile;

/**
 * @param accessToken 访问令牌
 * @param tokenType   固定为 Bearer，客户端按 {@code Authorization: Bearer <token>} 携带
 * @param expiresIn   有效期（秒）
 * @param user        当前用户信息，省去客户端登录后再查一次
 */
public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserProfile user) {
}
