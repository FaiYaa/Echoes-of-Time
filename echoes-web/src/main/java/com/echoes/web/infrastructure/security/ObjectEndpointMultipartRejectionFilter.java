package com.echoes.web.infrastructure.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.domain.error.StorageErrorCode;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * 对象端点上的 multipart 请求一律拒收。
 *
 * <p><b>这是一道防未认证磁盘写满的闸，不是洁癖。</b>
 *
 * <p>{@code /media/o/**} 在 {@link SecurityConstants#PUBLIC_PATHS} 里，Spring Security 完全放行。
 * 而 {@code MediaObjectController} 的方法签名上有 {@code @RequestParam long expires} /
 * {@code @RequestParam String sig}，Spring MVC 绑定这两个参数时会调
 * {@code HttpServletRequest.getParameterValues(...)}。当 {@code Content-Type} 是
 * {@code multipart/*} 时，这个调用会经
 * {@code StandardMultipartHttpServletRequest.getMultipartParameters() → initializeMultipart()
 * → request.getParts()} 让容器把<b>整个请求体解析并落盘</b>——而这一切发生在
 * {@code MediaObjectService} 里那句 {@code objectGateway.verify()} <b>之前</b>。
 *
 * <p>于是「未登录 + 签名随便填 + 一个几 GB 的 multipart body」就能让服务端先把几 GB 写进
 * 临时目录再回 403，并发若干条即可写满磁盘。
 *
 * <p><b>{@code spring.servlet.multipart.resolve-lazily=true} 挡不住这条路径</b>：
 * 它只推迟了 {@code StandardMultipartHttpServletRequest} 构造函数里的那次解析，
 * 而参数绑定会把推迟的解析重新触发出来。而且<b>签名从不覆盖 {@code Content-Type}</b>
 * （规范串是 {@code {method}\n{objectKey}\n{transform}\n{expires}}），攻击者连 {@code sig}
 * 都不用改，只要把 {@code Content-Type} 换成 {@code multipart/form-data} 就能触发。
 *
 * <p>本过滤器跑在 {@code DispatcherServlet} 之前，因而早于 {@code checkMultipart}
 * <b>和</b>参数绑定。{@code request.getContentType()} 只是读一个 header，本身不触发任何解析。
 *
 * <p>这么做没有误伤：这两个端点的合法客户端永远是裸字节 PUT / GET，
 * 不存在正当的 multipart 请求。拒绝时用与其它非法请求相同的 {@code STORAGE_3003}，
 * 不给攻击者可区分的信号。
 *
 * <p>注意<b>只作用于 {@code /media/o/**}</b>：那是 {@link SecurityConstants#PUBLIC_PATHS} 里
 * 唯一一个未认证请求就能命中处理器方法的路径，因此也是唯一需要在参数绑定前挡 multipart 的地方——
 * 其余接口都在 Spring Security 的过滤器链后面，没带 JWT 的请求根本走不到 body 解析这一步。
 * {@code POST /api/media} 现在是 JSON 接口，全工程已经没有正当的 multipart 请求了。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class ObjectEndpointMultipartRejectionFilter extends OncePerRequestFilter {

    private static final String MULTIPART_PREFIX = "multipart/";

    private final JsonMapper jsonMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (StringUtils.startsWithIgnoreCase(request.getContentType(), MULTIPART_PREFIX)) {
            log.warn("拒绝对象端点上的 multipart 请求: {} {}", request.getMethod(), request.getRequestURI());
            SecurityResponseWriter.write(response, StorageErrorCode.SIGNATURE_INVALID, jsonMapper);
            return;
        }
        filterChain.doFilter(request, response);
    }

    /** 只管对象端点。路径要减掉 context path，否则部署到非根路径时这道闸会整个失效。 */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith(SecurityConstants.OBJECT_PATH_PREFIX);
    }
}
