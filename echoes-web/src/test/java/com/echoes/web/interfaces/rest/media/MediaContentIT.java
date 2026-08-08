package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaContentIT extends MediaIntegrationTestSupport {

    private long uploadAndGetId(String username, String filename, String contentType, byte[] content)
            throws Exception {
        String body = mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", filename, contentType, content))
                        .header("Authorization", "Bearer " + tokenOf(username)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.item.id")).longValue();
    }

    private long uploadJpegAndGetId(String username, String filename, byte[] content) throws Exception {
        return uploadAndGetId(username, filename, "image/jpeg", content);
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

    @Test
    void 缩略图应是JPEG且明显小于原图() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(2000, 1500);
        long id = uploadJpegAndGetId(MOM, "THUMB.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).hasSizeLessThan(original.length);
    }

    @Test
    void 带上ETag再请求应返回304不重复传输() throws Exception {
        long id = uploadJpegAndGetId(MOM, "ETAG.jpg", MediaTestFixtures.jpeg(300, 300));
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
        long id = uploadJpegAndGetId(MOM, "CACHE.jpg", MediaTestFixtures.jpeg(100, 100));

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
        long id = uploadAndGetId(MOM, "NOPOSTER.mp4", "video/mp4", MediaTestFixtures.fakeVideo());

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
