package com.echoes.common.constants;

/** 认证与授权相关常量。 */
public final class SecurityConstants {

    private SecurityConstants() {
    }

    /** 登录接口路径。 */
    public static final String LOGIN_PATH = "/api/auth/login";

    /** 响应给客户端的 token 类型，客户端需按 {@code Authorization: Bearer <token>} 携带。 */
    public static final String TOKEN_TYPE = "Bearer";

    /** JWT 中存放角色的 claim 名。 */
    public static final String ROLE_CLAIM = "roles";

    /** JWT 中存放用户主键的 claim 名。业务接口靠它做用户隔离，避免每个请求都回库查一次。 */
    public static final String USER_ID_CLAIM = "uid";

    /** Spring Security 角色前缀。 */
    public static final String ROLE_PREFIX = "ROLE_";

    /**
     * 对象读写端点的路径前缀。
     *
     * <p><b>签名是这里唯一的鉴权</b>，故不走 JWT：客户端拿到的是可直连存储的 URL，
     * 换成 OSS 之后这段路径上根本没有本服务的过滤器链，JWT 无从谈起。
     */
    public static final String OBJECT_PATH_PREFIX = "/media/o/";

    /** 无需登录即可访问的路径。新增公开接口时改这里，不要去动 SecurityConfig。 */
    public static final String[] PUBLIC_PATHS = {
            LOGIN_PATH,
            "/actuator/health/**",
            OBJECT_PATH_PREFIX + "**"
    };
}
