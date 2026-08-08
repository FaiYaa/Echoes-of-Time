package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.CapturedAtSource;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaUploadIT extends MediaIntegrationTestSupport {

    @Test
    void 上传照片应入库并返回媒体信息() throws Exception {
        String body = uploadJpeg(MOM, "IMG_0001.jpg", 800, 600, "2019-05-01T08:30:00Z");

        assertThat((Boolean) JsonPath.read(body, "$.success")).isTrue();
        assertThat((String) JsonPath.read(body, "$.data.item.kind")).isEqualTo("IMAGE");
        assertThat((String) JsonPath.read(body, "$.data.item.originalFilename")).isEqualTo("IMG_0001.jpg");
        assertThat((String) JsonPath.read(body, "$.data.item.contentType")).isEqualTo("image/jpeg");
        assertThat((Integer) JsonPath.read(body, "$.data.item.width")).isEqualTo(800);
        assertThat((Integer) JsonPath.read(body, "$.data.item.height")).isEqualTo(600);
        assertThat((Boolean) JsonPath.read(body, "$.data.item.thumbnailReady")).isTrue();
        assertThat((Boolean) JsonPath.read(body, "$.data.deduplicated")).isFalse();
        assertThat(mediaItemRepository.count()).isEqualTo(1);
    }

    @Test
    void 原文件应字节级原样保存() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(400, 300);

        mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "IMG_0002.jpg", "image/jpeg", original))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk());

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getFileSize()).isEqualTo(original.length);
        // 内容寻址：存储键里的哈希就是原始字节的哈希
        assertThat(saved.getStorageKey()).contains(saved.getContentHash());
    }

    @Test
    void 客户端给的拍摄时间应被采纳以便老照片排在历史位置() throws Exception {
        uploadJpeg(MOM, "OLD.jpg", 100, 100, "2011-03-11T05:46:00Z");

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getCapturedAt()).isEqualTo(Instant.parse("2011-03-11T05:46:00Z"));
        assertThat(saved.getCapturedAtSource()).isEqualTo(CapturedAtSource.CLIENT);
    }

    @Test
    void 没有任何拍摄时间来源时应退回上传时刻() throws Exception {
        uploadJpeg(MOM, "NOMETA.jpg", 100, 100, null);

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getCapturedAtSource()).isEqualTo(CapturedAtSource.FALLBACK);
        assertThat(saved.getCapturedAt()).isCloseTo(Instant.now(), within(60, ChronoUnit.SECONDS));
    }

    @Test
    void 重复上传同一份内容应幂等且不新增记录() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(320, 240);
        String token = tokenOf(MOM);

        String first = mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "SAME.jpg", "image/jpeg", content))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deduplicated").value(false))
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "SAME_COPY.jpg", "image/jpeg", content))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deduplicated").value(true))
                .andReturn().getResponse().getContentAsString();

        assertThat((Integer) JsonPath.read(second, "$.data.item.id"))
                .isEqualTo(JsonPath.read(first, "$.data.item.id"));
        assertThat(mediaItemRepository.count()).isEqualTo(1);
    }

    @Test
    void 两个用户上传同一份内容应各自拥有一条记录() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(120, 120);

        for (String user : new String[]{MOM, DAD}) {
            mockMvc.perform(multipart("/api/media")
                            .file(new MockMultipartFile("file", "SHARED.jpg", "image/jpeg", content))
                            .header("Authorization", "Bearer " + tokenOf(user)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.deduplicated").value(false));
        }

        assertThat(mediaItemRepository.count()).isEqualTo(2);
        assertThat(mediaItemRepository.findAll()).extracting(MediaItem::getOwnerId)
                .containsExactlyInAnyOrder(ownerId(MOM), ownerId(DAD));
    }

    @Test
    void 客户端声明的哈希与实际内容不符应被拒绝且不入库() throws Exception {
        mockMvc.perform(multipart("/api/media")
                        .file(jpegPart("file", "BROKEN.jpg", 100, 100))
                        .param("contentHash", "0".repeat(64))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4003"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    @Test
    void 视频带封面帧时应能生成缩略图() throws Exception {
        mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "IMG_0003.mp4", "video/mp4",
                                MediaTestFixtures.fakeVideo()))
                        .file(new MockMultipartFile("poster", "poster.jpg", "image/jpeg",
                                MediaTestFixtures.jpeg(640, 360)))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.item.kind").value("VIDEO"))
                .andExpect(jsonPath("$.data.item.contentType").value("video/mp4"))
                .andExpect(jsonPath("$.data.item.thumbnailReady").value(true));
    }

    @Test
    void 视频没带封面帧时仍应上传成功只是没有缩略图() throws Exception {
        mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "IMG_0004.mov", "video/quicktime",
                                MediaTestFixtures.fakeVideo()))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.item.thumbnailReady").value(false));

        assertThat(mediaItemRepository.findAll().getFirst().getThumbnailKey()).isNull();
    }

    @Test
    void 不支持的文件类型应返回415() throws Exception {
        mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "notes.txt", "text/plain", "hello".getBytes()))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_4001"));
    }

    @Test
    void 空文件应返回400() throws Exception {
        mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "EMPTY.jpg", "image/jpeg", new byte[0]))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4002"));
    }

    @Test
    void 未登录上传应返回401() throws Exception {
        mockMvc.perform(multipart("/api/media").file(jpegPart("file", "ANON.jpg", 10, 10)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
}
