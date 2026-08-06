package com.echoes.web.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前登录用户信息。资源服务器模式下 principal 是解码后的 Jwt，subject 即用户名。 */
    @GetMapping("/me")
    public ApiResponse<UserProfile> currentUser(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(userService.getProfileByUsername(jwt.getSubject()));
    }
}
