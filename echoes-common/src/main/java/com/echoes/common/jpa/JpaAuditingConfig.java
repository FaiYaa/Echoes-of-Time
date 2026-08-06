package com.echoes.common.jpa;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/** 开启 JPA 审计，使 {@link BaseEntity} 的创建/更新时间自动填充。 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
