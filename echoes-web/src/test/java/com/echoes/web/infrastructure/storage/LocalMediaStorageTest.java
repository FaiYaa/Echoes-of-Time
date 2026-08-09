package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.MediaObjectContent;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.SignedObjectRequest;
import com.echoes.web.domain.model.media.StagedContent;
import com.echoes.web.domain.model.media.StoredObject;
import com.echoes.web.domain.model.media.UploadTarget;
import com.echoes.web.testsupport.MediaTestFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalMediaStorageTest {

    /** "echoes" 的 SHA-256。 */
    private static final String ECHOES_SHA256 =
            "6bba5d7bf67384b73fc8912e29a91ef16dd843ac8efc08e98c7aedeb4295ca73";

    private static final String BASE_URL = "http://localhost:8080";

    @TempDir
    Path root;

    private LocalMediaStorage storage;

    @BeforeEach
    void setUp() {
        StorageProperties properties = new StorageProperties();
        properties.setProvider("local");
        properties.setUploadUrlTtl(Duration.ofMinutes(15));
        properties.setDownloadUrlTtl(Duration.ofHours(6));
        properties.getLocal().setRoot(root);
        properties.getLocal().setPublicBaseUrl(BASE_URL);
        properties.getLocal().setSigningSecret("test-secret-at-least-32-bytes-long-ok");
        storage = new LocalMediaStorage(properties);
        storage.prepareDirectories();
    }

    private long stagingFileCount() throws IOException {
        try (Stream<Path> files = Files.list(root.resolve("staging"))) {
            return files.count();
        }
    }

    private long derivedFileCount(int maxEdge) throws IOException {
        try (Stream<Path> files = Files.list(root.resolve("derived").resolve(String.valueOf(maxEdge)))) {
            return files.count();
        }
    }

    private static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** 把签发出来的 URL 拆成查询参数，模拟 Task 6 的控制器拿到的（已解码的）值。 */
    private static Map<String, String> queryParams(String url) {
        Map<String, String> params = new HashMap<>();
        String query = url.substring(url.indexOf('?') + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            params.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return params;
    }

    // ===== URL 直传路径 =====

    @Test
    void 签发上传URL应含签名与过期参数且对象键内容寻址() {
        UploadTarget target = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL);

        assertThat(target.getUrl()).startsWith(BASE_URL).contains("/media/o/")
                .contains("expires=").contains("sig=");
        assertThat(target.getObjectKey()).startsWith("originals/").contains(ECHOES_SHA256).endsWith(".jpg");
        assertThat(target.getUrl()).contains(target.getObjectKey());
        assertThat(target.getMethod()).isEqualTo("PUT");
        assertThat(target.getHeaders()).containsEntry("Content-Type", "image/jpeg");
        assertThat(target.getExpiresAt()).isNotNull();
    }

    @Test
    void 封面帧的对象键应落在posters前缀下() {
        UploadTarget target = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.POSTER);

        assertThat(target.getObjectKey()).startsWith("posters/").contains(ECHOES_SHA256);
    }

    @Test
    void 自己签发的上传URL应能被自己验签通过() {
        UploadTarget target = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL);

        // 从签发的 URL 里把参数解析出来再验签：这正是 Task 6 控制器做的事
        Map<String, String> params = queryParams(target.getUrl());
        SignedObjectRequest request = new SignedObjectRequest(target.getObjectKey(), "PUT", null,
                Long.parseLong(params.get("expires")), params.get("sig"));

        assertThatCode(() -> storage.verify(request)).doesNotThrowAnyException();
    }

    @Test
    void 自己签发的缩略图URL应能被自己验签通过() {
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();

        String url = storage.issueThumbnailUrl(objectKey, 512).orElseThrow();

        // process 的值里有逗号，URL 里是编码过的；控制器从 @RequestParam 拿到的是解码后的原值，
        // 签名必须以原值为准，否则两头永远对不上
        Map<String, String> params = queryParams(url);
        assertThat(params.get("process")).isEqualTo("resize,512");
        assertThat(url).doesNotContain("process=resize,512");
        SignedObjectRequest request = new SignedObjectRequest(objectKey, "GET",
                ImageTransform.ofQuery(params.get("process")),
                Long.parseLong(params.get("expires")), params.get("sig"));

        assertThatCode(() -> storage.verify(request)).doesNotThrowAnyException();
    }

    @Test
    void 自己签发的下载URL应能被自己验签通过() {
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();

        String url = storage.issueDownloadUrl(objectKey);

        Map<String, String> params = queryParams(url);
        SignedObjectRequest request = new SignedObjectRequest(objectKey, "GET", null,
                Long.parseLong(params.get("expires")), params.get("sig"));

        assertThatCode(() -> storage.verify(request)).doesNotThrowAnyException();
    }

    @Test
    void 接收与键内哈希相符的内容应落盘并能原样读出() throws IOException {
        byte[] content = "echoes".getBytes(StandardCharsets.UTF_8);
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();

        StoredObject stored = storage.receive(objectKey, new ByteArrayResource(content));

        assertThat(stored.getObjectKey()).isEqualTo(objectKey);
        assertThat(stored.getSha256Hex()).isEqualTo(ECHOES_SHA256);
        assertThat(stored.getSize()).isEqualTo(content.length);
        assertThat(storage.load(objectKey).getContentAsByteArray()).isEqualTo(content);
        assertThat(stagingFileCount()).isZero();
    }

    /** 原文件的哈希校验一个字节都不放松：这是「不丢数据」的最后一道闸。 */
    @Test
    void 接收与键内哈希不符的原文件应拒收且不留下任何文件() throws IOException {
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();

        assertThatThrownBy(() -> storage.receive(objectKey,
                new ByteArrayResource("被掉包的内容".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4003"));

        assertThat(storage.exists(objectKey)).isFalse();
        assertThat(stagingFileCount()).isZero();
    }

    /**
     * 封面帧的字节必然与键内嵌的哈希不同——键内嵌的是<b>原文件</b>的哈希。
     *
     * <p>这条用例就是「视频与 HEIC 能不能有缩略图」的全部：跳过这项校验之前，
     * 任何一张真实的封面帧都会被拒收。
     */
    @Test
    void 接收与键内哈希不同的封面帧应成功且能原样读回() throws IOException {
        byte[] poster = "我是封面帧，和原文件完全不是一份东西".getBytes(StandardCharsets.UTF_8);
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.POSTER)
                .getObjectKey();
        assertThat(objectKey).startsWith("posters/").contains(ECHOES_SHA256);
        assertThat(sha256Hex(poster)).isNotEqualTo(ECHOES_SHA256);

        StoredObject stored = storage.receive(objectKey, new ByteArrayResource(poster));

        assertThat(stored.getObjectKey()).isEqualTo(objectKey);
        assertThat(stored.getSha256Hex()).isEqualTo(sha256Hex(poster));
        assertThat(stored.getSize()).isEqualTo(poster.length);
        assertThat(storage.load(objectKey).getContentAsByteArray()).isEqualTo(poster);
        assertThat(stagingFileCount()).isZero();
    }

    /** 封面帧入库前只问「传上来了吗」：服务端手里没有它的哈希，问不出别的。 */
    @Test
    void 不给期望哈希时应只校验对象是否存在() {
        byte[] poster = "封面帧字节".getBytes(StandardCharsets.UTF_8);
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.POSTER)
                .getObjectKey();

        assertThatThrownBy(() -> storage.requireUploaded(objectKey, null))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3005"));

        storage.receive(objectKey, new ByteArrayResource(poster));

        StoredObject stored = storage.requireUploaded(objectKey, null);
        assertThat(stored.getSha256Hex()).isEqualTo(sha256Hex(poster));
        assertThat(stored.getSize()).isEqualTo(poster.length);
    }

    @Test
    void 校验未上传的对象应抛出尚未上传() {
        assertThatThrownBy(() -> storage.requireUploaded("originals/7/6b/ba/" + ECHOES_SHA256 + ".jpg", ECHOES_SHA256))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3005"));
    }

    @Test
    void 校验已上传但哈希不符的对象应抛出哈希不一致() {
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();
        storage.receive(objectKey, new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> storage.requireUploaded(objectKey, "0".repeat(64)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4003"));
    }

    @Test
    void 校验已上传且哈希相符的对象应返回对象信息() {
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();
        storage.receive(objectKey, new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        // 大小写不敏感：客户端算出来的哈希可能是大写
        StoredObject stored = storage.requireUploaded(objectKey, ECHOES_SHA256.toUpperCase());

        assertThat(stored.getObjectKey()).isEqualTo(objectKey);
        assertThat(stored.getSha256Hex()).isEqualTo(ECHOES_SHA256);
        assertThat(stored.getSize()).isEqualTo(6);
    }

    @Test
    void 不带处理参数读取应返回原内容且ETag为内容哈希() throws IOException {
        byte[] content = "echoes".getBytes(StandardCharsets.UTF_8);
        String objectKey = storage.issueUpload(7L, ECHOES_SHA256, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL)
                .getObjectKey();
        storage.receive(objectKey, new ByteArrayResource(content));

        MediaObjectContent read = storage.read(objectKey, null);

        assertThat(read.getResource().getContentAsByteArray()).isEqualTo(content);
        assertThat(read.getContentType()).isEqualTo("image/jpeg");
        assertThat(read.getFilename()).isEqualTo(ECHOES_SHA256 + ".jpg");
        assertThat(read.getEtag()).isEqualTo(ECHOES_SHA256);
    }

    @Test
    void 派生图应首次生成之后复用缓存() throws IOException {
        byte[] jpeg = MediaTestFixtures.jpeg(1200, 800);
        String hash = sha256Hex(jpeg);
        String objectKey = storage.issueUpload(7L, hash, "jpg", "image/jpeg", ObjectPurpose.ORIGINAL).getObjectKey();
        storage.receive(objectKey, new ByteArrayResource(jpeg));

        MediaObjectContent first = storage.read(objectKey, new ImageTransform(512));

        assertThat(first.getContentType()).isEqualTo("image/jpeg");
        assertThat(first.getEtag()).isEqualTo(hash + "-512");
        assertThat(first.getResource().getContentAsByteArray()).isNotEmpty().isNotEqualTo(jpeg);
        assertThat(derivedFileCount(512)).isEqualTo(1);
        byte[] firstBytes = first.getResource().getContentAsByteArray();

        MediaObjectContent second = storage.read(objectKey, new ImageTransform(512));

        // 第二次必须直接命中缓存：既没多出文件，字节也与第一次完全一致
        assertThat(derivedFileCount(512)).isEqualTo(1);
        assertThat(second.getResource().getContentAsByteArray()).isEqualTo(firstBytes);
    }

    @Test
    void 缩略图URL对可解码的图片才签发() {
        Optional<String> jpg = storage.issueThumbnailUrl("originals/7/6b/ba/" + ECHOES_SHA256 + ".jpg", 512);
        Optional<String> mp4 = storage.issueThumbnailUrl("originals/7/6b/ba/" + ECHOES_SHA256 + ".mp4", 512);
        Optional<String> heic = storage.issueThumbnailUrl("originals/7/6b/ba/" + ECHOES_SHA256 + ".heic", 512);

        assertThat(jpg).isPresent();
        assertThat(jpg.get()).contains("process=").contains("sig=").startsWith(BASE_URL);
        // Java 解不开视频与 HEIC，调用方据此回退到客户端上传的封面帧
        assertThat(mp4).isEmpty();
        assertThat(heic).isEmpty();
    }

    @Test
    void provider应返回local() {
        assertThat(storage.provider()).isEqualTo("local");
        assertThat(LocalMediaStorage.PROVIDER).isEqualTo("local");
    }

    // ===== 老的 multipart 路径（Task 9 前必须保持可用）=====

    @Test
    void 暂存时应算出内容的SHA256与字节数() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        assertThat(staged.getSize()).isEqualTo(6);
        assertThat(staged.getSha256Hex()).hasSize(64).isEqualTo(ECHOES_SHA256);
    }

    @Test
    void 转正后内容应能按返回的存储键原样读出且暂存文件消失() throws IOException {
        byte[] content = "原图原样".getBytes(StandardCharsets.UTF_8);
        StagedContent staged = storage.stage(new ByteArrayResource(content));

        String key = storage.promoteOriginal(staged, 7L, "jpg");

        assertThat(storage.exists(key)).isTrue();
        Resource loaded = storage.load(key);
        assertThat(loaded.getContentAsByteArray()).isEqualTo(content);
        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 存储键应由实现自己决定并内容寻址() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        String key = storage.promoteOriginal(staged, 7L, "jpg");

        // 调用方不参与拼装，但键里必然含内容哈希——同样的字节永远落在同一个位置
        assertThat(key).contains(ECHOES_SHA256).endsWith(".jpg");
    }

    @Test
    void 丢弃暂存内容后文件应被删除() throws IOException {
        StagedContent staged = storage.stage(new ByteArrayResource("待丢弃".getBytes(StandardCharsets.UTF_8)));

        storage.discard(staged);

        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 重复丢弃不应报错() {
        StagedContent staged = storage.stage(new ByteArrayResource("待丢弃".getBytes(StandardCharsets.UTF_8)));

        storage.discard(staged);

        // 幂等：上传流程的 finally 里可能重复调用，不能因此让请求失败
        storage.discard(staged);
    }

    @Test
    void 同样的内容转正两次应覆盖成同一份而不是产生副本() throws IOException {
        byte[] content = "同一份内容".getBytes(StandardCharsets.UTF_8);
        StagedContent first = storage.stage(new ByteArrayResource(content));
        StagedContent second = storage.stage(new ByteArrayResource(content));

        String firstKey = storage.promoteOriginal(first, 7L, "jpg");
        String secondKey = storage.promoteOriginal(second, 7L, "jpg");

        assertThat(secondKey).isEqualTo(firstKey);
        assertThat(storage.load(firstKey).getContentAsByteArray()).isEqualTo(content);
        assertThat(stagingFileCount()).isZero();
    }

    @Test
    void 缩略图可直接按字节写入并读出() throws IOException {
        byte[] thumbnail = {1, 2, 3, 4};

        String key = storage.storeThumbnail(7L, ECHOES_SHA256, thumbnail);

        assertThat(storage.load(key).getContentAsByteArray()).isEqualTo(thumbnail);
    }

    @Test
    void 同一份内容的原文件与缩略图应分树存放() {
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        String originalKey = storage.promoteOriginal(staged, 7L, "jpg");
        String thumbnailKey = storage.storeThumbnail(7L, ECHOES_SHA256, new byte[]{1, 2});

        assertThat(originalKey).isNotEqualTo(thumbnailKey);
    }

    @Test
    void 读取不存在的键应抛出内容缺失业务异常() {
        assertThatThrownBy(() -> storage.load("originals/7/aa/bb/nope.jpg"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3002"));
    }

    @Test
    void 不存在的键exists应返回false() {
        assertThat(storage.exists("originals/7/aa/bb/nope.jpg")).isFalse();
    }

    @Test
    void 越出根目录的存储键应被拒绝() {
        assertThatThrownBy(() -> storage.load("../../etc/passwd"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3001"));
    }
}
