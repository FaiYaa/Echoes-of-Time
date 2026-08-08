package com.echoes.web.infrastructure.security;

import com.echoes.common.error.CommonErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/** 未携带 token 或 token 无效/过期时返回 401 统一响应体，而不是 Spring 默认的空响应。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final JsonMapper jsonMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        log.debug("未认证访问 {} {}: {}", request.getMethod(), request.getRequestURI(), authException.getMessage());
        SecurityResponseWriter.write(response, CommonErrorCode.UNAUTHORIZED, jsonMapper);
    }
}
