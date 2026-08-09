package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaUploadTicketIT extends MediaIntegrationTestSupport {

    @Autowired
    private MediaUploadTicketRepository mediaUploadTicketRepository;

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private static String requestBody(String contentHash, String filename, long fileSize, boolean needPoster) {
        return """
                {"contentHash":"%s","filename":"%s","fileSize":%d,"needPoster":%b}
                """.formatted(contentHash, filename, fileSize, needPoster);
    }

    private MvcResult issueTicket(String username, String contentHash, String filename, long fileSize,
                                  boolean needPoster) throws Exception {
        return mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(username))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(contentHash, filename, fileSize, needPoster)))
                .andExpect(status().isOk())
                .andReturn();
    }

    @Test
    void 新内容申请上传票据应签发直传URL并落一条待提交票据() throws Exception {
        String hash = sha256(MediaTestFixtures.jpeg(200, 200));
        Long ownerId = ownerId(MOM);

        MvcResult result = issueTicket(MOM, hash, "IMG_0001.jpg", 25020, false);
        String body = result.getResponse().getContentAsString();

        assertThat(JsonPath.<Boolean>read(body, "$.data.alreadyExists")).isFalse();
        String url = JsonPath.read(body, "$.data.upload.url");
        assertThat(url).contains("/media/o/").contains("expires=").contains("sig=");
        assertThat((String) JsonPath.read(body, "$.data.upload.method")).isEqualTo("PUT");
        String objectKey = JsonPath.read(body, "$.data.objectKey");
        assertThat(objectKey).startsWith("originals/" + ownerId + "/");

        MediaUploadTicket ticket = mediaUploadTicketRepository
                .findByStorageProviderAndObjectKey("local", objectKey)
                .orElseThrow();
        assertThat(ticket.getStatus()).isEqualTo(UploadTicketStatus.PENDING);
        assertThat(ticket.getPurpose()).isEqualTo(ObjectPurpose.ORIGINAL);
        assertThat(ticket.getOwnerId()).isEqualTo(ownerId);
    }

    @Test
    void needPoster为true时应额外下发封面帧上传URL并落两条票据() throws Exception {
        String hash = sha256(MediaTestFixtures.jpeg(210, 210));

        MvcResult result = issueTicket(MOM, hash, "VIDEO.mov", 900000, true);
        String body = result.getResponse().getContentAsString();

        String posterObjectKey = JsonPath.read(body, "$.data.posterUpload.objectKey");
        assertThat(posterObjectKey).startsWith("posters/");
        assertThat(mediaUploadTicketRepository.count()).isEqualTo(2);
    }

    @Test
    void needPoster为false时响应不应出现posterUpload字段() throws Exception {
        String hash = sha256(MediaTestFixtures.jpeg(211, 211));

        MvcResult result = issueTicket(MOM, hash, "IMG_0002.jpg", 1000, false);
        String body = result.getResponse().getContentAsString();

        assertThat(body).doesNotContain("posterUpload");
    }

    @Test
    void 已备份过的内容申请票据应直接返回已有的项且不签发URL不写票据() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(220, 220);
        String uploadBody = uploadJpeg(MOM, "ALREADY.jpg", 220, 220, null);
        Number itemId = JsonPath.read(uploadBody, "$.data.item.id");
        String hash = sha256(content);

        MvcResult result = issueTicket(MOM, hash, "ALREADY_AGAIN.jpg", content.length, false);
        String body = result.getResponse().getContentAsString();

        assertThat(JsonPath.<Boolean>read(body, "$.data.alreadyExists")).isTrue();
        Number returnedId = JsonPath.read(body, "$.data.item.id");
        assertThat(returnedId.longValue()).isEqualTo(itemId.longValue());
        assertThat(body).doesNotContain("\"upload\"");
        assertThat(mediaUploadTicketRepository.count()).isEqualTo(0);
    }

    @Test
    void 重复申请同一内容的票据只更新不新增行() throws Exception {
        String hash = sha256(MediaTestFixtures.jpeg(230, 230));

        issueTicket(MOM, hash, "RETRY.jpg", 1000, false);
        issueTicket(MOM, hash, "RETRY.jpg", 1000, false);

        assertThat(mediaUploadTicketRepository.count()).isEqualTo(1);
    }

    @Test
    void 不支持的扩展名应返回415() throws Exception {
        mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("a".repeat(64), "notes.txt", 100, false)))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_4001"));
    }

    @Test
    void 哈希格式非法应返回400() throws Exception {
        mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("not-a-hash", "IMG_0003.jpg", 100, false)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void fileSize为零或负数应返回400() throws Exception {
        mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("a".repeat(64), "IMG_0004.jpg", 0, false)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));

        mockMvc.perform(post("/api/media/uploads")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("a".repeat(64), "IMG_0005.jpg", -1, false)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 未登录申请票据应返回401() throws Exception {
        mockMvc.perform(post("/api/media/uploads")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("a".repeat(64), "IMG_0006.jpg", 100, false)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    @Test
    void 两个用户申请同一份内容拿到的objectKey不同() throws Exception {
        String hash = sha256(MediaTestFixtures.jpeg(240, 240));

        MvcResult momResult = issueTicket(MOM, hash, "SHARED.jpg", 1000, false);
        MvcResult dadResult = issueTicket(DAD, hash, "SHARED.jpg", 1000, false);

        String momKey = JsonPath.read(momResult.getResponse().getContentAsString(), "$.data.objectKey");
        String dadKey = JsonPath.read(dadResult.getResponse().getContentAsString(), "$.data.objectKey");

        assertThat(momKey).isNotEqualTo(dadKey);
        assertThat(momKey).contains("/" + ownerId(MOM) + "/");
        assertThat(dadKey).contains("/" + ownerId(DAD) + "/");
    }
}
