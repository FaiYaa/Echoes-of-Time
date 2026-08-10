package com.echoes.web.interfaces.rest.media;

import com.echoes.web.application.media.MediaStorageRegistry;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.hamcrest.Matchers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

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
    private static final int THUMBNAIL_MAX_EDGE = 512;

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

    /**
     * 派生图二次请求必须真的命中缓存。
     *
     * <p><b>不能用「derived/ 下文件数不增」当观察量</b>：派生键是确定的，重新生成写的是
     * 同一个路径，数文件永远数不出差别——缓存彻底失效时那条断言依然会绿。
     *
     * <p>这里改成往缓存文件里塞一个哨兵、并把 mtime 打到一个远古时刻：只要第二次请求
     * 重新生成过，这两样都会被覆盖。响应体等于哨兵字节，是「这一份是从缓存文件读出来的」
     * 的直接证据。
     *
     * <p>开头先删掉派生文件：测试存储根目录跨构建从不清理，而 {@code DatabaseCleaner} 的
     * {@code RESTART IDENTITY} 让 ownerId 恒为 1、{@code MediaTestFixtures.jpeg} 又是确定性的，
     * 派生键因此跨轮次完全相同。不删的话，从第二轮构建起第一次请求就已经是缓存命中了。
     */
    @Test
    void 派生图二次请求应命中缓存不再重新生成() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(2001, 1501);
        String objectKey = uploadObject(MOM, content, "CACHED.jpg");
        String url = thumbnailUrl(objectKey);

        Path derived = derivedFile(objectKey, THUMBNAIL_MAX_EDGE);
        Files.deleteIfExists(derived);

        mockMvc.perform(get(URI.create(url))).andExpect(status().isOk());
        assertThat(derived).exists();

        byte[] sentinel = MediaTestFixtures.jpeg(8, 8);
        Files.write(derived, sentinel);
        FileTime stamp = FileTime.from(Instant.parse("2001-01-01T00:00:00Z"));
        Files.setLastModifiedTime(derived, stamp);

        MvcResult second = mockMvc.perform(get(URI.create(url)))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(Files.getLastModifiedTime(derived)).isEqualTo(stamp);
        assertThat(second.getResponse().getContentAsByteArray()).isEqualTo(sentinel);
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

    // ===== transform 必须与验签用的是同一个值 =====

    /**
     * 「verify 与 read 用同一个 transform 引用」这条不变式的守护。
     *
     * <p>下载签名签的是 {@code transform=null}，追加一个<b>合法</b>的 process 会让规范串对不上。
     * 将来谁把 {@code read} 那行改成重新解析 process，这条会立刻红。
     */
    @Test
    void 给下载签名追加合法的process参数应返回403() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(340, 340);
        String objectKey = uploadObject(MOM, content, "APPEND_PROCESS.jpg");

        String tampered = appendQueryParam(downloadUrl(objectKey), "process", "resize,512");

        mockMvc.perform(get(URI.create(tampered)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    /**
     * 同一条不变式的另一半：不合法的 process 被 {@code ofQuery} 塌缩成 null，
     * 于是与下载签名（transform=null）一致，返回原图。
     *
     * <p>把这个塌缩钉成契约——它之所以无害，全靠 verify 与 read 用的是同一个 null。
     */
    @Test
    void 给下载签名带不合法的process应返回原图() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(341, 341);
        String objectKey = uploadObject(MOM, content, "GARBAGE_PROCESS.jpg");

        String url = appendQueryParam(downloadUrl(objectKey), "process", "garbage");

        MvcResult result = mockMvc.perform(get(URI.create(url)))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(content);
    }

    // ===== 篡改 expires =====

    @Test
    void 把expires改远以延长有效期应返回403() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(350, 350);
        String objectKey = uploadObject(MOM, content, "EXTEND.jpg");

        // 签名覆盖 expires：把 6 小时改成 10 年而不动 sig，规范串立刻对不上
        long tenYearsLater = Instant.now().getEpochSecond() + 10L * 365 * 24 * 3600;
        String tampered = replaceQueryParam(downloadUrl(objectKey), "expires", String.valueOf(tenYearsLater));

        mockMvc.perform(get(URI.create(tampered)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    // ===== 裸路径 =====

    /** {@code PathPattern} 的 {@code /**} 匹配零段，所以裸路径也会落到 handler，不能让它抛 500。 */
    @Test
    void 不带对象键的裸路径应返回403而不是500() throws Exception {
        mockMvc.perform(get("/media/o")
                        .param("expires", String.valueOf(futureExpires()))
                        .param("sig", "AAAA"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    // ===== multipart 拒收 =====

    /**
     * 对象端点上的 multipart 请求必须在参数绑定之前就被拒掉。
     *
     * <p>否则 {@code @RequestParam} 绑定会触发容器解析整个 body 并落盘——发生在验签之前，
     * 构成未认证的磁盘写满攻击。签名不覆盖 {@code Content-Type}，所以攻击者连 sig 都不用改。
     */
    @Test
    void 对象端点上的multipart请求应被拒收() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(360, 360);
        String objectKey = objectKeyOf(issueTicket(MOM, content, "MULTIPART.jpg"));

        mockMvc.perform(put(URI.create(downloadUrl(objectKey)))
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content(content))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    /** 连签名完全正确的直传也一样拒——这道闸在验签之前，不看签名。 */
    @Test
    void 合法上传URL加multipart内容类型同样应被拒收() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(361, 361);
        String ticket = issueTicket(MOM, content, "MULTIPART_VALID_SIG.jpg");

        mockMvc.perform(put(URI.create(uploadUrlOf(ticket)))
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content(content))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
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

    // ===== 12. 声明大小上限 =====

    /**
     * 申请票据时声明的 {@code fileSize} 是写入的硬上限，不是一个只在校验层走个过场的数字。
     *
     * <p>字节数一旦超过它就必须当场中断——不能指望"反正最后还要核对内容哈希"来兜底，
     * 那样的话一个只声明了几 KB 的签名 URL 就能被拿去写任意大的文件。
     */
    @Test
    void PUT字节数超过申请时声明的fileSize应返回400且不落盘() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(370, 370);
        String body = """
                {"contentHash":"%s","filename":"OVER_LIMIT.jpg","fileSize":%d,"needPoster":false}
                """.formatted(sha256(content), content.length - 1);
        String ticket = mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String objectKey = objectKeyOf(ticket);

        putObject(uploadUrlOf(ticket), content)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4003"));

        // 中断的写入不能留下任何文件：这个键之后还是"没传过"
        mockMvc.perform(get(URI.create(downloadUrl(objectKey))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORAGE_3002"));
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

    private static String uploadUrlOf(String ticketBody) {
        return JsonPath.read(ticketBody, "$.data.upload.url");
    }

    private static String objectKeyOf(String ticketBody) {
        return JsonPath.read(ticketBody, "$.data.upload.objectKey");
    }

    /** 下载 URL 由存储实现签发——比在测试里自己重算签名可靠。 */
    private String downloadUrl(String objectKey) {
        return mediaStorageRegistry.current().issueDownloadUrl(objectKey);
    }

    private String thumbnailUrl(String objectKey) {
        return mediaStorageRegistry.current().issueThumbnailUrl(objectKey, THUMBNAIL_MAX_EDGE).orElseThrow();
    }

    /** 派生图的缓存位置，与 {@code StorageKeys.derived} 的规则一致（那个类是包级私有的）。 */
    private Path derivedFile(String objectKey, int maxEdge) {
        return storageRoot.resolve(DERIVED_PREFIX)
                .resolve(String.valueOf(maxEdge))
                .resolve(objectKey.replace('/', '_') + ".jpg");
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

    private static String appendQueryParam(String url, String name, String value) {
        return UriComponentsBuilder.fromUriString(url).queryParam(name, value).build().toUriString();
    }

    private static String replacePath(String url, String path) {
        return UriComponentsBuilder.fromUriString(url).replacePath(path).build().toUriString();
    }

    /**
     * 这两条从被删除的 MediaContentIT 迁来——它测的是老的 JWT 流式端点，端点没了但这两个响应头的
     * 语义仍然要守：inline 让 img/video 能直接渲染（attachment 会变成下载）；
     * private 防止 CDN 或中间代理把别人的私人照片缓存下来。
     */
    @Test
    void 取内容应以inline返回且缓存必须是private() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(300, 200);
        String objectKey = uploadObject(MOM, content, "INLINE.jpg");

        mockMvc.perform(get(URI.create(downloadUrl(objectKey))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, Matchers.startsWith("inline")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, Matchers.containsString("private")));
    }
}
