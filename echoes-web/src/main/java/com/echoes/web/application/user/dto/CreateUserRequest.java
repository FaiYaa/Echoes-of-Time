package com.echoes.web.application.user.dto;

import com.echoes.common.validation.Username;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理员创建家庭成员账号。
 *
 * <p>刻意没有 role 字段：spec 只要求「管理员创建家庭成员」，让调用方指定角色等于开一个提权入口。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreateUserRequest {

    @NotBlank(message = "用户名不能为空")
    @Username
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 64, message = "密码长度需在 6-64 位之间")
    private String password;

    /** 展示用昵称，留空时回退成用户名。 */
    @Size(max = 64, message = "昵称最长 64 个字符")
    private String nickname;
}
