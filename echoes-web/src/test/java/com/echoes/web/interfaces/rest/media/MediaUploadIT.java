package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.CapturedAtSource;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 提交入库 {@code POST /api/media} 的集成测试。
 *
 * <p>字节不经过本服务，所以这里的重头戏是<b>提交时的两道校验</b>：对象键必须属于当前用户
 * （否则能把别人的照片挂到自己名下），以及对象必须真的躺在存储里且内容哈希相符
 * （否则库里会出现指向空气、或指向坏字节的记录）。
 */
class MediaUploadIT extends MediaIntegrationTestSupport {

    private static final String LOCAL_PROVIDER = "local";

    @Autowired
    private MediaUploadTicketRepository mediaUploadTicketRepository;

    /** 申请票据并把字节 PUT 上去，返回对象键——提交用例的公共前置。 */
    private String uploadObject(String token, String filename, byte[] content) throws Exception {
        String ticket = issueUploadTicket(token, filename, content, false);
        putObject(JsonPath.read(ticket, "$.data.upload.url"), content).andExpect(status().isOk());
        return JsonPath.read(ticket, "$.data.upload.objectKey");
    }

    // ===== 1. 完整走通三步 =====

    @Test
    void 申请票据后PUT字节再提交应入库并返回媒体信息() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(800, 600);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "IMG_0001.jpg", content);

        String body = commitMedia(token,
                commitJson(objectKey, sha256(content), "IMG_0001.jpg", "2019-05-01T08:30:00Z", null))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat((Boolean) JsonPath.read(body, "$.success")).isTrue();
        assertThat((String) JsonPath.read(body, "$.data.item.kind")).isEqualTo("IMAGE");
        assertThat((String) JsonPath.read(body, "$.data.item.originalFilename")).isEqualTo("IMG_0001.jpg");
        assertThat((String) JsonPath.read(body, "$.data.item.contentType")).isEqualTo("image/jpeg");
        assertThat((Integer) JsonPath.read(body, "$.data.item.width")).isEqualTo(800);
        assertThat((Integer) JsonPath.read(body, "$.data.item.height")).isEqualTo(600);
        assertThat((Boolean) JsonPath.read(body, "$.data.deduplicated")).isFalse();
        assertThat(mediaItemRepository.count()).isEqualTo(1);
    }

    /**
     * 提交的响应里就带着能直接访问的 URL。
     *
     * <p>客户端传完一张就要立刻在网格里显示它，如果这条响应不下发 URL，它只能再拉一次列表。
     * 重复提交（去重命中）走的是另一条分支，同样必须下发——它们都得经由 assembler。
     */
    @Test
    void 提交响应应下发可直接访问的URL() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(801, 601);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "URL.jpg", content);
        String json = commitJson(objectKey, sha256(content), "URL.jpg", null, null);

        for (boolean deduplicated : new boolean[]{false, true}) {
            String body = commitMedia(token, json)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.deduplicated").value(deduplicated))
                    .andReturn().getResponse().getContentAsString();

            String originalUrl = JsonPath.read(body, "$.data.item.originalUrl");
            byte[] fetched = mockMvc.perform(get(URI.create(originalUrl)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            assertThat(fetched).isEqualTo(content);
        }
    }

    /** 文件大小以存储里实测的为准：客户端从头到尾没机会声明它。 */
    @Test
    void 入库的文件大小应等于存储里对象的真实大小() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(400, 300);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "IMG_0002.jpg", content);

        commitMedia(token, commitJson(objectKey, sha256(content), "IMG_0002.jpg", null, null))
                .andExpect(status().isOk());

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getFileSize()).isEqualTo(content.length);
        assertThat(saved.getStorageKey()).isEqualTo(objectKey);
        // 内容寻址：存储键里的哈希就是原始字节的哈希
        assertThat(saved.getStorageKey()).contains(saved.getContentHash());
    }

    // ===== 2. 幂等 =====

    @Test
    void 重复提交同一对象应幂等且不新增记录() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(320, 240);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "SAME.jpg", content);
        String json = commitJson(objectKey, sha256(content), "SAME.jpg", null, null);

        String first = commitMedia(token, json)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deduplicated").value(false))
                .andReturn().getResponse().getContentAsString();

        String second = commitMedia(token, json)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deduplicated").value(true))
                .andReturn().getResponse().getContentAsString();

        assertThat((Integer) JsonPath.read(second, "$.data.item.id"))
                .isEqualTo(JsonPath.read(first, "$.data.item.id"));
        assertThat(mediaItemRepository.count()).isEqualTo(1);
    }

    @Test
    void 两个用户提交同一份内容应各自拥有一条记录() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(120, 120);

        for (String user : new String[]{MOM, DAD}) {
            String token = tokenOf(user);
            String objectKey = uploadObject(token, "SHARED.jpg", content);
            commitMedia(token, commitJson(objectKey, sha256(content), "SHARED.jpg", null, null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.deduplicated").value(false));
        }

        assertThat(mediaItemRepository.count()).isEqualTo(2);
        assertThat(mediaItemRepository.findAll()).extracting(MediaItem::getOwnerId)
                .containsExactlyInAnyOrder(ownerId(MOM), ownerId(DAD));
    }

    // ===== 3. 对象还没传上来 =====

    @Test
    void 没有PUT字节就提交应返回409且不入库() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(150, 150);
        String token = tokenOf(MOM);
        // 只申请票据，不 PUT
        String ticket = issueUploadTicket(token, "NOT_UPLOADED.jpg", content, false);
        String objectKey = JsonPath.read(ticket, "$.data.upload.objectKey");

        commitMedia(token, commitJson(objectKey, sha256(content), "NOT_UPLOADED.jpg", null, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STORAGE_3005"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    // ===== 4. 对象键归属 =====

    @Test
    void 提交别人的对象键应返回403且不入库() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(160, 160);
        // 爸爸自己老老实实传完了，妈妈拿他的对象键来提交
        String dadObjectKey = uploadObject(tokenOf(DAD), "HIS.jpg", content);

        commitMedia(tokenOf(MOM), commitJson(dadObjectKey, sha256(content), "HIS.jpg", null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEDIA_4007"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    @Test
    void 提交别人的封面帧对象键同样应返回403() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(161, 161);
        String momToken = tokenOf(MOM);
        String objectKey = uploadObject(momToken, "MINE.jpg", content);
        String dadPosterKey = "posters/%d/ab/cd/%s.jpg".formatted(ownerId(DAD), sha256(content));

        commitMedia(momToken, commitJson(objectKey, sha256(content), "MINE.jpg", null, dadPosterKey))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEDIA_4007"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    // ===== 5. 内容哈希不符 =====

    @Test
    void 声明的哈希与对象实际内容不符应返回400且不入库() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(170, 170);
        byte[] other = MediaTestFixtures.jpeg(171, 171);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "BROKEN.jpg", content);

        // 键指向已上传的对象，声明的却是另一份内容的哈希
        commitMedia(token, commitJson(objectKey, sha256(other), "BROKEN.jpg", null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEDIA_4003"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    // ===== 6~7. 落库的存储信息与票据状态 =====

    @Test
    void 落库行应记下写入时用的存储provider() throws Exception {
        uploadJpeg(MOM, "PROVIDER.jpg", 180, 180, null);

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getStorageProvider()).isEqualTo(LOCAL_PROVIDER);
        assertThat(saved.getPosterProvider()).isNull();
    }

    @Test
    void 带封面帧提交应把两个对象键与provider都落库() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(190, 190);
        upload(MOM, "WITH_POSTER.mov", content, null, true);

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getPosterKey()).startsWith("posters/" + ownerId(MOM) + "/");
        assertThat(saved.getPosterProvider()).isEqualTo(LOCAL_PROVIDER);
    }

    /** 归属对不代表东西在：封面帧键指向的对象没传上来，同样不能落库。 */
    @Test
    void 封面帧键没有对应对象时提交应返回409且不入库() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(191, 191);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "GHOST_POSTER.jpg", content);
        String ghostPosterKey = "posters/%d/ab/cd/%s.jpg".formatted(ownerId(MOM), sha256(content));

        commitMedia(token, commitJson(objectKey, sha256(content), "GHOST_POSTER.jpg", null, ghostPosterKey))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STORAGE_3005"));

        assertThat(mediaItemRepository.count()).isZero();
    }

    @Test
    void 提交后对应的票据应变成已提交() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(200, 200);
        String token = tokenOf(MOM);
        String objectKey = uploadObject(token, "TICKET.jpg", content);

        assertThat(mediaUploadTicketRepository.findByStorageProviderAndObjectKey(LOCAL_PROVIDER, objectKey)
                .orElseThrow().getStatus()).isEqualTo(UploadTicketStatus.PENDING);

        commitMedia(token, commitJson(objectKey, sha256(content), "TICKET.jpg", null, null))
                .andExpect(status().isOk());

        assertThat(mediaUploadTicketRepository.findByStorageProviderAndObjectKey(LOCAL_PROVIDER, objectKey)
                .orElseThrow().getStatus()).isEqualTo(UploadTicketStatus.COMMITTED);
        // 置状态是更新不是插入
        assertThat(mediaUploadTicketRepository.count()).isEqualTo(1);
    }

    @Test
    void 带封面帧提交应把两张票据都置为已提交() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(201, 201);
        upload(MOM, "TWO_TICKETS.mov", content, null, true);

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(mediaUploadTicketRepository
                .findByStorageProviderAndObjectKey(LOCAL_PROVIDER, saved.getStorageKey())
                .orElseThrow().getStatus()).isEqualTo(UploadTicketStatus.COMMITTED);
        assertThat(mediaUploadTicketRepository
                .findByStorageProviderAndObjectKey(LOCAL_PROVIDER, saved.getPosterKey())
                .orElseThrow().getStatus()).isEqualTo(UploadTicketStatus.COMMITTED);
    }

    // ===== 8. 拍摄时间 =====

    @Test
    void 客户端给的拍摄时间应被采纳以便老照片排在历史位置() throws Exception {
        uploadJpeg(MOM, "OLD.jpg", 100, 100, "2011-03-11T05:46:00Z");

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getCapturedAt()).isEqualTo(Instant.parse("2011-03-11T05:46:00Z"));
        assertThat(saved.getCapturedAtSource()).isEqualTo(CapturedAtSource.CLIENT);
    }

    /** 程序生成的 JPEG 没有 EXIF，所以「客户端不给」时会一路落到上传时刻。 */
    @Test
    void 客户端不给拍摄时间且文件里也没有时应退回提交时刻() throws Exception {
        uploadJpeg(MOM, "NOMETA.jpg", 100, 100, null);

        MediaItem saved = mediaItemRepository.findAll().getFirst();
        assertThat(saved.getCapturedAtSource()).isEqualTo(CapturedAtSource.FALLBACK);
        assertThat(saved.getCapturedAt()).isCloseTo(Instant.now(), within(60, ChronoUnit.SECONDS));
    }

    // ===== 9~10. 鉴权与参数校验 =====

    @Test
    void 未登录提交应返回401() throws Exception {
        mockMvc.perform(post("/api/media")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitJson("originals/1/ab/cd/" + "a".repeat(64) + ".jpg",
                                "a".repeat(64), "ANON.jpg", null, null)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    @Test
    void 对象键为空应返回400() throws Exception {
        commitMedia(tokenOf(MOM), commitJson("", "a".repeat(64), "IMG.jpg", null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 哈希格式非法应返回400() throws Exception {
        commitMedia(tokenOf(MOM),
                commitJson("originals/1/ab/cd/x.jpg", "not-a-hash", "IMG.jpg", null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 不支持的扩展名应返回415() throws Exception {
        commitMedia(tokenOf(MOM), commitJson(
                "originals/%d/ab/cd/%s.txt".formatted(ownerId(MOM), "a".repeat(64)),
                "a".repeat(64), "notes.txt", null, null))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_4001"));
    }
}
