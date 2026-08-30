package com.echoes.web.interfaces.rest.user;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.UserAccountRepository;
import com.echoes.web.testsupport.DatabaseCleaner;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserPasswordIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    @BeforeEach
    void setUp() {
        databaseCleaner.clean();
        UserAccount account = new UserAccount();
        account.setUsername("family_son");
        account.setPassword(passwordEncoder.encode("initial123"));
        account.setNickname("儿子");
        account.setRole(UserRole.USER);
        userAccountRepository.save(account);
    }

    private String tokenOf(String username, String rawPassword) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, rawPassword)))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    private ResultActions changePassword(String token, String oldPassword, String newPassword) throws Exception {
        return mockMvc.perform(patch("/api/users/me/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(oldPassword, newPassword)));
    }

    @Test
    void 改密成功后新密码能登录旧密码不能() throws Exception {
        changePassword(tokenOf("family_son", "initial123"), "initial123", "brandNew456")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"family_son\",\"password\":\"brandNew456\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"family_son\",\"password\":\"initial123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 原密码不正确时返回USER_2003() throws Exception {
        changePassword(tokenOf("family_son", "initial123"), "wrongOld", "brandNew456")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("USER_2003"));
    }

    @Test
    void 新密码与原密码相同时返回USER_2004() throws Exception {
        changePassword(tokenOf("family_son", "initial123"), "initial123", "initial123")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("USER_2004"));
    }

    @Test
    void 新密码不满足长度要求时被校验拦下() throws Exception {
        changePassword(tokenOf("family_son", "initial123"), "initial123", "abc")
                .andExpect(status().isBadRequest());
    }

    @Test
    void 未登录不能改密码() throws Exception {
        mockMvc.perform(patch("/api/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"initial123\",\"newPassword\":\"brandNew456\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 改密后旧token仍然可用_本版不做单点失效() throws Exception {
        String token = tokenOf("family_son", "initial123");
        changePassword(token, "initial123", "brandNew456").andExpect(status().isOk());

        // 无状态 JWT 不做黑名单，这是本版明确的取舍（见 spec 第 9 节待明确问题 1）。
        // 把它固化成测试，避免将来有人「顺手」加了失效逻辑而没有同步改 spec。
        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
