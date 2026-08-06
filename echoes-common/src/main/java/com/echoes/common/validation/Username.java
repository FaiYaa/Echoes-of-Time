package com.echoes.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 用户名格式校验：4-20 位字母、数字或下划线。
 *
 * <p>按 Bean Validation 惯例，{@code null} 视为通过——必填请另外叠加 {@code @NotBlank}。
 *
 * <p>这个注解同时是"如何新增自定义校验"的范例：新建注解 + 实现 ConstraintValidator，
 * 无需任何注册动作。
 */
@Documented
@Constraint(validatedBy = UsernameValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface Username {

    String message() default "用户名只能包含字母、数字、下划线，长度 4-20";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
