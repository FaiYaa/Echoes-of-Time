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

    /** 无需登录即可访问的路径。新增公开接口时改这里，不要去动 SecurityConfig。 */
    public static final String[] PUBLIC_PATHS = {
            LOGIN_PATH,
            "/actuator/health/**"
    };
}
