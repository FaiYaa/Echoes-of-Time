package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.UserAccountRepository;
import com.echoes.web.testsupport.DatabaseCleaner;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class UserAccountRepositoryIT {

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @BeforeEach
    void setUp() {
        // 测试库是共享的，每个用例先把库清干净，不依赖上一个测试类的残留
        databaseCleaner.clean();
    }

    @Test
    void 保存后应能按用户名查出并自动填充审计字段() {
        UserAccount account = new UserAccount();
        account.setUsername("echoes_user");
        account.setPassword("encoded-password");
        account.setNickname("小回声");
        account.setRole(UserRole.USER);

        UserAccount saved = userAccountRepository.save(account);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();

        assertThat(userAccountRepository.findByUsername("echoes_user"))
                .isPresent()
                .get()
                .satisfies(found -> {
                    assertThat(found.getNickname()).isEqualTo("小回声");
                    assertThat(found.getRole()).isEqualTo(UserRole.USER);
                    assertThat(found.isEnabled()).isTrue();
                });
    }

    @Test
    void 用户名不存在时existsBy应返回false() {
        assertThat(userAccountRepository.existsByUsername("not_exists")).isFalse();
    }
}
