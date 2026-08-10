package com.echoes.web.testsupport;

import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.MediaItemRepository;
import com.echoes.web.domain.repository.UserAccountRepository;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URI;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
@TestPropertySource(properties = "echoes.storage.local.root=${java.io.tmpdir}/echoes-of-time-test/media")
public abstract class MediaIntegrationTestSupport {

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

    /**
     * IT 里统一用它当封面帧：一张<b>与任何原文件都不同</b>的小图。
     *
     * <p>字节不同这件事是有分量的——封面帧的对象键内嵌的是<b>原文件</b>的哈希，
     * 所以「封面帧能不能传上去」等价于「写入时有没有对封面帧强行核对键内哈希」。
     */
    protected static byte[] posterBytes() {
        return MediaTestFixtures.jpeg(64, 48);
    }

    /** 内容的 SHA-256（小写十六进制），三步流程里到处要用。 */
    protected static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    // ===== 三步上传流程的三块积木 =====

    /** 第一步：申请上传票据，返回整个响应 JSON。 */
    protected String issueUploadTicket(String token, String filename, byte[] content, boolean needPoster)
            throws Exception {
        String body = """
                {"contentHash":"%s","filename":"%s","fileSize":%d,"needPoster":%b}
                """.formatted(sha256(content), filename, content.length, needPoster);
        return mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** 第二步：把字节 PUT 到签名 URL 上。URL 自带鉴权，不需要 JWT。 */
    protected ResultActions putObject(String signedUrl, byte[] content) throws Exception {
        return mockMvc.perform(put(URI.create(signedUrl)).content(content));
    }

    /** 第三步：提交入库。不加断言，负向用例可以直接接着断错误码。 */
    protected ResultActions commitMedia(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/media")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    /** 提交入库的请求体；值为 null 的字段整个不出现，模拟客户端不传该字段。 */
    protected String commitJson(String objectKey, String contentHash, String filename,
                                String capturedAt, String posterObjectKey) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("objectKey", objectKey);
        fields.put("contentHash", contentHash);
        fields.put("filename", filename);
        fields.put("capturedAt", capturedAt);
        fields.put("posterObjectKey", posterObjectKey);

        StringJoiner json = new StringJoiner(",", "{", "}");
        fields.forEach((name, value) -> {
            if (value != null) {
                json.add("\"%s\":\"%s\"".formatted(name, value));
            }
        });
        return json.toString();
    }

    // ===== 三步串起来 =====

    /**
     * 走完整的三步流程上传一份内容。
     *
     * <p><b>返回的 JSON 有两种形状，调用方要留意</b>：
     * <ul>
     *   <li>正常路径 → <b>提交接口</b>的响应 {@code {deduplicated, item}}</li>
     *   <li>申请票据时就命中去重 → 直接返回<b>票据接口</b>的响应 {@code {alreadyExists, item}}，
     *       既不 PUT 也不提交（真实客户端此时连传都不用传）。两种形状里 {@code item} 都在。</li>
     * </ul>
     *
     * @param withPoster 是否额外上传封面帧。传的是 {@link #posterBytes()}——一张与任何原文件
     *                   都不同的小图，断言时可以直接拿它比对，证明读回来的确实是封面帧
     */
    protected String upload(String username, String filename, byte[] content, String capturedAt,
                            boolean withPoster) throws Exception {
        String token = tokenOf(username);
        String ticket = issueUploadTicket(token, filename, content, withPoster);

        // 去重命中：真实客户端连传都不用传，直接跳过——票据响应里没有 upload，取不出对象键
        if (JsonPath.<Boolean>read(ticket, "$.data.alreadyExists")) {
            return ticket;
        }

        String objectKey = JsonPath.read(ticket, "$.data.upload.objectKey");
        putObject(JsonPath.read(ticket, "$.data.upload.url"), content).andExpect(status().isOk());
        String posterObjectKey = null;
        if (withPoster) {
            posterObjectKey = JsonPath.read(ticket, "$.data.posterUpload.objectKey");
            putObject(JsonPath.read(ticket, "$.data.posterUpload.url"), posterBytes())
                    .andExpect(status().isOk());
        }

        return commitMedia(token, commitJson(objectKey, sha256(content), filename, capturedAt, posterObjectKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** 上传一张 JPEG 并返回响应 JSON，供各用例自行断言。 */
    protected String uploadJpeg(String username, String filename, int width, int height, String capturedAt)
            throws Exception {
        return upload(username, filename, MediaTestFixtures.jpeg(width, height), capturedAt, false);
    }
}
