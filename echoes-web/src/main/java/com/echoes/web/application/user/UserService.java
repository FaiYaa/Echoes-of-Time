package com.echoes.web.application.user;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.user.dto.CreateUserRequest;
import com.echoes.web.application.user.dto.UserProfile;
import com.echoes.web.domain.error.UserErrorCode;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.UserAccountRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public UserProfile getProfile(Long userId) {
        return userAccountRepository.findById(userId)
                .map(UserProfile::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<UserProfile> listAccounts() {
        return userAccountRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(UserProfile::from)
                .toList();
    }

    /**
     * 创建家庭成员账号。角色固定为 USER，密码只以 BCrypt 密文入库。
     *
     * <p>用户名唯一性有两道防线：这里先查一次给出友好的 USER_2002 提示，
     * 并发下由数据库唯一约束兜底（GlobalExceptionHandler 会转成 409）。
     */
    @Transactional
    public UserProfile createAccount(CreateUserRequest request) {
        if (userAccountRepository.existsByUsername(request.username())) {
            throw new BusinessException(UserErrorCode.USERNAME_ALREADY_EXISTS);
        }

        UserAccount account = new UserAccount();
        account.setUsername(request.username());
        account.setPassword(passwordEncoder.encode(request.password()));
        account.setNickname(StringUtils.hasText(request.nickname()) ? request.nickname() : request.username());
        account.setRole(UserRole.USER);
        UserAccount saved = userAccountRepository.save(account);

        log.info("已创建家庭成员账号 [{}]", saved.getUsername());
        return UserProfile.from(saved);
    }
}
