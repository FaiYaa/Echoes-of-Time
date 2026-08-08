package com.echoes.web.media;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.MediaItemRepository;
import com.echoes.web.domain.repository.UserAccountRepository;
import com.echoes.web.support.DatabaseCleaner;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * media 集成测试的共同基类。
 *
 * <p>所有 media IT 用<b>完全相同</b>的 {@code @TestPropertySource}，这样 Spring 只会建一份
 * 应用上下文，整套 IT 跑得快很多。新增 media IT 时请一律继承本类，不要自己另写一套注解。
 *
 * <p>数据库来自 {@code src/test/resources/application-test.yml} 指向的 echoes_of_time_test，
 * 由所有 IT 共享，所以 {@link #resetData()} 每次都要把库清干净。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "echoes.storage.root=${java.io.tmpdir}/echoes-of-time-test/media")
abstract class MediaIntegrationTestSupport {

    protected static final String MOM = "family_mom";
    protected static final String DAD = "family_dad";
    protected static final String PASSWORD = "secret123";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected MediaItemRepository mediaItemRepository;

    @Autowired
    protected UserAccountRepository userAccountRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected DatabaseCleaner databaseCleaner;

    @BeforeEach
    void resetData() {
        databaseCleaner.clean();
        createUser(MOM, "妈妈");
        createUser(DAD, "爸爸");
    }

    private void createUser(String username, String nickname) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword(passwordEncoder.encode(PASSWORD));
        account.setNickname(nickname);
        account.setRole(UserRole.USER);
        userAccountRepository.save(account);
    }

    protected Long ownerId(String username) {
        return userAccountRepository.findByUsername(username).orElseThrow().getId();
    }

    protected String tokenOf(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    protected MockMultipartFile jpegPart(String name, String filename, int width, int height) {
        return new MockMultipartFile(name, filename, "image/jpeg", MediaTestFixtures.jpeg(width, height));
    }

    /** 上传一张 JPEG 并返回响应 JSON，供各用例自行断言。 */
    protected String uploadJpeg(String username, String filename, int width, int height, String capturedAt)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/media")
                .file(jpegPart("file", filename, width, height));
        request.header("Authorization", "Bearer " + tokenOf(username));
        if (capturedAt != null) {
            request.param("capturedAt", capturedAt);
        }
        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }
}
