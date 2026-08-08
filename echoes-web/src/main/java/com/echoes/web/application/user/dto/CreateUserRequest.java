package com.echoes.web.application.user.dto;

import com.echoes.common.validation.Username;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 管理员创建家庭成员账号。
 *
 * <p>刻意没有 role 字段：spec 只要求"管理员创建家庭成员"，让调用方指定角色等于开一个提权入口。
 *
 * @param nickname 展示用昵称，留空时回退成用户名
 */
public record CreateUserRequest(

        @NotBlank(message = "用户名不能为空")
        @Username
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需在 6-64 位之间")
        String password,

        @Size(max = 64, message = "昵称最长 64 个字符")
        String nickname) {
}
