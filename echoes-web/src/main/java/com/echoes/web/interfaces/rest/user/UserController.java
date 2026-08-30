package com.echoes.web.interfaces.rest.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.application.user.UserService;
import com.echoes.web.application.user.dto.ChangePasswordRequest;
import com.echoes.web.application.user.dto.CreateUserRequest;
import com.echoes.web.application.user.dto.UserProfile;
import com.echoes.web.interfaces.rest.support.CurrentUserId;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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

    /** 修改自己的密码。需要旧密码，改完当前 token 仍然有效。 */
    @PatchMapping("/me/password")
    public ApiResponse<Void> changePassword(@CurrentUserId Long userId,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(userId, request);
        return ApiResponse.ok();
    }

    /** 管理员创建家庭成员账号。系统无公开注册，这是唯一的建号入口。 */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserProfile> createAccount(@Valid @RequestBody CreateUserRequest request) {
        return ApiResponse.ok(userService.createAccount(request));
    }

    /** 管理员查看已有账号，便于分发用户名/初始密码时对照。 */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<UserProfile>> listAccounts() {
        return ApiResponse.ok(userService.listAccounts());
    }
}
