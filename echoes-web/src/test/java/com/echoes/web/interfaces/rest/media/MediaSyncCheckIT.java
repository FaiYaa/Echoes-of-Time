package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaConstants;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaSyncCheckIT extends MediaIntegrationTestSupport {

    private static final String UNKNOWN_HASH_A = "1".repeat(64);
    private static final String UNKNOWN_HASH_B = "2".repeat(64);

    private static String requestBody(String... hashes) {
        return "{\"hashes\":[%s]}".formatted(Arrays.stream(hashes)
                .map(hash -> "\"" + hash + "\"")
                .collect(Collectors.joining(",")));
    }

    private List<String> missingFor(String username, String... hashes) throws Exception {
        String body = mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(username))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(hashes)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.missing");
    }

    private void backup(String username, String filename, byte[] content) throws Exception {
        upload(username, filename, content, null, false);
    }

    @Test
    void 全部没备份过时应原样返回所有哈希() throws Exception {
        assertThat(missingFor(MOM, UNKNOWN_HASH_A, UNKNOWN_HASH_B))
                .containsExactly(UNKNOWN_HASH_A, UNKNOWN_HASH_B);
    }

    @Test
    void 已备份过的哈希不应出现在待传列表里() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(200, 200);
        backup(MOM, "DONE.jpg", content);

        assertThat(missingFor(MOM, sha256(content), UNKNOWN_HASH_A)).containsExactly(UNKNOWN_HASH_A);
    }

    @Test
    void 大写哈希也应能匹配上已备份的内容() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(210, 210);
        backup(MOM, "UPPER.jpg", content);

        assertThat(missingFor(MOM, sha256(content).toUpperCase())).isEmpty();
    }

    @Test
    void 别人备份过不算我备份过() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(220, 220);
        backup(MOM, "HERS.jpg", content);

        assertThat(missingFor(DAD, sha256(content))).containsExactly(sha256(content));
    }

    @Test
    void 重复提交同一个哈希应只返回一次() throws Exception {
        assertThat(missingFor(MOM, UNKNOWN_HASH_A, UNKNOWN_HASH_A)).containsExactly(UNKNOWN_HASH_A);
    }

    @Test
    void 超过单次上限应被拦下() throws Exception {
        String[] tooMany = IntStream.range(0, MediaConstants.SYNC_CHECK_MAX_HASHES + 1)
                .mapToObj("%064x"::formatted)
                .toArray(String[]::new);

        mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(tooMany)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 格式不是SHA256的哈希应被拦下() throws Exception {
        mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody("not-a-hash")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 空列表应被拦下() throws Exception {
        mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"hashes":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 未登录查缺应返回401() throws Exception {
        mockMvc.perform(post("/api/media/sync/check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(UNKNOWN_HASH_A)))
                .andExpect(status().isUnauthorized());
    }
}
