package com.echoes.web.domain.model.user;

import com.echoes.common.jpa.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** 用户账号。 */
@Getter
@Setter
@Entity
@Table(name = "user_account")
public class UserAccount extends BaseEntity {

    /** 登录名，全局唯一。 */
    @Column(nullable = false, unique = true, length = 64)
    private String username;

    /** BCrypt 加密后的密码，任何情况下都不得明文存储或返回。 */
    @Column(nullable = false, length = 128)
    private String password;

    /** 展示用昵称。 */
    @Column(length = 64)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private UserRole role = UserRole.USER;

    /** 停用后无法登录，但数据保留。 */
    @Column(nullable = false)
    private boolean enabled = true;
}
