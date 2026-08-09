package com.echoes.web.interfaces.rest.media;

import com.echoes.web.application.media.MediaStorageRegistry;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对象端点 {@code PUT|GET /media/o/**} 的集成测试。
 *
 * <p>这两个端点在 {@code PUBLIC_PATHS} 里，Spring Security 完全放行，
 * <b>唯一挡住越权的就是签名校验</b>——所以本类里越权用例的分量最重。
 */
class MediaObjectIT extends MediaIntegrationTestSupport {

    private static final String DERIVED_PREFIX = "derived";

    @Autowired
    private MediaStorageRegistry mediaStorageRegistry;

    @Value("${echoes.storage.local.root}")
    private Path storageRoot;

    @Value("${echoes.storage.local.signing-secret}")
    private String signingSecret;

    // ===== 1. 上传后原样取回 =====

    @Test
    void 用签发的直传URL上传后应能取回逐字节一致的内容() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(300, 200);
        String ticket = issueTicket(MOM, content, "PUT_OK.jpg");
        String objectKey = objectKeyOf(ticket);

        putObject(uploadUrlOf(ticket), content)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        MvcResult result = mockMvc.perform(get(URI.create(downloadUrl(objectKey))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(content);
    }

    // ===== 2~5. 签名鉴权 =====

    @Test
    void 缺少sig参数应返回400() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(301, 201);
        String objectKey = objectKeyOf(issueTicket(MOM, content, "NO_SIG.jpg"));

        mockMvc.perform(get("/media/o/" + objectKey).param("expires", futureExpires() + ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 错误的签名应返回403并给出凭证无效错误码() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(302, 202);
        String objectKey = objectKeyOf(issueTicket(MOM, content, "BAD_SIG.jpg"));

        String tampered = replaceQueryParam(downloadUrl(objectKey), "sig", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");

        mockMvc.perform(get(URI.create(tampered)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    @Test
    void 签名正确但已过期应返回403并给出凭证过期错误码() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(303, 203);
        String objectKey = objectKeyOf(issueTicket(MOM, content, "EXPIRED.jpg"));

        // 用同一个过期时刻签名，否则会先撞 3003——本用例要验的是"签名对但过期"这条路径
        long expired = Instant.now().getEpochSecond() - 60;

        mockMvc.perform(get(URI.create(signedUrl(objectKey, "GET", "", expired))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3004"));
    }

    @Test
    void 下载签名拿去PUT应返回403() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(304, 204);
        String objectKey = objectKeyOf(issueTicket(MOM, content, "GET_SIG_PUT.jpg"));

        putObject(downloadUrl(objectKey), content)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    // ===== 6. 内容哈希不符 =====

    @Test
    void 上传内容与对象键内嵌哈希不符应返回400且该对象取不到() throws Exception {
        byte[] declared = MediaTestFixtures.jpeg(305, 205);
        byte[] corrupted = MediaTestFixtures.jpeg(400, 400);
        String ticket = issueTicket(MOM, declared, "CORRUPTED.jpg");
        String objectKey = objectKeyOf(ticket);

        putObject(uploadUrlOf(ticket), corrupted)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4003"));

        // 传坏的字节绝不能占住那个键：用户可能据此删掉手机上的原件
        mockMvc.perform(get(URI.create(downloadUrl(objectKey))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORAGE_3002"));
    }

    // ===== 7~8. 按需派生图 =====

    @Test
    void 带process参数应返回更小的JPEG() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(2000, 1500);
        String objectKey = uploadObject(MOM, content, "DERIVED.jpg");

        MvcResult result = mockMvc.perform(get(URI.create(thumbnailUrl(objectKey))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).hasSizeLessThan(content.length);
    }

    @Test
    void 派生图二次请求应命中缓存不再生成新文件() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(2001, 1501);
        String objectKey = uploadObject(MOM, content, "CACHED.jpg");
        String url = thumbnailUrl(objectKey);

        mockMvc.perform(get(URI.create(url))).andExpect(status().isOk());
        long afterFirst = derivedFileCount();

        mockMvc.perform(get(URI.create(url))).andExpect(status().isOk());
        long afterSecond = derivedFileCount();

        assertThat(afterFirst).isPositive();
        assertThat(afterSecond).isEqualTo(afterFirst);
    }

    // ===== 9~10. Range 与 ETag =====

    @Test
    void 带Range头应返回206与对应片段() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(600, 600);
        String objectKey = uploadObject(MOM, content, "RANGE.jpg");

        MvcResult result = mockMvc.perform(get(URI.create(downloadUrl(objectKey)))
                        .header(HttpHeaders.RANGE, "bytes=0-99"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-99/" + content.length))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray())
                .hasSize(100)
                .isEqualTo(Arrays.copyOfRange(content, 0, 100));
    }

    @Test
    void 带IfNoneMatch应返回304() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(320, 320);
        String objectKey = uploadObject(MOM, content, "ETAG.jpg");
        String url = downloadUrl(objectKey);

        String etag = mockMvc.perform(get(URI.create(url)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);

        mockMvc.perform(get(URI.create(url)).header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified());
    }

    // ===== 11. 用户隔离 =====

    @Test
    void 拿一个用户的签名去取另一个用户的对象应返回403() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(330, 330);
        String momKey = uploadObject(MOM, content, "MINE.jpg");
        String dadKey = objectKeyOf(issueTicket(DAD, content, "HERS.jpg"));

        assertThat(dadKey).isNotEqualTo(momKey);

        // 签名覆盖了 objectKey：换个键签名立刻失效，这就是无 JWT 下用户隔离的落点
        String crossUser = replacePath(downloadUrl(momKey), "/media/o/" + dadKey);

        mockMvc.perform(get(URI.create(crossUser)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    // ===== 测试脚手架 =====

    /** 申请一张上传票据，返回整个响应 JSON。 */
    private String issueTicket(String username, byte[] content, String filename) throws Exception {
        String body = """
                {"contentHash":"%s","filename":"%s","fileSize":%d,"needPoster":false}
                """.formatted(sha256(content), filename, content.length);
        return mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(username))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** 申请票据并把字节真的传上去，返回对象键。 */
    private String uploadObject(String username, byte[] content, String filename) throws Exception {
        String ticket = issueTicket(username, content, filename);
        putObject(uploadUrlOf(ticket), content).andExpect(status().isOk());
        return objectKeyOf(ticket);
    }

    private ResultActions putObject(String signedUrl, byte[] content) throws Exception {
        return mockMvc.perform(put(URI.create(signedUrl)).content(content));
    }

    private static String uploadUrlOf(String ticketBody) {
        return JsonPath.read(ticketBody, "$.data.upload.url");
    }

    private static String objectKeyOf(String ticketBody) {
        return JsonPath.read(ticketBody, "$.data.objectKey");
    }

    /** 下载 URL 由存储实现签发——比在测试里自己重算签名可靠。 */
    private String downloadUrl(String objectKey) {
        return mediaStorageRegistry.current().issueDownloadUrl(objectKey);
    }

    private String thumbnailUrl(String objectKey) {
        return mediaStorageRegistry.current().issueThumbnailUrl(objectKey, 512).orElseThrow();
    }

    private long derivedFileCount() throws IOException {
        Path derived = storageRoot.resolve(DERIVED_PREFIX);
        if (!Files.isDirectory(derived)) {
            return 0;
        }
        try (Stream<Path> paths = Files.walk(derived)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }

    private static long futureExpires() {
        return Instant.now().getEpochSecond() + 600;
    }

    /**
     * 测试自己签一个 URL。
     *
     * <p>只为构造「签名正确但已过期」——那条路径没法用存储签发的 URL 造出来。
     * 规范串与 {@code UrlSigner} 一致：{@code {method}\n{objectKey}\n{transform}\n{expires}}。
     * 算错了会撞 3003 而不是 3004，用例自带校验。
     */
    private String signedUrl(String objectKey, String method, String transform, long expires) throws Exception {
        String canonical = method + "\n" + objectKey + "\n" + transform + "\n" + expires;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        return "/media/o/" + objectKey + "?expires=" + expires + "&sig=" + signature;
    }

    private static String replaceQueryParam(String url, String name, String value) {
        return UriComponentsBuilder.fromUriString(url).replaceQueryParam(name, value).build().toUriString();
    }

    private static String replacePath(String url, String path) {
        return UriComponentsBuilder.fromUriString(url).replacePath(path).build().toUriString();
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
