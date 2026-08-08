package com.echoes.web.domain.model.user;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 已签发的访问令牌。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IssuedAccessToken {

    /** 令牌本身。 */
    private String value;

    /** 令牌类型，客户端按 {@code Authorization: <type> <value>} 携带。 */
    private String type;

    /** 有效期秒数。 */
    private long expiresInSeconds;
}
