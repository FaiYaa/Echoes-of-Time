package com.echoes.web.infrastructure.security;

import com.echoes.common.error.CommonErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/** 已登录但权限不足时返回 403 统一响应体。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        log.debug("越权访问 {} {}: {}", request.getMethod(), request.getRequestURI(),
                accessDeniedException.getMessage());
        SecurityResponseWriter.write(response, CommonErrorCode.FORBIDDEN, jsonMapper);
    }
}
