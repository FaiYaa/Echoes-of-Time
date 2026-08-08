package com.echoes.web.application.user;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 初始管理员账号配置。
 *
 * <p>spec 规定"管理员创建账号、无公开注册"，所以系统里必须先有一个管理员。
 *
 * @param initEnabled 是否在启动时确保管理员存在
 * @param username    管理员用户名
 * @param password    管理员初始密码，首次登录后请尽快修改
 */
@ConfigurationProperties(prefix = "echoes.admin")
public record AdminProperties(boolean initEnabled, String username, String password) {
}
