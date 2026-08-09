package com.echoes.web.interfaces.rest.media;

import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.testsupport.MediaIntegrationTestSupport;
import com.echoes.web.testsupport.MediaTestFixtures;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 读取<b>按行分发存储</b>的证据。
 *
 * <p>整条改造许诺的是「把 {@code echoes.storage.provider} 从 local 翻到 oss，
 * 存量照片照常显示」。兑现它的唯一机制是：读取时用<b>每一行记录上的</b> provider
 * 取存储实现，而不是读全局配置。这件事在只有一个实现时从外部完全看不出来——
 * 写成 {@code registry.current()} 的代码在今天的测试里全绿，等真加了第二个实现
 * 才会把所有老照片变成 404。
 *
 * <p>所以这里用一个<b>没有对应实现的 provider 名字</b>当探针：把某一行改成 {@code oss}
 * 之后，如果读取真的按行走，就必然报 {@code STORAGE_3006}；如果读的是全局配置，
 * 它会若无其事地用 local 签出一个 URL——正是「切换存储那天才炸」的那个 bug 的镜像。
 *
 * <p>本类不启动第二个存储实现：那需要另一份 Spring 上下文（media IT 共用一份，见基类），
 * 代价远大于收益，而"按行取"这条不变式用未注册的名字已经能钉死。
 */
class MediaMultiProviderIT extends MediaIntegrationTestSupport {

    /** 一个真实存在于路线图、但当前没有任何实现的 provider 名字。 */
    private static final String UNREGISTERED_PROVIDER = "oss";

    private MediaItem rowOf(String username) {
        return mediaItemRepository.findAll().stream()
                .filter(item -> item.getOwnerId().equals(ownerId(username)))
                .findFirst()
                .orElseThrow();
    }

    /** 把某一行的原文件 provider 改成未注册的名字，模拟「这一行的字节在另一个存储上」。 */
    private void moveStorageProvider(String username, String provider) {
        MediaItem item = rowOf(username);
        item.setStorageProvider(provider);
        mediaItemRepository.save(item);
    }

    // ===== 列表：一行的 provider 未注册 =====

    @Test
    void 某一行的provider没有对应实现时列表应报存储配置错误而不是静默给出错误URL() throws Exception {
        uploadJpeg(MOM, "MIGRATED.jpg", 100, 100, "2020-01-01T00:00:00Z");

        moveStorageProvider(MOM, UNREGISTERED_PROVIDER);

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("STORAGE_3006"));
    }

    /**
     * 分发是<b>按行</b>的，不是读一次全局配置就套给所有行。
     *
     * <p>妈妈那一行坏掉的同时，爸爸那一行仍然正常列出并拿到 URL——如果读的是全局配置，
     * 两个人要么一起好要么一起坏，绝不会出现这种一行一状态的局面。
     */
    @Test
    void 一行的provider损坏不应波及其他行() throws Exception {
        uploadJpeg(MOM, "BROKEN.jpg", 101, 101, "2020-01-01T00:00:00Z");
        uploadJpeg(DAD, "FINE.jpg", 102, 102, "2021-01-01T00:00:00Z");

        moveStorageProvider(MOM, UNREGISTERED_PROVIDER);

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("STORAGE_3006"));

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(DAD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].originalFilename").value("FINE.jpg"))
                .andExpect(jsonPath("$.data.items[0].originalUrl").isNotEmpty());
    }

    /** 改回来就恢复正常：坏的是那一行的数据，不是进程状态。 */
    @Test
    void 把provider改回已注册的名字后该行应恢复正常() throws Exception {
        uploadJpeg(MOM, "ROUNDTRIP.jpg", 103, 103, "2020-01-01T00:00:00Z");
        String provider = rowOf(MOM).getStorageProvider();

        moveStorageProvider(MOM, UNREGISTERED_PROVIDER);
        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isInternalServerError());

        moveStorageProvider(MOM, provider);
        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].originalUrl").isNotEmpty());
    }

    // ===== 封面帧那一列是独立分发的 =====

    /**
     * 封面帧用的是 {@code posterProvider}，不是 {@code storageProvider}。
     *
     * <p>这一行的原文件仍在 local（列表本可以正常签出 originalUrl），只有封面帧被挪走了。
     * 缩略图这一支若错用了 {@code getStorageProvider()}，它会拿 local 签出一个 URL、
     * 请求返回 200——两列独立就是为了允许将来分别迁移，写死成同一个的话迁移到一半必然取错存储。
     */
    @Test
    void 封面帧的provider未注册时应按posterProvider报错而不是回落到原文件的provider() throws Exception {
        upload(MOM, "POSTER_MOVED.mp4", MediaTestFixtures.fakeVideo(), "2020-01-01T00:00:00Z", true);

        MediaItem item = rowOf(MOM);
        assertThat(item.getPosterProvider()).isNotEqualTo(UNREGISTERED_PROVIDER);
        item.setPosterProvider(UNREGISTERED_PROVIDER);
        mediaItemRepository.save(item);

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("STORAGE_3006"));
    }

    // ===== 内容端点同样按行分发 =====

    /**
     * {@code MediaContentService} 以前直接注入单个 {@code MediaStorage}，同样是"读全局"的隐患
     * （而且加第二个实现时会因多候选 bean 直接启动失败）。这条把它也钉在按行分发上。
     */
    @Test
    void 取原图时也应按行上的provider分发() throws Exception {
        String body = uploadJpeg(MOM, "CONTENT.jpg", 104, 104, "2020-01-01T00:00:00Z");
        long id = ((Number) JsonPath.read(body, "$.data.item.id")).longValue();

        moveStorageProvider(MOM, UNREGISTERED_PROVIDER);

        mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("STORAGE_3006"));
    }
}
