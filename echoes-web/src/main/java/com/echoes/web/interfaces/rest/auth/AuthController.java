package com.echoes.web.interfaces.rest.auth;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.application.auth.AuthService;
import com.echoes.web.application.auth.dto.LoginRequest;
import com.echoes.web.application.auth.dto.LoginResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    /**
     * 退出登录。
     *
     * <p>本工程用无状态 JWT：token 不落库、服务端不保存会话，所以真正的"退出"是
     * <b>客户端丢弃本地 token</b>，服务端这里除了要求"必须已登录"之外不做任何事。
     *
     * <p>保留这个接口是为了给客户端一个明确契约——将来若引入 token 吊销名单，
     * 只需在这里补实现，客户端不用改。注意它<b>不能</b>加进 PUBLIC_PATHS。
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        return ApiResponse.ok();
    }
}
