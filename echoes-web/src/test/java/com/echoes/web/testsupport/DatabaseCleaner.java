package com.echoes.web.testsupport;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 清空测试库。
 *
 * <p>所有 {@code *IT} 共用同一个 {@code echoes_of_time_test} 库（本工程不用 Testcontainers），
 * 所以每个 IT 都必须先把库清干净再跑，不能依赖上一个测试类留下的数据。
 *
 * <p><b>为什么集中在这一个类里</b>：表之间有外键（media_item.owner_id → user_account.id），
 * 各 IT 各自 {@code deleteAll()} 时很容易漏掉删除顺序，出现"删父表被子表外键挡住"的报错，
 * 而且每加一张新表就要去改一遍所有 IT。用一条 {@code TRUNCATE ... CASCADE} 一次搞定，
 * 顺序问题不存在，新增表只需在这里加一个名字。
 *
 * <p>{@code RESTART IDENTITY} 顺便把自增主键归零，让测试之间的 id 可预期。
 */
@Component
@RequiredArgsConstructor
public class DatabaseCleaner {

    /** 按需扩充：新增业务表时把表名加进来即可，顺序无关（CASCADE 会处理外键）。 */
    private static final String TRUNCATE_ALL =
            "TRUNCATE TABLE media_item, media_upload_ticket, user_account RESTART IDENTITY CASCADE";

    private final EntityManager entityManager;

    @Transactional
    public void clean() {
        entityManager.createNativeQuery(TRUNCATE_ALL).executeUpdate();
    }
}
