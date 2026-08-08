package com.echoes.web.user;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.error.UserErrorCode;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserAccountRepository userAccountRepository;

    @Transactional(readOnly = true)
    public UserProfile getProfile(Long userId) {
        return userAccountRepository.findById(userId)
                .map(UserProfile::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }
}
