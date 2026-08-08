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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserAdminIT {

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
        save("family_admin", "admin123456", "管理员", UserRole.ADMIN);
        save("family_son", "secret123", "儿子", UserRole.USER);
    }

    private void save(String username, String rawPassword, String nickname, UserRole role) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword(passwordEncoder.encode(rawPassword));
        account.setNickname(nickname);
        account.setRole(role);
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

    @Test
    void 管理员能创建家庭成员账号且新账号能立刻登录() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123","nickname":"妈妈"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.username").value("family_mom"))
                .andExpect(jsonPath("$.data.nickname").value("妈妈"))
                .andExpect(jsonPath("$.data.role").value("USER"));

        assertThat(tokenOf("family_mom", "secret123")).isNotBlank();
    }

    @Test
    void 创建时不返回也不存储明文密码() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_dad","password":"secret123","nickname":"爸爸"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("secret123");
        assertThat(userAccountRepository.findByUsername("family_dad").orElseThrow().getPassword())
                .isNotEqualTo("secret123");
    }

    @Test
    void 不填昵称时应回退成用户名() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_sis","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("family_sis"));
    }

    @Test
    void 用户名重复应返回409与业务错误码() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_son","password":"secret123","nickname":"重名"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_2002"));
    }

    @Test
    void 用户名或密码不合规应在进业务前被拦下() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ab","password":"123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"))
                .andExpect(jsonPath("$.data.username").isNotEmpty())
                .andExpect(jsonPath("$.data.password").isNotEmpty());
    }

    @Test
    void 普通用户创建账号应被拒绝() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_son", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_hack","password":"secret123"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_0403"));

        assertThat(userAccountRepository.existsByUsername("family_hack")).isFalse();
    }

    @Test
    void 未登录创建账号应返回401() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_anon","password":"secret123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    @Test
    void 管理员能列出全部账号而普通用户不能() throws Exception {
        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_son", "secret123")))
                .andExpect(status().isForbidden());
    }
}
