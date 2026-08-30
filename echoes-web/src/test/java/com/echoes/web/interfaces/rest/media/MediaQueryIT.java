package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaQueryIT extends MediaIntegrationTestSupport {

    /**
     * 本工程全局配置了 {@code spring.jackson.default-property-inclusion: non_null}，
     * 所以到底时 {@code nextCursor} 是<b>整个字段不出现</b>而不是 null。
     * 客户端读它必须容忍缺失——这里用 DEFAULT_PATH_LEAF_TO_NULL 模拟真实客户端的读法。
     */
    private static final Configuration LENIENT_JSON = Configuration.defaultConfiguration()
            .addOptions(Option.DEFAULT_PATH_LEAF_TO_NULL);

    /** 与 {@code MediaItemViewAssembler.THUMBNAIL_EDGE} 一致（那个常量是私有的）。 */
    private static final int THUMBNAIL_EDGE = 512;

    private String nextCursor(String body) {
        return JsonPath.using(LENIENT_JSON).parse(body).read("$.data.nextCursor", String.class);
    }

    private String list(String username, String cursor, Integer size) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/media")
                .header("Authorization", "Bearer " + tokenOf(username));
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        if (size != null) {
            request.param("size", size.toString());
        }
        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private List<String> filenames(String body) {
        return JsonPath.read(body, "$.data.items[*].originalFilename");
    }

    /** 读第一项的某个字符串字段；字段缺失时返回 null，模拟真实客户端的读法。 */
    private String firstItemField(String body, String field) {
        return JsonPath.using(LENIENT_JSON).parse(body).read("$.data.items[0]." + field, String.class);
    }

    /** 取某个用户那一行的对象键。用于构造"拿别人的键"这类越权用例。 */
    private String storageKeyOf(String username) {
        return mediaItemRepository.findAll().stream()
                .filter(item -> item.getOwnerId().equals(ownerId(username)))
                .map(MediaItem::getStorageKey)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void 网格应按拍摄时间从新到旧排列() throws Exception {
        uploadJpeg(MOM, "OLD_2011.jpg", 10, 10, "2011-03-11T05:46:00Z");
        uploadJpeg(MOM, "NEW_2026.jpg", 11, 11, "2026-01-01T00:00:00Z");
        uploadJpeg(MOM, "MID_2019.jpg", 12, 12, "2019-05-01T08:30:00Z");

        assertThat(filenames(list(MOM, null, null)))
                .containsExactly("NEW_2026.jpg", "MID_2019.jpg", "OLD_2011.jpg");
    }

    @Test
    void 后补传的老照片应排进历史位置而不是堆在最前() throws Exception {
        uploadJpeg(MOM, "A_2020.jpg", 10, 10, "2020-01-01T00:00:00Z");
        uploadJpeg(MOM, "B_2024.jpg", 11, 11, "2024-01-01T00:00:00Z");
        // 最后才补传的老照片
        uploadJpeg(MOM, "C_2008.jpg", 12, 12, "2008-08-08T20:08:00Z");

        assertThat(filenames(list(MOM, null, null)))
                .containsExactly("B_2024.jpg", "A_2020.jpg", "C_2008.jpg");
    }

    @Test
    void 只能看到自己的内容() throws Exception {
        uploadJpeg(MOM, "MOM_1.jpg", 10, 10, "2020-01-01T00:00:00Z");
        uploadJpeg(DAD, "DAD_1.jpg", 11, 11, "2021-01-01T00:00:00Z");

        assertThat(filenames(list(MOM, null, null))).containsExactly("MOM_1.jpg");
        assertThat(filenames(list(DAD, null, null))).containsExactly("DAD_1.jpg");
    }

    @Test
    void 没有内容时应返回空列表与空游标() throws Exception {
        String body = list(MOM, null, null);

        assertThat(filenames(body)).isEmpty();
        assertThat((Boolean) JsonPath.read(body, "$.data.hasMore")).isFalse();
        assertThat(nextCursor(body)).isNull();
    }

    @Test
    void 用游标翻完全部页应不重不漏() throws Exception {
        for (int i = 0; i < 7; i++) {
            uploadJpeg(MOM, "P%d.jpg".formatted(i), 10 + i, 10 + i, "20%02d-01-01T00:00:00Z".formatted(10 + i));
        }

        List<String> collected = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            String body = list(MOM, cursor, 3);
            collected.addAll(filenames(body));
            cursor = nextCursor(body);
            if (cursor == null) {
                break;
            }
        }

        assertThat(collected).hasSize(7).doesNotHaveDuplicates()
                .containsExactly("P6.jpg", "P5.jpg", "P4.jpg", "P3.jpg", "P2.jpg", "P1.jpg", "P0.jpg");
    }

    @Test
    void 最后一页的游标应为空表示到底了() throws Exception {
        uploadJpeg(MOM, "ONLY.jpg", 10, 10, "2020-01-01T00:00:00Z");

        String body = list(MOM, null, 10);

        assertThat((Boolean) JsonPath.read(body, "$.data.hasMore")).isFalse();
        assertThat(nextCursor(body)).isNull();
    }

    @Test
    void 还有下一页时应给出游标() throws Exception {
        uploadJpeg(MOM, "N1.jpg", 10, 10, "2020-01-01T00:00:00Z");
        uploadJpeg(MOM, "N2.jpg", 11, 11, "2021-01-01T00:00:00Z");

        String body = list(MOM, null, 1);

        assertThat((Boolean) JsonPath.read(body, "$.data.hasMore")).isTrue();
        assertThat(nextCursor(body)).isNotBlank();
    }

    @Test
    void 每页条数应被收敛到允许范围内() throws Exception {
        for (int i = 0; i < 3; i++) {
            uploadJpeg(MOM, "S%d.jpg".formatted(i), 10 + i, 10 + i, "202%d-01-01T00:00:00Z".formatted(i));
        }

        // 超过上限：截到 MAX_PAGE_SIZE，不报错
        assertThat(filenames(list(MOM, null, 9999))).hasSize(3);
        // 非正数：用默认值，不报错
        assertThat(filenames(list(MOM, null, 0))).hasSize(3);
    }

    @Test
    void 非法游标应返回明确的业务错误() throws Exception {
        mockMvc.perform(get("/api/media")
                        .param("cursor", "not-a-cursor!!")
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4004"));
    }

    @Test
    void 列表项应带客户端布局所需的尺寸且不泄漏存储细节() throws Exception {
        uploadJpeg(MOM, "SIZED.jpg", 800, 400, "2020-01-01T00:00:00Z");

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].width").value(800))
                .andExpect(jsonPath("$.data.items[0].height").value(400))
                .andExpect(jsonPath("$.data.items[0].contentHash").isNotEmpty())
                // 字节存在哪是服务端内部的事，客户端只认 URL
                .andExpect(jsonPath("$.data.items[0].storageKey").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].posterKey").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].storageProvider").doesNotExist());
    }

    // ===== 下发的 URL =====

    /**
     * 「客户端从此只认 URL」的直接证据。
     *
     * <p>断言的关键在于<b>请求上不带任何 Authorization 头</b>：URL 自带签名鉴权，
     * 换成 OSS/CDN 之后客户端也是这样直连存储的，那时它连本服务的 JWT 都递不过去。
     */
    @Test
    void 列表项的originalUrl应不带任何认证头就能取回原图字节() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(300, 200);
        upload(MOM, "DIRECT.jpg", content, "2020-01-01T00:00:00Z", false);

        String originalUrl = firstItemField(list(MOM, null, null), "originalUrl");
        assertThat(originalUrl).isNotBlank();

        byte[] fetched = mockMvc.perform(get(URI.create(originalUrl)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(fetched).isEqualTo(content);
    }

    /** JPEG 服务端解得开，缩略图由存储按需派生，不需要客户端上传封面帧。 */
    @Test
    void JPEG项的thumbnailUrl应能取到比原图小的图() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(2000, 1500);
        upload(MOM, "BIG.jpg", content, "2020-01-01T00:00:00Z", false);

        String thumbnailUrl = firstItemField(list(MOM, null, null), "thumbnailUrl");
        assertThat(thumbnailUrl).isNotBlank();

        byte[] thumbnail = mockMvc.perform(get(URI.create(thumbnailUrl)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(thumbnail).hasSizeLessThan(content.length);
    }

    /**
     * 解不开的原文件又没有封面帧 → 该字段<b>整个不出现</b>（{@code non_null} 配置）。
     *
     * <p>断言写成 {@code doesNotContain} 而不是读出来判 null：客户端拿到的就是这份 JSON 文本，
     * 字段缺失是它必须容忍的形态。
     */
    @Test
    void 没有封面帧的视频项不应出现thumbnailUrl字段() throws Exception {
        upload(MOM, "NOPOSTER.mp4", MediaTestFixtures.fakeVideo(), "2020-01-01T00:00:00Z", false);

        String body = list(MOM, null, null);

        assertThat(body).contains("originalUrl").doesNotContain("thumbnailUrl");
    }

    /**
     * 视频的缩略图只能来自客户端上传的封面帧。
     *
     * <p>断言 URL 里带的是<b>封面帧的对象键</b>：原文件是一段解不开的 mp4，
     * 若回退没生效就根本不会有这个字段；而拿回来的是一张能解开的真图，
     * 它只可能是从封面帧派生出来的。
     *
     * <p><b>为什么不像 {@code MediaContentIT} 那样断言字节等于 {@link #posterBytes()}</b>：
     * 那个端点把 {@code posterKey} 指向的对象<b>原样</b>吐出来，这里的 {@code thumbnailUrl}
     * 却是带 {@code process=resize,512} 的派生图 URL，对象端点会按 512 长边重新编码一份。
     * 实测封面帧 1067 字节 / 64×48，取回 8777 字节 / 512×384——字节必然不同，
     * 断言相等是不可能成立的。改为断言<b>画面来自封面帧</b>：见下面的宽高比与长边。
     */
    @Test
    void 有封面帧的视频项thumbnailUrl应指向封面帧() throws Exception {
        byte[] video = MediaTestFixtures.fakeVideo();
        upload(MOM, "CLIP.mp4", video, "2020-01-01T00:00:00Z", true);
        String posterKey = mediaItemRepository.findAll().getFirst().getPosterKey();
        assertThat(posterKey).isNotBlank();

        String thumbnailUrl = firstItemField(list(MOM, null, null), "thumbnailUrl");
        assertThat(thumbnailUrl).contains(posterKey);

        byte[] fetched = fetchImage(thumbnailUrl);

        // 原文件是解不开的 mp4，能解出一张图就说明这份字节来自封面帧
        assertThat(fetched).isNotEqualTo(video);
        assertSameShapeAsPoster(fetched);
        // 派生图是重新编码的，与上传的封面帧不可能逐字节相同（原因见方法 javadoc）
        assertThat(fetched).isNotEqualTo(posterBytes());
    }

    /**
     * 回退取的是<b>封面帧</b>那个键，不是原文件那个键。
     *
     * <p>上一条用的是 mp4，原文件根本解不开，所以"派生图长得像封面帧"是白给的——
     * 换成解得开的原文件才能真正分辨。这里原文件是一张 <b>4:1</b> 的宽图但扩展名是
     * {@code .heic}（存储对 heic 不签发缩略图 URL，于是走回退），封面帧则是 <b>4:3</b>。
     * 回退若错用了 {@code getStorageKey()}，派生图会变成 512×128，本条立刻红。
     */
    @Test
    void 缩略图回退取的是封面帧那个键而不是原文件那个键() throws Exception {
        byte[] wideOriginal = MediaTestFixtures.jpeg(1200, 300);
        upload(MOM, "WIDE.heic", wideOriginal, "2020-01-01T00:00:00Z", true);

        String thumbnailUrl = firstItemField(list(MOM, null, null), "thumbnailUrl");
        assertThat(thumbnailUrl).contains(mediaItemRepository.findAll().getFirst().getPosterKey());

        byte[] fetched = fetchImage(thumbnailUrl);

        assertSameShapeAsPoster(fetched);
        // 4:1 的原图若被当成缩略图源，长边收敛到 512 之后是 512×128
        assertThat(decode(fetched).getHeight()).isNotEqualTo(128);
    }

    /** GET 一个签名 URL 并取回字节。不带任何认证头——签名自带鉴权。 */
    private byte[] fetchImage(String url) throws Exception {
        return mockMvc.perform(get(URI.create(url)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn().getResponse().getContentAsByteArray();
    }

    private BufferedImage decode(byte[] image) throws Exception {
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image));
        assertThat(decoded).as("响应体应当是一张能解开的图").isNotNull();
        return decoded;
    }

    /**
     * 断言这张派生图的画面来自 {@link #posterBytes()}：宽高比与封面帧一致，长边收敛到 512。
     *
     * <p>宽高比从 {@code posterBytes()} 现算而不是写死 4:3——夹具改尺寸时断言跟着走。
     */
    private void assertSameShapeAsPoster(byte[] thumbnail) throws Exception {
        BufferedImage actual = decode(thumbnail);
        BufferedImage poster = decode(posterBytes());

        assertThat((double) actual.getWidth() / actual.getHeight())
                .as("派生图应保持封面帧的宽高比")
                .isCloseTo((double) poster.getWidth() / poster.getHeight(), within(0.01));
        assertThat(Math.max(actual.getWidth(), actual.getHeight()))
                .as("派生图的长边应收敛到 THUMBNAIL_EDGE")
                .isEqualTo(THUMBNAIL_EDGE);
    }

    /**
     * URL 自带的签名覆盖了对象键，所以它只对签发时的那一个对象有效。
     *
     * <p>这是「没有 JWT 也不会串号」的落点：把妈妈那条 URL 的路径换成爸爸的对象键，
     * 签名立刻对不上。
     */
    @Test
    void 一个用户的URL不能用来取另一个用户的对象() throws Exception {
        uploadJpeg(MOM, "MINE.jpg", 120, 120, "2020-01-01T00:00:00Z");
        uploadJpeg(DAD, "HERS.jpg", 121, 121, "2021-01-01T00:00:00Z");

        String momUrl = firstItemField(list(MOM, null, null), "originalUrl");
        String dadKey = storageKeyOf(DAD);
        assertThat(momUrl).doesNotContain(dadKey);

        String crossUser = UriComponentsBuilder.fromUriString(momUrl)
                .replacePath("/media/o/" + dadKey)
                .build().toUriString();

        mockMvc.perform(get(URI.create(crossUser)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORAGE_3003"));
    }

    /** 老字段已被 URL 取代，不能还留在响应里让客户端继续依赖。 */
    @Test
    void 响应里不应再出现thumbnailReady字段() throws Exception {
        uploadJpeg(MOM, "NO_FLAG.jpg", 130, 130, "2020-01-01T00:00:00Z");

        assertThat(list(MOM, null, null)).doesNotContain("thumbnailReady");
    }

    @Test
    void 未登录取列表应返回401() throws Exception {
        mockMvc.perform(get("/api/media"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    // ===== 按类型筛选与统计 =====

    /** 造一张图和一段视频，供筛选与统计用例共用。 */
    private void uploadOneImageAndOneVideo() throws Exception {
        uploadJpeg(MOM, "PHOTO.jpg", 100, 100, "2020-01-01T00:00:00Z");
        upload(MOM, "CLIP.mp4", MediaTestFixtures.fakeVideo(), "2021-01-01T00:00:00Z", true);
    }

    @Test
    void 按类型筛选只返回视频() throws Exception {
        uploadOneImageAndOneVideo();

        mockMvc.perform(get("/api/media")
                        .param("kind", "VIDEO")
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].kind").value(everyItem(is("VIDEO"))))
                .andExpect(jsonPath("$.data.items.length()").value(1));
    }

    @Test
    void 不传kind时返回全部() throws Exception {
        uploadOneImageAndOneVideo();

        mockMvc.perform(get("/api/media")
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(greaterThan(1)));
    }

    @Test
    void kind取值非法时返回400() throws Exception {
        mockMvc.perform(get("/api/media")
                        .param("kind", "AUDIO")
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 统计接口分别给出总数图片数视频数() throws Exception {
        uploadOneImageAndOneVideo();

        mockMvc.perform(get("/api/media/stats")
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.imageCount").value(1))
                .andExpect(jsonPath("$.data.videoCount").value(1));
    }

    @Test
    void 统计只算自己的内容() throws Exception {
        uploadOneImageAndOneVideo();

        // 另一个用户的统计必须是 0，用户隔离在统计接口上同样成立
        mockMvc.perform(get("/api/media/stats")
                        .header("Authorization", "Bearer " + tokenOf(DAD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void 未登录取统计应返回401() throws Exception {
        mockMvc.perform(get("/api/media/stats"))
                .andExpect(status().isUnauthorized());
    }
}
