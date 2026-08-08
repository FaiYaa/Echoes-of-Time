package com.echoes.web.domain.repository;

import com.echoes.web.domain.model.user.UserAccount;

import java.util.List;
import java.util.Optional;

/**
 * 用户账号仓储。
 *
 * <p>领域层只声明「需要什么」。签名里不出现 Spring Data 的 {@code Sort}——排序意图直接
 * 写进方法名（{@link #findAllOrderById()}），实现细节留给
 * {@code infrastructure.persistence.UserAccountRepositoryImpl}。
 */
public interface UserAccountRepository {

    UserAccount save(UserAccount account);

    Optional<UserAccount> findById(Long id);

    Optional<UserAccount> findByUsername(String username);

    boolean existsByUsername(String username);

    /** 按创建顺序（主键升序）列出全部账号。 */
    List<UserAccount> findAllOrderById();

    void deleteAll();
}
