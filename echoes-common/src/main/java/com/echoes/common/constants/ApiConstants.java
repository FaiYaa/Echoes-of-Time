package com.echoes.common.constants;

/** 接口层通用常量。 */
public final class ApiConstants {

    private ApiConstants() {
    }

    /** 成功响应固定使用的业务码。 */
    public static final String SUCCESS_CODE = "OK";

    /** 成功响应固定使用的提示语。 */
    public static final String SUCCESS_MESSAGE = "success";

    /** 所有业务接口的统一前缀。 */
    public static final String API_PREFIX = "/api";

    /** 分页查询默认每页条数。 */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** 分页查询允许的最大每页条数，防止一次性拉爆内存。 */
    public static final int MAX_PAGE_SIZE = 100;
}
