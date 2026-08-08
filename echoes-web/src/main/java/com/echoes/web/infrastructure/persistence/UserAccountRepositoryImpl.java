package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.repository.UserAccountRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 把领域仓储接口适配到 Spring Data。 */
@Repository
@RequiredArgsConstructor
class UserAccountRepositoryImpl implements UserAccountRepository {

    private static final Sort BY_ID_ASC = Sort.by(Sort.Direction.ASC, "id");

    private final UserAccountJpaRepository jpaRepository;

    @Override
    public UserAccount save(UserAccount account) {
        return jpaRepository.save(account);
    }

    @Override
    public Optional<UserAccount> findById(Long id) {
        return jpaRepository.findById(id);
    }

    @Override
    public Optional<UserAccount> findByUsername(String username) {
        return jpaRepository.findByUsername(username);
    }

    @Override
    public boolean existsByUsername(String username) {
        return jpaRepository.existsByUsername(username);
    }

    @Override
    public List<UserAccount> findAllOrderById() {
        return jpaRepository.findAll(BY_ID_ASC);
    }

    @Override
    public void deleteAll() {
        jpaRepository.deleteAll();
    }
}
