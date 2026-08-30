package com.echoes.web.application.user;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.application.user.dto.ChangePasswordRequest;
import com.echoes.web.application.user.dto.CreateUserRequest;
import com.echoes.web.application.user.dto.UserProfile;
import com.echoes.web.domain.error.UserErrorCode;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.UserAccountRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
        return userAccountRepository.findAllOrderById().stream()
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
        if (userAccountRepository.existsByUsername(request.getUsername())) {
            throw new BusinessException(UserErrorCode.USERNAME_ALREADY_EXISTS);
        }

        UserAccount account = new UserAccount();
        account.setUsername(request.getUsername());
        account.setPassword(passwordEncoder.encode(request.getPassword()));
        account.setNickname(StringUtils.hasText(request.getNickname()) ? request.getNickname() : request.getUsername());
        account.setRole(UserRole.USER);
        UserAccount saved = userAccountRepository.save(account);

        log.info("已创建家庭成员账号 [{}]", saved.getUsername());
        return UserProfile.from(saved);
    }

    /**
     * 修改自己的密码。
     *
     * <p>不做 token 失效：后端签的是无状态 JWT，要让旧 token 立刻失效就得引入黑名单存储，
     * 那是本版明确不做的（见 spec 第 9 节）。客户端改密后继续用原 token，其他设备也照旧。
     */
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        UserAccount account = userAccountRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));

        if (!passwordEncoder.matches(request.getOldPassword(), account.getPassword())) {
            throw new BusinessException(UserErrorCode.PASSWORD_INCORRECT);
        }
        if (passwordEncoder.matches(request.getNewPassword(), account.getPassword())) {
            throw new BusinessException(UserErrorCode.NEW_PASSWORD_SAME_AS_OLD);
        }

        account.setPassword(passwordEncoder.encode(request.getNewPassword()));
        userAccountRepository.save(account);

        log.info("用户 [{}] 修改了密码", account.getUsername());
    }
}
