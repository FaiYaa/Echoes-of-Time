package com.echoes.web.user;

import com.echoes.web.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UserAccountRepositoryIT {

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Test
    void 保存后应能按用户名查出并自动填充审计字段() {
        UserAccount account = new UserAccount();
        account.setUsername("echoes_user");
        account.setPassword("encoded-password");
        account.setNickname("小回声");
        account.setRole(UserRole.USER);

        UserAccount saved = userAccountRepository.saveAndFlush(account);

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
