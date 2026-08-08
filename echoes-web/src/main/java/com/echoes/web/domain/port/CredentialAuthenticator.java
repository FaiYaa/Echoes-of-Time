package com.echoes.web.domain.port;

import com.echoes.web.domain.model.user.AuthenticatedUser;

/**
 * 校验用户名与密码。
 *
 * <p>把「怎么校验」（Spring Security 的 AuthenticationManager、BCrypt…）挡在领域之外，
 * 应用层只关心「校验通过了、这是谁」。
 *
 * <p>实现必须<b>不区分「用户不存在」与「密码错误」</b>，一律抛
 * {@code AuthErrorCode.BAD_CREDENTIALS}，避免账号枚举；账号被停用时抛
 * {@code AuthErrorCode.ACCOUNT_DISABLED}。
 */
public interface CredentialAuthenticator {

    AuthenticatedUser authenticate(String username, String rawPassword);
}
