package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

    /**
     * {@code thumbnailReady} 现在等价于「客户端上传过封面帧」。
     *
     * <p>JPEG 的客户端不会传封面帧（服务端解得开原图），所以这里是 false——直传之后
     * 服务端不再生成任何缩略图。Task 8 会把这个字段换成按需派生的 {@code thumbnailUrl}。
     */
    @Test
    void 列表项应带客户端布局所需的尺寸与缩略图标记且不泄漏存储细节() throws Exception {
        uploadJpeg(MOM, "SIZED.jpg", 800, 400, "2020-01-01T00:00:00Z");

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].width").value(800))
                .andExpect(jsonPath("$.data.items[0].height").value(400))
                .andExpect(jsonPath("$.data.items[0].thumbnailReady").value(false))
                .andExpect(jsonPath("$.data.items[0].contentHash").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].storageKey").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].thumbnailKey").doesNotExist());
    }

    @Test
    void 未登录取列表应返回401() throws Exception {
        mockMvc.perform(get("/api/media"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
}
