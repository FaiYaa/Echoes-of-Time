package com.echoes.web.application.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 修改自己的密码。
 *
 * <p>要求旧密码而不是只凭 token 就改：token 有效期 30 天，手机丢了但还没被发现的窗口里，
 * 拿到手机的人不应该能顺手把账号密码改掉、把真正的主人锁在外面。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChangePasswordRequest {

    @NotBlank(message = "原密码不能为空")
    private String oldPassword;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 64, message = "密码长度需在 6-64 位之间")
    private String newPassword;
}
