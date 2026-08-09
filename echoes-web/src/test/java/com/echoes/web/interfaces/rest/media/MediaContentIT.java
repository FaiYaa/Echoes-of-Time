package com.echoes.web.interfaces.rest.media;

import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaContentIT extends MediaIntegrationTestSupport {

    /** 走完整的三步上传流程，返回入库后的媒体 id。 */
    private long uploadAndGetId(String username, String filename, byte[] content, boolean withPoster)
            throws Exception {
        String body = upload(username, filename, content, null, withPoster);
        return ((Number) JsonPath.read(body, "$.data.item.id")).longValue();
    }

    private long uploadJpegAndGetId(String username, String filename, byte[] content) throws Exception {
        return uploadAndGetId(username, filename, content, false);
    }

    @Test
    void 取原图应拿到与上传时字节完全一致的内容() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(500, 400);
        long id = uploadJpegAndGetId(MOM, "ORIG.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(original);
    }

    @Test
    void 原图应以inline方式返回以便直接播放或显示() throws Exception {
        long id = uploadJpegAndGetId(MOM, "INLINE.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, Matchers.startsWith("inline")));
    }

    @Test
    void 带Range头应返回206与对应片段以支持视频拖拽() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(600, 600);
        long id = uploadJpegAndGetId(MOM, "RANGE.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .header(HttpHeaders.RANGE, "bytes=0-99"))
                .andExpect(status().isPartialContent())
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray())
                .hasSize(100)
                .isEqualTo(Arrays.copyOfRange(original, 0, 100));
    }

    /**
     * 缩略图端点吐出来的就是客户端上传的封面帧对象本身。
     *
     * <p>这条以前断言的是「明显小于原图」——那是老 multipart 路径在服务端生成缩略图时的性质。
     * 直传之后服务端不再生成任何图，端点只负责把 {@code posterKey} 指向的对象原样返回。
     *
     * <p>断言拿到的字节<b>等于封面帧、且不等于原文件</b>：这是「封面帧真的传上去了、
     * 而且没有被原文件顶替」的直接证据。封面帧的对象键内嵌的是原文件的哈希，
     * 一旦写入时对它强行核对键内哈希，这一条就再也传不上去。
     */
    @Test
    void 缩略图应返回客户端上传的封面帧() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(2000, 1500);
        long id = uploadAndGetId(MOM, "THUMB.jpg", content, true);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray())
                .isEqualTo(posterBytes())
                .isNotEqualTo(content);
    }

    @Test
    void 带上ETag再请求应返回304不重复传输() throws Exception {
        long id = uploadAndGetId(MOM, "ETAG.jpg", MediaTestFixtures.jpeg(300, 300), true);
        String token = tokenOf(MOM);

        String etag = mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + token)
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified());
    }

    @Test
    void 缓存策略应是private避免中间代理缓存别人的私人照片() throws Exception {
        long id = uploadAndGetId(MOM, "CACHE.jpg", MediaTestFixtures.jpeg(100, 100), true);

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, Matchers.containsString("private")));
    }

    @Test
    void 取别人的内容应返回404而不是403以免泄漏存在性() throws Exception {
        long id = uploadJpegAndGetId(MOM, "HERS.jpg", MediaTestFixtures.jpeg(100, 100));
        String dadToken = tokenOf(DAD);

        mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + dadToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + dadToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));
    }

    @Test
    void 取不存在的媒体应返回404() throws Exception {
        mockMvc.perform(get("/api/media/{id}/original", 999999)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));
    }

    @Test
    void 没有缩略图的视频取缩略图应返回明确错误码() throws Exception {
        long id = uploadAndGetId(MOM, "NOPOSTER.mp4", MediaTestFixtures.fakeVideo(), false);

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4006"));
    }

    @Test
    void 未登录取内容应返回401() throws Exception {
        long id = uploadJpegAndGetId(MOM, "ANON.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/original", id))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
}
