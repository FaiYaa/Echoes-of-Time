package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.user.UserAccount;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Spring Data 生成的用户账号仓储。
 *
 * <p>包级私有：外界只能通过 {@code domain.repository.UserAccountRepository} 访问。
 */
interface UserAccountJpaRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByUsername(String username);

    boolean existsByUsername(String username);
}
