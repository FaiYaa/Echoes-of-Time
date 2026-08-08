package com.echoes.web.interfaces.rest.support;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注入当前登录用户的主键。
 *
 * <p>用法：{@code public ApiResponse<X> foo(@CurrentUserId Long ownerId) { ... }}
 *
 * <p>只能用在 {@code Long} 类型的参数上。值来自 JWT 的 {@code uid} claim，不查库。
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUserId {
}
