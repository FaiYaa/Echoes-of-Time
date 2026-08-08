package com.echoes.web.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.security.CurrentUserId;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前登录用户信息。 */
    @GetMapping("/me")
    public ApiResponse<UserProfile> currentUser(@CurrentUserId Long userId) {
        return ApiResponse.ok(userService.getProfile(userId));
    }
}
