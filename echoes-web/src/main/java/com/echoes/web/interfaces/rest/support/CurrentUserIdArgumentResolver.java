package com.echoes.web.interfaces.rest.support;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.common.error.CommonErrorCode;
import com.echoes.common.exception.BusinessException;
import com.echoes.web.interfaces.rest.support.CurrentUserId;

import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 把 JWT 里的 uid claim 解析成 Controller 方法参数。
 *
 * <p>做成参数注解而不是静态工具方法，是为了让 Controller 的签名<b>显式</b>写着它依赖
 * 当前登录用户——读代码和写测试都不用去猜。
 */
@Component
public class CurrentUserIdArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUserId.class)
                && Long.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        // 数字 claim 解码回来可能是 Long 也可能是 Integer，按 Number 取最稳
        if (!(jwt.getClaim(SecurityConstants.USER_ID_CLAIM) instanceof Number userId)) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED, "登录凭证缺少用户标识，请重新登录");
        }
        return userId.longValue();
    }
}
