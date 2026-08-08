package com.echoes.web.domain.model.user;

/** 用户角色。系统只有管理员与普通成员两种角色（见 spec：管理员创建账号，无公开注册）。 */
public enum UserRole {

    /** 系统拥有者，可创建账号、维护系统。 */
    ADMIN,

    /** 家庭成员，只能使用自己的私人空间。 */
    USER
}
