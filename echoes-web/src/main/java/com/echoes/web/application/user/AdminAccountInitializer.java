package com.echoes.web.application.user;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.UserAccountRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 启动时确保存在一个管理员账号，避免全新部署后无人能登录。已存在则跳过。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "echoes.admin", name = "init-enabled", havingValue = "true")
public class AdminAccountInitializer implements ApplicationRunner {

    private final AdminProperties adminProperties;
    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userAccountRepository.existsByUsername(adminProperties.getUsername())) {
            log.info("管理员账号 [{}] 已存在，跳过初始化", adminProperties.getUsername());
            return;
        }

        UserAccount admin = new UserAccount();
        admin.setUsername(adminProperties.getUsername());
        admin.setPassword(passwordEncoder.encode(adminProperties.getPassword()));
        admin.setNickname("管理员");
        admin.setRole(UserRole.ADMIN);
        userAccountRepository.save(admin);

        log.warn("已创建初始管理员账号 [{}]，请尽快修改初始密码", adminProperties.getUsername());
    }
}
