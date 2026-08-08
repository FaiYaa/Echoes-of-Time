package com.echoes.common.exception;

import com.echoes.common.error.CommonErrorCode;
import com.echoes.common.error.ErrorCode;
import com.echoes.common.result.ApiResponse;

import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 全局异常拦截。
 *
 * <p>规则：业务代码只管抛异常，响应格式与状态码一律由这里决定。
 * 新增业务错误码时<b>不需要</b>改动本类——只要错误码实现了 {@link ErrorCode} 即可。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 预期内的业务失败。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        log.warn("业务异常 code={} message={}", errorCode.getCode(), ex.getMessage());
        return build(errorCode, ex.getMessage());
    }

    /** @Valid/@Validated 校验 @RequestBody 或表单对象失败。 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Map<String, String>>> handleBindException(BindException ex) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        fieldError -> Objects.requireNonNullElse(fieldError.getDefaultMessage(), "参数不合法"),
                        (first, second) -> first,
                        LinkedHashMap::new));
        log.warn("参数校验失败: {}", fieldErrors);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), fieldErrors));
    }

    /** Controller 上标注 @Validated 后，@RequestParam / @PathVariable 校验失败。 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<List<String>>> handleHandlerMethodValidation(
            HandlerMethodValidationException ex) {
        List<String> messages = ex.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(Objects::nonNull)
                .toList();
        log.warn("方法参数校验失败: {}", messages);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), messages));
    }

    /** Service 层 @Validated 校验失败。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<List<String>>> handleConstraintViolation(ConstraintViolationException ex) {
        List<String> messages = ex.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .toList();
        log.warn("约束校验失败: {}", messages);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), messages));
    }

    /** 请求体 JSON 格式错误、缺少必填查询参数、路径变量类型不匹配。 */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex) {
        log.warn("请求格式错误: {}", ex.getMessage());
        return build(CommonErrorCode.INVALID_PARAM, CommonErrorCode.INVALID_PARAM.getMessage());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.warn("请求方法不支持: {}", ex.getMessage());
        return build(CommonErrorCode.METHOD_NOT_ALLOWED, CommonErrorCode.METHOD_NOT_ALLOWED.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException ex) {
        log.warn("接口不存在: {}", ex.getResourcePath());
        return build(CommonErrorCode.NOT_FOUND, CommonErrorCode.NOT_FOUND.getMessage());
    }

    /** 唯一约束、外键约束等数据库层冲突。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("数据完整性冲突", ex);
        return build(CommonErrorCode.CONFLICT, CommonErrorCode.CONFLICT.getMessage());
    }

    /** 方法级安全（@PreAuthorize）拒绝访问。过滤器链上的拒绝由 RestAccessDeniedHandler 处理。 */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("越权访问: {}", ex.getMessage());
        return build(CommonErrorCode.FORBIDDEN, CommonErrorCode.FORBIDDEN.getMessage());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException ex) {
        log.warn("认证失败: {}", ex.getMessage());
        return build(CommonErrorCode.UNAUTHORIZED, CommonErrorCode.UNAUTHORIZED.getMessage());
    }

    /** 兜底：任何未被上面覆盖的异常。堆栈只进日志，不返回给客户端。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("未预期的系统异常", ex);
        return build(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.getMessage());
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, String message) {
        return ResponseEntity.status(errorCode.getHttpStatus()).body(ApiResponse.fail(errorCode, message));
    }
}
