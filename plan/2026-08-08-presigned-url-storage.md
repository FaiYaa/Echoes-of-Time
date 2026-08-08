# 上传与查看改为后端下发 URL（对象存储 / CDN 形态）Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

## Context

迭代一的上传与查看是**字节穿过后端**：`POST /api/media` 收 multipart、后端算哈希落盘生成缩略图；`GET /api/media/{id}/original` 由后端流式吐字节并用 JWT 鉴权。这条路径在自建小服务器上能跑，但把后端变成了所有照片视频的必经带宽瓶颈，也完全用不上 CDN。

用户要求把形态改成对象存储 + CDN 的样子：**后端只下发 URL，客户端拿 URL 直接读写存储**，前端不需要知道字节到底在哪；将来换存储只改后端下发的 URL 源。补充要求两条：**表结构要为此留好位置**，且**要支持本地存储与对象存储来回切换**。

**Goal:** 上传与查看全面改为「后端下发签名 URL、客户端直连存储」，接口形态与对象存储/CDN 一致；**`application.yml` 里一个 `echoes.storage.provider` 配置决定用本地还是对象存储 + CDN，改完重启立即生效**，前后端在两种模式下用完全一样的方式上传与查阅。

**Architecture:** `MediaStorage` 端口从「收发字节」改成「下发 URL + 校验对象」，并带上 `provider()` 标识。`echoes.storage.provider` 是**唯一的开关**：它决定新上传写哪里、URL 从哪个源下发。新增可选端口 `ObjectGateway`——只有「字节由本服务自己托管」的实现才实现它，本地实现同时实现两者并暴露 `/media/o/**` 扮演对象存储；OSS 实现将来只实现 `MediaStorage`，`ObjectGateway` bean 不存在，对应控制器自动不注册。缩略图不再是另存的第二份文件，而是**原图 URL 加处理参数**：本地按需 resize 并缓存，OSS 换成 `x-oss-process` 即可。

**接口格式两种模式下完全相同**——申请上传拿到的永远是 `{ url, method, headers }`，列表拿到的永远是 `originalUrl` / `thumbnailUrl`。客户端只认 URL，不认识 provider 这个概念，切换时一行都不用改。

> **一处如实说明**：`media_item` 仍逐行记录 `storage_provider`。这不是让你多操心的第二个概念——开关仍然只有 `echoes.storage.provider` 一个。它的唯一作用是让切换**安全**：翻到 oss 之后，之前上传的照片物理上还躺在本地磁盘上，没有这一列后端就不知道该去哪取，**老照片会全部裂掉**。有了它，切换后新照片进 OSS、老照片照常显示，等你有空再用迁移工具把存量搬过去。这一列由后端自动写入，你不需要管。

**Tech Stack:** Spring Boot 4.1.0 · Java 21 · Spring Security 7 · HMAC-SHA256 URL 签名 · Thumbnailator（本地派生图）· PostgreSQL 16 + Flyway

## Global Constraints

- **只改后端**，不写任何客户端代码。
- **数据类一律 Lombok `@Data + @NoArgsConstructor + @AllArgsConstructor`，禁止 `record`**，访问器 `getXxx()`/`isXxx()`。`ArchitectureTest` 有门禁。
- **遵守 DDD 四层依赖方向** `interfaces → application → domain ← infrastructure`。`domain` 不得依赖 `org.springframework.data/web/stereotype`、`jakarta.servlet`；`application` 不得依赖 `interfaces`/`infrastructure`。有 ArchUnit 门禁。
- **端口签名里允许 `org.springframework.core.io`**（`Resource`/`InputStreamSource`），已在 README 备案的例外。
- **错误码在 `domain/error/`**，编码 `模块前缀_四位数字`。已用 `AUTH_1xxx`/`USER_2xxx`/`STORAGE_3xxx`/`MEDIA_4xxx`。
- **改表结构只新增 `db/migration/V{n}__xxx.sql`**，不改已提交脚本，`ddl-auto` 保持 `validate`。
- **实体只能在 `domain/model`，Spring Data 仓储只能在 `infrastructure/persistence`**，领域仓储接口是纯抽象（签名不许出现 `Limit`/`Sort`/`Page`）。
- **测试分层**：`*Test`（surefire）/ `*IT`（failsafe）。IT 在 `@BeforeEach` 调 `DatabaseCleaner.clean()`，新表要登记进去。
- **原图保真是硬约束**：直传字节原样落盘，服务端不得转码；派生图是另一份文件，永不覆盖原图。
- **每个 Task 结束 `git commit`**，Conventional Commits。Maven 用 `.\mvnw.cmd`；改了 `echoes-common` 先 `install`。

---

## 目标接口契约

| 步骤 | 方法 | 路径 | 鉴权 |
|------|------|------|------|
| 1 申请上传 | POST | `/api/media/uploads` | JWT |
| 2 直传原文件 / 封面帧 | PUT | `/media/o/{objectKey}?expires&sig` | **签名** |
| 3 提交入库 | POST | `/api/media` | JWT |
| 4 查缺 | POST | `/api/media/sync/check` | JWT（不变） |
| 5 列表 | GET | `/api/media` | JWT（响应新增 URL 字段） |
| 6 取内容 | GET | `/media/o/{objectKey}?expires&sig[&process=resize,512]` | **签名** |

```jsonc
// 1) POST /api/media/uploads
{ "contentHash": "a98c…64位小写hex", "filename": "IMG_0001.jpg", "fileSize": 25020, "needPoster": false }
// →
{ "data": {
    "alreadyExists": false,
    "objectKey": "originals/7/a9/8c/a98c….jpg",
    "upload": { "url": "http://localhost:8080/media/o/originals/7/a9/8c/a98c….jpg?expires=1786…&sig=Xy…",
                "method": "PUT", "headers": { "Content-Type": "image/jpeg" }, "expiresAt": "2026-08-08T10:15:00Z" }
} }

// 3) POST /api/media
{ "objectKey": "originals/7/a9/8c/a98c….jpg", "contentHash": "a98c…",
  "filename": "IMG_0001.jpg", "capturedAt": "2019-05-01T08:30:00Z", "posterObjectKey": null }
// →
{ "data": { "item": { "id": 1, "kind": "IMAGE", …,
                      "originalUrl":  "http://…/media/o/originals/7/…jpg?expires=…&sig=…",
                      "thumbnailUrl": "http://…/media/o/originals/7/…jpg?process=resize%2C512&expires=…&sig=…" },
            "deduplicated": false } }
```

`alreadyExists=true` 时 `upload` 为 null、`item` 给出已有记录，客户端直接跳过上传与提交。

---

## 表结构设计

开关只有 `echoes.storage.provider` 一个。表这边要做的，是**让这个开关翻过去之后老照片不裂**。

### `media_item` 变更（V3 迁移）

| 列 | 变更 | 理由 |
|----|------|------|
| `storage_provider` | **新增** `VARCHAR(32) NOT NULL DEFAULT 'local'` | 这一行的原文件当初写进了哪个存储。**后端自动写入，运维不用管**；没有它，开关翻到 oss 后老照片全部 404 |
| `poster_provider` | **新增** `VARCHAR(32)` | 封面帧所在存储；与原文件同一次上传，正常等于 `storage_provider`，独立成列是为了将来允许分别迁移 |
| `thumbnail_key` → `poster_key` | **改名** | 语义变了：不再是后端生成的缩略图，而是客户端上传的封面帧对象键 |

`storage_key` 保持不变——它是**存储内部的键**，跨存储不通用，所以必须和 `storage_provider` 成对解读。

> **为什么不把 provider 编进 key（如 `local://…`）**：单独成列才能查询与统计（「还有多少对象在本地？」是迁移工具的第一条 SQL），也不用在每处解析字符串前缀。

**切换存储时会发生什么**（把 `provider: local` 改成 `oss` 并重启）：

| | 新上传的照片 | 之前上传的照片 |
|---|---|---|
| 写到哪 | OSS | —— |
| 下发的 URL | CDN 域名 | 仍是本地签名 URL，**照常能看** |
| 客户端要改吗 | 不用 | 不用 |

想彻底下线本地存储，需要先把存量对象搬到 OSS 并把这些行的 `storage_provider` 改成 `oss`——迁移工具本次不写，但表结构已经为它留好位置，一条 SQL 就能查出还剩多少行在老存储：
```sql
SELECT storage_provider, count(*) FROM media_item GROUP BY storage_provider;
```

### `media_upload_ticket`（新表）

直传天然会产生**孤儿对象**：申请了 URL、PUT 了字节，但客户端崩了/用户退出，从没提交——这些字节永远占着磁盘。spec 把「存储容量」列为长期风险，所以要能查出来。

```sql
CREATE TABLE media_upload_ticket (
    id               BIGSERIAL PRIMARY KEY,
    owner_id         BIGINT       NOT NULL REFERENCES user_account (id),
    storage_provider VARCHAR(32)  NOT NULL,
    object_key       VARCHAR(512) NOT NULL,
    content_hash     VARCHAR(64)  NOT NULL,
    purpose          VARCHAR(16)  NOT NULL,   -- ORIGINAL / POSTER
    status           VARCHAR(16)  NOT NULL,   -- PENDING / COMMITTED
    expires_at       TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_media_upload_ticket_object UNIQUE (storage_provider, object_key)
);
CREATE INDEX idx_media_upload_ticket_orphan ON media_upload_ticket (status, expires_at);
```

- 唯一键 `(storage_provider, object_key)` 让**重复申请同一内容变成幂等更新**（客户端重试很常见），顺便续期。
- 查孤儿一条 SQL：`SELECT storage_provider, object_key FROM media_upload_ticket WHERE status='PENDING' AND expires_at < now()`。
- **本次只建表与写记录，不写定时清理**——清理属于迭代四的存储治理，且删数据的动作应当由人确认后再上。

---

## File Structure

```
domain/
├── model/media/
│   ├── ObjectPurpose.java          新增 枚举 ORIGINAL / POSTER
│   ├── UploadTarget.java           新增 url / method / headers / objectKey / expiresAt
│   ├── StoredObject.java           新增 objectKey / sha256Hex / size
│   ├── ImageTransform.java         新增 maxEdge，含 ofQuery/toQueryValue
│   ├── SignedObjectRequest.java    新增 objectKey / method / transform / expiresAtEpochSecond / signature
│   ├── MediaObjectContent.java     新增 resource / contentType / filename / etag（由 application/dto/MediaContent 迁入）
│   ├── MediaUploadTicket.java      新增 @Entity
│   ├── UploadTicketStatus.java     新增 枚举 PENDING / COMMITTED
│   ├── MediaItem.java              改 加 storageProvider / posterProvider，thumbnailKey → posterKey
│   └── StagedContent.java          删除 → 降为本地实现内部细节
├── port/
│   ├── MediaStorage.java           重写 provider() + 下发 URL + 校验对象
│   └── ObjectGateway.java          新增 可选端口，仅本服务托管字节时实现
├── repository/
│   └── MediaUploadTicketRepository.java  新增 纯抽象接口
└── error/
    ├── StorageErrorCode.java       加 SIGNATURE_INVALID / SIGNATURE_EXPIRED / OBJECT_NOT_UPLOADED / UNKNOWN_PROVIDER
    └── MediaErrorCode.java         加 OBJECT_KEY_MISMATCH

application/media/
├── MediaStorageRegistry.java       新增 current() 取开关指定的存储；of(provider) 按行分发
├── MediaItemViewAssembler.java     新增 组装 originalUrl / thumbnailUrl
├── MediaUploadService.java         重写 issueTicket() + commit()
├── MediaObjectService.java         新增 直传接收与内容读取（@ConditionalOnBean(ObjectGateway)）
├── MediaQueryService.java          改 列表项补 URL
├── MediaContentService.java        删除
└── dto/  UploadTicketRequest / UploadTicketResponse / MediaCommitRequest 新增
       MediaItemView 改（thumbnailReady → originalUrl + thumbnailUrl）
       MediaContent 删除

infrastructure/
├── storage/
│   ├── LocalMediaStorage.java      重写（原 LocalFileSystemMediaStorage）implements MediaStorage, ObjectGateway
│   ├── UrlSigner.java              新增 HMAC-SHA256 签名与校验
│   ├── LocalImageTransformer.java  新增 按需 resize + 落盘缓存
│   ├── StorageKeys.java            改 加 posters/ 与 derived/
│   └── StorageProperties.java      改 provider 开关 + 两个 TTL + 嵌套 local 配置
└── persistence/
    ├── MediaUploadTicketJpaRepository.java   新增 包级私有
    └── MediaUploadTicketRepositoryImpl.java  新增

interfaces/rest/media/
├── MediaController.java            改 /uploads 与 JSON 版 POST /api/media
├── MediaObjectController.java      新增 PUT|GET /media/o/**（@ConditionalOnBean(ObjectGateway)）
└── MediaContentController.java     删除

echoes-common/…/constants/SecurityConstants.java   加 /media/o/** 进 PUBLIC_PATHS
db/migration/V3__multi_provider_storage.sql        新增
testsupport/DatabaseCleaner.java                   加 media_upload_ticket
```

**为什么 `ObjectGateway` 单独成端口**：OSS 实现根本不需要「校验签名、接收字节、读字节」——那是 OSS 自己干的。塞进 `MediaStorage` 会逼 OSS 实现写三个 `UnsupportedOperationException`。

**为什么注册表在 application 而不是 domain**：它需要 Spring 注入 `List<MediaStorage>`，是装配关注点；domain 保持零 Spring 依赖（ArchUnit 守着）。

---

## Task 1: 存储配置与 URL 签名器

**Files:**
- Modify: `infrastructure/storage/StorageProperties.java`
- Create: `infrastructure/storage/UrlSigner.java`
- Create: `domain/model/media/ImageTransform.java`、`domain/model/media/SignedObjectRequest.java`
- Modify: `domain/error/StorageErrorCode.java`
- Modify: `src/main/resources/application.yml`、`application-prod.yml`
- Test: `infrastructure/storage/UrlSignerTest.java`、`domain/model/media/ImageTransformTest.java`

**Interfaces:**
- Consumes: 无
- Produces:
  - `ImageTransform`：`@Data`，字段 `int maxEdge`；静态 `ofQuery(String)` → `ImageTransform`（不合法返回 null）；`toQueryValue()` → `"resize,512"`；常量 `MAX_EDGE_LIMIT = 4096`
  - `SignedObjectRequest`：`@Data`，`objectKey` / `method` / `transform` / `expiresAtEpochSecond` / `signature`
  - `UrlSigner(String secret)`；`sign(String objectKey, String method, ImageTransform transform, Instant expiresAt)` → `String`；`verify(SignedObjectRequest)` → void，失败抛 `BusinessException`
  - `StorageProperties`：`getProvider()` / `getUploadUrlTtl()` / `getDownloadUrlTtl()` / `getLocal()`，嵌套 `StorageProperties.Local` 有 `getRoot()` / `getPublicBaseUrl()` / `getSigningSecret()`
  - `StorageErrorCode` 新增 `SIGNATURE_INVALID`(3003,403) / `SIGNATURE_EXPIRED`(3004,403) / `OBJECT_NOT_UPLOADED`(3005,409) / `UNKNOWN_PROVIDER`(3006,500)

**设计说明（实现者必读）**：

签名让 URL **自带鉴权**——CDN 与对象存储不认识我们的 JWT，客户端拿到 URL 后是直连存储的，中间没有我们的过滤器链。

规范串必须覆盖**每一个会影响响应的要素**，否则可被篡改：`{method}\n{objectKey}\n{transform或空}\n{expiresAtEpochSecond}`。

`objectKey` 里含 `ownerId`（`originals/{ownerId}/…`），签名只由后端在确认调用者拥有该对象后签发——**这是无 JWT 场景下用户隔离的落点**。

比较签名必须用 `MessageDigest.isEqual` 常量时间比较；先验签名再验过期，否则错误码会泄漏「签名对但过期」与「签名错」的区别。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/infrastructure/storage/UrlSignerTest.java`：

```java
package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.SignedObjectRequest;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlSignerTest {

    private static final String KEY = "originals/7/a9/8c/a98c.jpg";
    private static final Instant FUTURE = Instant.now().plus(Duration.ofHours(1));

    private final UrlSigner signer = new UrlSigner("test-signing-secret-at-least-32-bytes-long");

    private SignedObjectRequest request(String key, String method, ImageTransform transform,
                                        Instant expiresAt, String signature) {
        return new SignedObjectRequest(key, method, transform, expiresAt.getEpochSecond(), signature);
    }

    @Test
    void 自己签的签名应能通过校验() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatCode(() -> signer.verify(request(KEY, "GET", null, FUTURE, sig)))
                .doesNotThrowAnyException();
    }

    @Test
    void 换了对象键的签名应失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request("originals/8/a9/8c/a98c.jpg", "GET", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3003"));
    }

    @Test
    void 拿下载签名去上传应失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "PUT", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 改处理参数应使签名失效() {
        String sig = signer.sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", new ImageTransform(512), FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 带处理参数的签名应能通过() {
        ImageTransform transform = new ImageTransform(512);
        String sig = signer.sign(KEY, "GET", transform, FUTURE);

        assertThatCode(() -> signer.verify(request(KEY, "GET", transform, FUTURE, sig)))
                .doesNotThrowAnyException();
    }

    @Test
    void 过期的签名应被拒绝并给出专门的错误码() {
        Instant past = Instant.now().minus(Duration.ofSeconds(1));
        String sig = signer.sign(KEY, "GET", null, past);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, past, sig)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3004"));
    }

    @Test
    void 空签名或乱码签名应被拒绝而不是抛非业务异常() {
        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, "!!!not-base64!!!")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 不同密钥签出的签名不应互认() {
        String sig = new UrlSigner("another-signing-secret-at-least-32-bytes").sign(KEY, "GET", null, FUTURE);

        assertThatThrownBy(() -> signer.verify(request(KEY, "GET", null, FUTURE, sig)))
                .isInstanceOf(BusinessException.class);
    }
}
```

`echoes-web/src/test/java/com/echoes/web/domain/model/media/ImageTransformTest.java`：

```java
package com.echoes.web.domain.model.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ImageTransformTest {

    @Test
    void 应解析出长边上限() {
        assertThat(ImageTransform.ofQuery("resize,512")).isEqualTo(new ImageTransform(512));
    }

    @Test
    void 解析结果应能原样编码回查询值() {
        assertThat(new ImageTransform(512).toQueryValue()).isEqualTo("resize,512");
    }

    @ParameterizedTest
    @ValueSource(strings = {"resize", "resize,", "resize,abc", "resize,0", "resize,-1", "crop,512", "512"})
    @NullAndEmptySource
    void 不合法的处理参数应解析成null而不是抛异常(String raw) {
        assertThat(ImageTransform.ofQuery(raw)).isNull();
    }

    @Test
    void 超大的长边应被拒绝以免被拿来打服务器() {
        assertThat(ImageTransform.ofQuery("resize,99999")).isNull();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web test "-Dtest=UrlSignerTest,ImageTransformTest"`
Expected: 编译失败，找不到 `UrlSigner` / `ImageTransform` / `SignedObjectRequest`。

- [ ] **Step 3: 写 ImageTransform 与 SignedObjectRequest**

`domain/model/media/ImageTransform.java`：

```java
package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 派生图处理描述。
 *
 * <p>查询值形如 {@code resize,512}，语义是「等比缩到长边不超过 512」。这个形状刻意贴近
 * 对象存储的图片处理参数（OSS 的 {@code x-oss-process=image/resize,l_512}），
 * 将来换 CDN 只需换编码方式，客户端拿到的仍是一个能直接用的 URL。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImageTransform {

    /** 允许的最大长边，防止有人用 {@code resize,99999} 把服务器算力吃光。 */
    public static final int MAX_EDGE_LIMIT = 4096;

    private static final String RESIZE_PREFIX = "resize,";

    private int maxEdge;

    /** 解析查询值；不合法一律返回 null，由调用方当作「不做处理」。 */
    public static ImageTransform ofQuery(String raw) {
        if (raw == null || !raw.startsWith(RESIZE_PREFIX)) {
            return null;
        }
        try {
            int edge = Integer.parseInt(raw.substring(RESIZE_PREFIX.length()));
            return (edge > 0 && edge <= MAX_EDGE_LIMIT) ? new ImageTransform(edge) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public String toQueryValue() {
        return RESIZE_PREFIX + maxEdge;
    }
}
```

`domain/model/media/SignedObjectRequest.java`：

```java
package com.echoes.web.domain.model.media;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 一次带签名的对象读写请求。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SignedObjectRequest {

    private String objectKey;

    /** HTTP 方法，签名对它敏感——下载签名不能拿去上传。 */
    private String method;

    /** 派生处理；为 null 表示取原始对象。 */
    private ImageTransform transform;

    private long expiresAtEpochSecond;

    private String signature;
}
```

- [ ] **Step 4: 扩展 StorageErrorCode**

在 `domain/error/StorageErrorCode.java` 的 `CONTENT_MISSING` 之后追加（注意把它的分号改成逗号）：

```java
    SIGNATURE_INVALID("STORAGE_3003", "访问凭证无效", HttpStatus.FORBIDDEN),
    SIGNATURE_EXPIRED("STORAGE_3004", "访问凭证已过期，请重新获取", HttpStatus.FORBIDDEN),
    OBJECT_NOT_UPLOADED("STORAGE_3005", "文件尚未上传完成", HttpStatus.CONFLICT),
    UNKNOWN_PROVIDER("STORAGE_3006", "存储配置有误，请联系管理员", HttpStatus.INTERNAL_SERVER_ERROR);
```

- [ ] **Step 5: 写 UrlSigner**

`infrastructure/storage/UrlSigner.java`：

```java
package com.echoes.web.infrastructure.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.domain.error.StorageErrorCode;
import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.domain.model.media.SignedObjectRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * URL 签名。
 *
 * <p>签名让 URL <b>自带鉴权</b>——CDN 与对象存储不认识我们的 JWT，客户端拿到 URL 后是
 * 直连存储的，中间没有我们的过滤器链。
 *
 * <p>规范串覆盖每一个会影响响应的要素，任何一个被改动签名都会失效：
 * <pre>{method}\n{objectKey}\n{transform}\n{expiresAtEpochSecond}</pre>
 */
class UrlSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    UrlSigner(String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    String sign(String objectKey, String method, ImageTransform transform, Instant expiresAt) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac(canonical(objectKey, method, transform, expiresAt.getEpochSecond())));
    }

    /**
     * @throws BusinessException 签名不符抛 {@link StorageErrorCode#SIGNATURE_INVALID}，
     *                           过期抛 {@link StorageErrorCode#SIGNATURE_EXPIRED}
     */
    void verify(SignedObjectRequest request) {
        byte[] expected = mac(canonical(request.getObjectKey(), request.getMethod(),
                request.getTransform(), request.getExpiresAtEpochSecond()));

        // 常量时间比较：String.equals 会因短路比较泄漏「前几位对了」
        if (!MessageDigest.isEqual(expected, decode(request.getSignature()))) {
            throw new BusinessException(StorageErrorCode.SIGNATURE_INVALID);
        }
        // 先验签名再验过期：否则错误码能区分「签名对但过期」与「签名错」
        if (Instant.now().getEpochSecond() > request.getExpiresAtEpochSecond()) {
            throw new BusinessException(StorageErrorCode.SIGNATURE_EXPIRED);
        }
    }

    private String canonical(String objectKey, String method, ImageTransform transform, long expiresAt) {
        return method + "\n" + objectKey + "\n"
                + (transform == null ? "" : transform.toQueryValue()) + "\n" + expiresAt;
    }

    private byte[] mac(String canonical) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("URL 签名失败", ex);
        }
    }

    private byte[] decode(String signature) {
        if (signature == null || signature.isBlank()) {
            return new byte[0];
        }
        try {
            return Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException ex) {
            return new byte[0];
        }
    }
}
```

- [ ] **Step 6: 改写 StorageProperties（嵌套按 provider 分组）**

```java
package com.echoes.web.infrastructure.storage;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/**
 * 存储配置。
 *
 * <p>各 provider 的连接信息<b>各占一段、可同时配置</b>——这是「本地与对象存储来回切换」
 * 的前提：切换只改 {@code provider} 一个开关，存量对象仍能从它原来的存储读出来。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ConfigurationProperties(prefix = "echoes.storage")
public class StorageProperties {

    /**
     * <b>存储模式开关</b>：{@code local} 用本地文件系统，{@code oss} 用对象存储 + CDN。
     * 改这一个配置并重启即全面生效——新上传写进它、下发的 URL 也从它的源出。
     *
     * <p>存量对象仍按各自行上的 {@code media_item.storage_provider} 读取，
     * 所以翻开关之后老照片照常显示，不需要先搬数据。
     */
    private String provider;

    /** 上传 URL 有效期。短一些：拿到就该立刻传。 */
    private Duration uploadUrlTtl;

    /** 下载 URL 有效期。要长于用户一次浏览会话，否则翻着翻着图就裂了。 */
    private Duration downloadUrlTtl;

    private Local local = new Local();

    /** 本地文件系统存储。 */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Local {

        /** 媒体文件根目录。 */
        private Path root;

        /**
         * 下发给客户端的 URL 前缀。
         *
         * <p><b>这就是「换个源只改配置」的旋钮</b>：今天指向本服务，将来放个 CDN 在前面
         * 就指向 CDN 域名，客户端与业务代码一行不用动。
         */
        private String publicBaseUrl;

        /** URL 签名密钥，至少 32 字节，生产必须用环境变量注入。 */
        @ToString.Exclude
        private String signingSecret;
    }
}
```

- [ ] **Step 7: 加配置项**

`application.yml` 把 `echoes.storage` 整段替换为：

```yaml
  storage:
    # ★ 存储模式开关：local = 本地文件系统，oss = 对象存储 + CDN
    #   改这一行并重启即全面生效；接口格式两种模式完全一致，客户端不用改
    provider: ${ECHOES_STORAGE_PROVIDER:local}
    upload-url-ttl: 15m
    download-url-ttl: 6h
    local:
      root: ${ECHOES_STORAGE_ROOT:./data/media}
      # 下发 URL 的前缀。将来在本服务前面挂 CDN，只改这里
      public-base-url: ${ECHOES_STORAGE_PUBLIC_BASE_URL:http://localhost:8080}
      # 至少 32 字节；生产务必用环境变量注入
      signing-secret: ${ECHOES_STORAGE_SIGNING_SECRET:echoes-of-time-mock-url-signing-secret-change-me}
```

`application-prod.yml` 的 `echoes.storage` 段替换为：

```yaml
  storage:
    local:
      root: ${ECHOES_STORAGE_ROOT}
      public-base-url: ${ECHOES_STORAGE_PUBLIC_BASE_URL}
      signing-secret: ${ECHOES_STORAGE_SIGNING_SECRET}
```

- [ ] **Step 8: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web test "-Dtest=UrlSignerTest,ImageTransformTest"`
Expected: `Tests run: 18, Failures: 0, Errors: 0`。

- [ ] **Step 9: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(storage): 新增 URL 签名器，配置按 provider 分组以支持多存储共存"
```

---

## Task 2: 存储键扩展与本地按需派生图

**Files:**
- Modify: `infrastructure/storage/StorageKeys.java`
- Create: `infrastructure/storage/LocalImageTransformer.java`
- Test: `infrastructure/storage/StorageKeysTest.java`（追加）、`infrastructure/storage/LocalImageTransformerTest.java`

**Interfaces:**
- Consumes: Task 1 的 `ImageTransform`
- Produces（均为包级私有，测试同包）：
  - `StorageKeys.original(Long, String, String)` → `String`（不变）
  - `StorageKeys.poster(Long ownerId, String contentHash)` → `String`（前缀 `posters/`，固定 jpg）
  - `StorageKeys.derived(String sourceObjectKey, ImageTransform)` → `String`（前缀 `derived/`）
  - `LocalImageTransformer.transform(Path source, Path target, ImageTransform)` → `boolean`

**设计说明**：派生图**按需生成并落盘缓存**，与对象存储的图片处理服务行为一致（首次处理、之后走缓存）。缓存键含源对象键 + 处理参数，源是内容寻址的，所以不存在陈旧缓存。`transform` 返回 `boolean` 而非抛异常：HEIC 与视频 ImageIO 解不开是**主流场景不是异常**，调用方据此回退到封面帧。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/infrastructure/storage/LocalImageTransformerTest.java`：

```java
package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;
import com.echoes.web.testsupport.MediaTestFixtures;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LocalImageTransformerTest {

    private final LocalImageTransformer transformer = new LocalImageTransformer();

    @TempDir
    Path dir;

    private Path write(String name, byte[] bytes) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, bytes);
        return p;
    }

    @Test
    void 应把大图等比缩到长边上限() throws IOException {
        Path source = write("src.jpg", MediaTestFixtures.jpeg(2000, 1000));
        Path target = dir.resolve("out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(512))).isTrue();

        BufferedImage image = ImageIO.read(target.toFile());
        assertThat(image.getWidth()).isEqualTo(512);
        assertThat(image.getHeight()).isEqualTo(256);
    }

    @Test
    void 派生图应显著小于源图() throws IOException {
        byte[] original = MediaTestFixtures.jpeg(2000, 1000);
        Path source = write("src.jpg", original);
        Path target = dir.resolve("out.jpg");

        transformer.transform(source, target, new ImageTransform(512));

        assertThat(Files.size(target)).isLessThan(original.length);
    }

    @Test
    void 解不开的源应返回false且不留下半成品() throws IOException {
        Path source = write("fake.mp4", MediaTestFixtures.fakeVideo());
        Path target = dir.resolve("out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(512))).isFalse();
        assertThat(Files.exists(target)).isFalse();
    }

    @Test
    void 目标目录不存在时应自动建出来() throws IOException {
        Path source = write("src.jpg", MediaTestFixtures.jpeg(800, 600));
        Path target = dir.resolve("a/b/c/out.jpg");

        assertThat(transformer.transform(source, target, new ImageTransform(256))).isTrue();
        assertThat(Files.isRegularFile(target)).isTrue();
    }
}
```

在 `StorageKeysTest.java` 顶部补 `import com.echoes.web.domain.model.media.ImageTransform;`，并在最后一个 `}` 之前追加：

```java
    @Test
    void 封面帧键应单独一棵树且固定jpg() {
        assertThat(StorageKeys.poster(12L, HASH)).isEqualTo("posters/12/6b/ba/" + HASH + ".jpg");
    }

    @Test
    void 派生图键应同时区分源对象与处理参数() {
        String source = StorageKeys.original(12L, HASH, "jpg");

        String small = StorageKeys.derived(source, new ImageTransform(256));
        String large = StorageKeys.derived(source, new ImageTransform(512));

        assertThat(small).startsWith("derived/").isNotEqualTo(large);
        assertThat(large).contains("512");
    }

    @Test
    void 同源同参数的派生键应稳定可复现() {
        String source = StorageKeys.original(12L, HASH, "jpg");

        assertThat(StorageKeys.derived(source, new ImageTransform(512)))
                .isEqualTo(StorageKeys.derived(source, new ImageTransform(512)));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web test "-Dtest=StorageKeysTest,LocalImageTransformerTest"`
Expected: 编译失败，找不到 `StorageKeys.poster` / `StorageKeys.derived` / `LocalImageTransformer`。

- [ ] **Step 3: 扩展 StorageKeys**

在 `StorageKeys.java` 中，`ORIGINAL_PREFIX` 旁补两个前缀常量并新增两个方法（其余原样）：

```java
    private static final String POSTER_PREFIX = "posters";
    private static final String DERIVED_PREFIX = "derived";

    /** 客户端上传的封面帧：视频与 HEIC 的缩略图来源，Java 解不开它们的原文件。 */
    static String poster(Long ownerId, String contentHash) {
        return build(POSTER_PREFIX, ownerId, contentHash, THUMBNAIL_EXTENSION);
    }

    /**
     * 按需派生图的缓存位置。
     *
     * <p>键里同时含源对象键与处理参数——换个尺寸必须是另一个文件，否则会读到旧图。
     * 源对象键本身内容寻址，所以源变了派生键也跟着变，不存在陈旧缓存。
     */
    static String derived(String sourceObjectKey, ImageTransform transform) {
        Assert.hasText(sourceObjectKey, "sourceObjectKey 不能为空");
        Assert.notNull(transform, "transform 不能为空");
        return "%s/%d/%s.%s".formatted(DERIVED_PREFIX, transform.getMaxEdge(),
                sourceObjectKey.replace('/', '_'), THUMBNAIL_EXTENSION);
    }
```

并补 import `com.echoes.web.domain.model.media.ImageTransform`。

- [ ] **Step 4: 写 LocalImageTransformer**

`infrastructure/storage/LocalImageTransformer.java`：

```java
package com.echoes.web.infrastructure.storage;

import com.echoes.web.domain.model.media.ImageTransform;

import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 本地按需派生图。
 *
 * <p>对象存储的图片处理服务是「首次请求时处理、之后走缓存」，这里做同一件事。
 *
 * <p><b>只产出第二份文件，永远不碰原图</b>——「原图原样、不压缩」是硬约束。
 *
 * <p>解不开源图时返回 {@code false} 而不是抛异常。这不是罕见分支：iPhone 默认拍的
 * HEIC 与所有视频，Java 的 ImageIO 都解不开，调用方据此回退到客户端上传的封面帧。
 */
@Slf4j
class LocalImageTransformer {

    private static final String OUTPUT_FORMAT = "jpg";
    private static final double OUTPUT_QUALITY = 0.8;

    /** @return 成功 true；源图无法解码 false（不留下任何半成品文件） */
    boolean transform(Path source, Path target, ImageTransform transform) {
        Path temp = null;
        try {
            Files.createDirectories(target.getParent());
            // 先写临时文件再原子改名：并发请求同一张派生图时不会读到写了一半的文件
            temp = Files.createTempFile(target.getParent(), ".derived-", ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                Thumbnails.of(source.toFile())
                        .size(transform.getMaxEdge(), transform.getMaxEdge())
                        .keepAspectRatio(true)
                        .outputFormat(OUTPUT_FORMAT)
                        .outputQuality(OUTPUT_QUALITY)
                        .toOutputStream(out);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception ex) {
            log.debug("生成派生图失败，调用方应回退到封面帧: {}", ex.toString());
            deleteQuietly(temp);
            return false;
        }
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("清理派生图临时文件失败: {}", path, ex);
        }
    }
}
```

- [ ] **Step 5: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web test "-Dtest=StorageKeysTest,LocalImageTransformerTest"`
Expected: `Tests run: 12, Failures: 0, Errors: 0`。

- [ ] **Step 6: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(storage): 新增封面帧/派生图存储键与本地按需 resize 缓存"
```

---

## Task 3: 数据库迁移与实体（多存储 + 上传票据）

**Files:**
- Create: `src/main/resources/db/migration/V3__multi_provider_storage.sql`
- Modify: `domain/model/media/MediaItem.java`
- Create: `domain/model/media/MediaUploadTicket.java`、`UploadTicketStatus.java`、`ObjectPurpose.java`
- Create: `domain/repository/MediaUploadTicketRepository.java`
- Create: `infrastructure/persistence/MediaUploadTicketJpaRepository.java`、`MediaUploadTicketRepositoryImpl.java`
- Modify: `testsupport/DatabaseCleaner.java`
- Test: `infrastructure/persistence/MediaUploadTicketRepositoryIT.java`

**Interfaces:**
- Produces:
  - `MediaItem` 新增 `storageProvider`(String) / `posterProvider`(String)，`thumbnailKey` → `posterKey`
  - `ObjectPurpose` 枚举 `ORIGINAL` / `POSTER`；`UploadTicketStatus` 枚举 `PENDING` / `COMMITTED`
  - `MediaUploadTicket` 实体：`ownerId` / `storageProvider` / `objectKey` / `contentHash` / `purpose` / `status` / `expiresAt`
  - `MediaUploadTicketRepository`：`save(MediaUploadTicket)`、`findByStorageProviderAndObjectKey(String, String)`、`findOrphans(Instant before, int limit)`、`deleteAll()`

**SQL：**

```sql
-- 一个对象存在哪个存储里，必须逐行记录：切换 provider 后存量行仍要能读出来
ALTER TABLE media_item ADD COLUMN storage_provider VARCHAR(32) NOT NULL DEFAULT 'local';
ALTER TABLE media_item ADD COLUMN poster_provider  VARCHAR(32);
ALTER TABLE media_item RENAME COLUMN thumbnail_key TO poster_key;
UPDATE media_item SET poster_provider = 'local' WHERE poster_key IS NOT NULL;

COMMENT ON COLUMN media_item.storage_provider IS '原文件所在存储；读取时按它分发，不看全局配置';
COMMENT ON COLUMN media_item.poster_key IS '客户端上传的封面帧对象键；仅视频与 HEIC 需要，为空表示没有';
COMMENT ON COLUMN media_item.poster_provider IS '封面帧所在存储；为空表示没有封面帧';

-- 直传会产生孤儿对象（申请了 URL、传了字节、从没提交），靠这张表能查出来
CREATE TABLE media_upload_ticket
(
    id               BIGSERIAL PRIMARY KEY,
    owner_id         BIGINT       NOT NULL REFERENCES user_account (id),
    storage_provider VARCHAR(32)  NOT NULL,
    object_key       VARCHAR(512) NOT NULL,
    content_hash     VARCHAR(64)  NOT NULL,
    purpose          VARCHAR(16)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    expires_at       TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    -- 重复申请同一内容是常态（客户端重试），做成幂等更新而不是插重复行
    CONSTRAINT uk_media_upload_ticket_object UNIQUE (storage_provider, object_key)
);
CREATE INDEX idx_media_upload_ticket_orphan ON media_upload_ticket (status, expires_at);

COMMENT ON TABLE media_upload_ticket IS '直传票据；PENDING 且已过期的即孤儿对象，可安全清理';
COMMENT ON COLUMN media_upload_ticket.purpose IS 'ORIGINAL=原文件, POSTER=封面帧';
COMMENT ON COLUMN media_upload_ticket.status IS 'PENDING=已签发未提交, COMMITTED=已入库';
```

`DEFAULT 'local'` 让存量行自动归位，之后可以留着这个默认值——新代码总是显式赋值。

**验收**：`MediaUploadTicketRepositoryIT` 覆盖 —— 保存后能按 `(provider, objectKey)` 查出；同一 `(provider, objectKey)` 重复保存走更新而不是插入第二行；`findOrphans` 只返回 `PENDING` 且已过期的、不返回 `COMMITTED` 的；`MediaItemRepositoryIT` 原有 8 个用例在改名后全绿。`DatabaseCleaner` 的 TRUNCATE 列表加上 `media_upload_ticket`。

- [ ] Step 1 写失败的 IT → Step 2 跑确认失败 → Step 3 写 SQL 与实体 → Step 4 写仓储接口与实现 → Step 5 改 `DatabaseCleaner` → Step 6 `.\mvnw.cmd clean verify` 全绿 → Step 7 提交 `feat(media): 逐行记录对象所在存储并新增直传票据表`

---

## Task 4: 端口重构、存储注册表与本地实现

**Files:**
- Rewrite: `domain/port/MediaStorage.java`；Create: `domain/port/ObjectGateway.java`
- Create: `domain/model/media/UploadTarget.java`、`StoredObject.java`、`MediaObjectContent.java`；Delete: `StagedContent.java`
- Rewrite: `infrastructure/storage/LocalFileSystemMediaStorage.java` → `LocalMediaStorage.java`
- Create: `application/media/MediaStorageRegistry.java`
- Test: `infrastructure/storage/LocalMediaStorageTest.java`、`application/media/MediaStorageRegistryTest.java`

```java
// domain/port/MediaStorage.java
public interface MediaStorage {
    /** 本实现的名字，与 media_item.storage_provider 取值一致（如 "local"、"oss"）。 */
    String provider();

    UploadTarget issueUpload(Long ownerId, String contentHash, String extension,
                             String contentType, ObjectPurpose purpose);

    String issueDownloadUrl(String objectKey);

    /** 该实现能为这个对象产出缩略图就返回 URL，否则 empty（调用方回退到封面帧）。 */
    Optional<String> issueThumbnailUrl(String objectKey, int maxEdge);

    /** 校验对象确已上传且内容哈希相符；未传完抛 OBJECT_NOT_UPLOADED。 */
    StoredObject requireUploaded(String objectKey, String expectedHash);

    Resource load(String objectKey);
}

// domain/port/ObjectGateway.java —— 仅当字节由本服务托管时实现
public interface ObjectGateway {
    void verify(SignedObjectRequest request);
    StoredObject receive(String objectKey, InputStreamSource content);
    MediaObjectContent read(String objectKey, ImageTransform transform);
}
```

`MediaStorageRegistry`（`application/media/`，`@Service`）：构造注入 `List<MediaStorage>` 与 `StorageProperties`，暴露：
- `MediaStorage current()` —— 取配置开关 `echoes.storage.provider` 指的那个。**所有新上传走它**。
- `MediaStorage of(String provider)` —— 按行上记录的 provider 取。**所有读取走它**，未知 provider 抛 `UNKNOWN_PROVIDER`。

启动时校验开关指向的实现确实存在，配错了直接启动失败而不是运行时才炸。

`LocalMediaStorage implements MediaStorage, ObjectGateway`，`provider()` 返回 `"local"`。`receive` 边写暂存边算 SHA-256，与键内哈希不符则抛 `MEDIA_4003` 且不落盘。`issueThumbnailUrl` 对本地可解码格式返回带 `process` 的 URL，对视频/HEIC 返回 empty。

**验收**：`LocalMediaStorageTest`（`@TempDir`）—— 自签的上传 URL 能被自己校验通过；`receive` 收到与键内哈希不符的字节抛 `MEDIA_4003` 且目标不存在；`read` 带 transform 首次生成、二次命中缓存（`derived/` 下文件数不增）；越出根目录的键抛 `STORAGE_3001`；`issueDownloadUrl` 以配置的 `publicBaseUrl` 开头。`MediaStorageRegistryTest` —— 按名字取到对应实现；未知名字抛 `STORAGE_3006`；`current()` 取到开关指定的那个。

---

## Task 5: 申请上传票据 `POST /api/media/uploads`

`UploadTicketRequest`（`contentHash` `@Pattern` 64 位 hex 必填、`filename` 必填、`fileSize` `@Positive`、`needPoster` 布尔）→ `UploadTicketResponse`（`alreadyExists` / `item` / `objectKey` / `upload` / `posterUpload`）。

流程：解析扩展名 → 查 `(owner, hash)` 命中则直接返回 `alreadyExists=true` → 否则 `registry.current().issueUpload(...)`，并 **upsert 一条 `PENDING` 票据**（`needPoster` 时再来一条 POSTER 票据）。

**验收**：`MediaUploadTicketIT` —— 新内容返回可用上传 URL 且库里多一条 PENDING 票据；已备份内容返回 `alreadyExists=true`、`upload` 为 null、不新增票据；重复申请同一内容只更新票据不新增行；`needPoster=true` 额外下发 `posterUpload`；不支持的扩展名 415；哈希格式非法 400；未登录 401。

## Task 6: 对象端点 `PUT|GET /media/o/**`

`MediaObjectController`（`@ConditionalOnBean(ObjectGateway.class)`）+ `MediaObjectService`。对象键从 `HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE` 截取；PUT 用 `InputStreamSource source = request::getInputStream` 流式接收。`/media/o/**` 加进 `SecurityConstants.PUBLIC_PATHS`——**签名是这里唯一的鉴权**。GET 必须返回 `ResponseEntity<Resource>`，Range 206 与 ETag 304 全靠它。

**验收**：`MediaObjectIT` —— 签名 URL 能 PUT 成功且字节原样；无签名/错签名/过期签名分别 403；下载签名拿去 PUT 403；`?process=resize,512` 返回更小 JPEG 且二次请求命中缓存；`Range: bytes=0-99` 返回 206 + `Content-Range`；`If-None-Match` 返回 304；拿甲的签名去取乙的对象键 403。

## Task 7: 提交入库 `POST /api/media`（JSON）

`MediaCommitRequest` → 复用 `MediaUploadResult`。流程：**校验 objectKey 里的 ownerId 段等于当前用户**（不符 `MEDIA_OBJECT_KEY_MISMATCH` 403，否则能提交别人的对象）→ `registry.current().requireUploaded(objectKey, contentHash)` → 查重 → `mediaMetadataExtractor.extract(storage.load(objectKey))` 取 EXIF → `CapturedAtResolver` 定拍摄时间 → 落库时写入 `storageProvider = registry.current().provider()` → 票据置 `COMMITTED`。**幂等与并发处理原样保留**（`DataIntegrityViolationException` 捕获后回查）。

**验收**：`MediaCommitIT` —— 完整走通「申请→PUT→提交」；重复提交返回 `deduplicated=true` 且不新增行；未 PUT 就提交返回 `STORAGE_3005`；提交别人 ownerId 的对象键 403；EXIF 拍摄时间仍被正确解析；落库行的 `storage_provider` 为 `local`；对应票据变成 `COMMITTED`。

## Task 8: 列表与提交响应下发 URL（按行分发）

`MediaItemView` 去掉 `thumbnailReady`，新增 `originalUrl` 与 `thumbnailUrl`（可为 null，`non_null` 配置下该字段直接不出现）。新增 `MediaItemViewAssembler`（`application/media/`）：

```java
MediaStorage storage = registry.of(item.getStorageProvider());     // ← 按行分发，不看全局配置
String originalUrl = storage.issueDownloadUrl(item.getStorageKey());
String thumbnailUrl = storage.issueThumbnailUrl(item.getStorageKey(), THUMBNAIL_EDGE)
        .or(() -> Optional.ofNullable(item.getPosterKey())
                .flatMap(k -> registry.of(item.getPosterProvider()).issueThumbnailUrl(k, THUMBNAIL_EDGE)))
        .orElse(null);
```

**验收**：`MediaQueryIT` —— 列表项含可直接访问的 `originalUrl`；JPEG 项 `thumbnailUrl` 非空且能取到更小的图；无封面帧的视频项 `thumbnailUrl` 字段不出现；两个用户的 URL 互不通用。**另加一个 `MediaMultiProviderIT`**：手工把某一行的 `storage_provider` 改成一个未注册的名字，列表接口应返回 `STORAGE_3006` 而不是静默给出错误 URL——证明分发真的按行走。

## Task 9: 删除旧接口、文档与端到端验证

删除 `MediaContentController`、`MediaContentService`、`application/media/dto/MediaContent`，以及 `MediaUploadIT`/`MediaContentIT` 里针对 multipart 与 JWT 流式下载的用例（能力已由 Task 6/7 覆盖）。`spring.servlet.multipart` 的 2GB 配置删掉——不再有 multipart 上传。

README 更新：接口表、客户端同步流程（登录 → 查缺 → 申请 URL → PUT → 提交）、新环境变量、以及一节**「将来接对象存储要动哪些文件」**：新增 `OssMediaStorage implements MediaStorage`（不实现 `ObjectGateway`）+ `StorageProperties.Oss` 配置段 + 把 `provider` 改成 `oss`，**其余一律不动**。

---

## 验证

1. **全量测试**：`.\mvnw.cmd clean verify` → `BUILD SUCCESS`，`ArchitectureTest` 11 条规则全绿。

2. **端到端走通对象存储形态的闭环**（起服务后）：登录 → `POST /api/media/uploads` 拿 URL → `curl -X PUT --data-binary @real_photo.jpg "<upload.url>"` → `POST /api/media` 提交 → **不带任何 Authorization 头**直接 `curl "<originalUrl>" -o dl.jpg`，SHA-256 必须与上传前完全一致（原图保真 + URL 自带鉴权同时验证）→ `curl "<thumbnailUrl>"` 得到更小 JPEG，再请求一次确认 `data/media/derived/` 下未新增文件（命中缓存）→ `Range: bytes=0-99` 得 206 → `If-None-Match` 得 304 → 篡改 `sig` 或把 `expires` 改大得 403 → 换成别人的 objectKey 得 403。

3. **确认「改一个配置就换源」真的成立**：把 `echoes.storage.local.public-base-url` 改成 `https://cdn.example.com`，重启后 `GET /api/media` 返回的 `originalUrl`/`thumbnailUrl` 必须**全部**以该域名开头，且**响应的 JSON 结构一个字段都没变**——这就是将来在本服务前挂 CDN 时前端无感的证据。改回原值。

4. **确认开关本身有效**：把 `echoes.storage.provider` 改成一个不存在的值（如 `oss`，此时还没有 OSS 实现），重启应**直接启动失败并明确报出「未知的存储 provider」**，而不是跑起来之后在第一次上传时才炸。改回 `local`。

5. **确认切换后老照片不裂**（这是加 `storage_provider` 列的全部意义）：
   ```sql
   -- 模拟「开关已翻到 oss、但这行是切换前上传的」
   UPDATE media_item SET storage_provider = 'local' WHERE id = 1;
   ```
   在 `provider: local` 下调 `GET /api/media`，该行的 URL 正常可访问。再手工把某行改成 `storage_provider='oss'`，该行应返回 `STORAGE_3006` 而**其余行不受影响**——证明读取确实按行分发，一行坏不会拖垮整个列表。改回 `local`。

6. **数据库结构符合预期**：
   ```powershell
   wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -d echoes_of_time_test -c '\d media_item' -c '\d media_upload_ticket'"
   ```
   期望：`media_item` 多出 `storage_provider`(NOT NULL) 与 `poster_provider`，`thumbnail_key` 已改名 `poster_key`，原索引与唯一约束不变；`media_upload_ticket` 具备唯一约束 `uk_media_upload_ticket_object` 与索引 `idx_media_upload_ticket_orphan`。

7. **孤儿对象可查**：申请一次上传但不提交，等票据过期（把 `upload-url-ttl` 临时调成 `1s`），执行
   `SELECT object_key FROM media_upload_ticket WHERE status='PENDING' AND expires_at < now();`
   应能查到该对象键。

---

## 风险与边界

- **签名 URL 泄漏即等于内容泄漏**（在有效期内）。这是对象存储/CDN 的固有取舍；`download-url-ttl` 默认 6h 是在「翻相册不断链」与「泄漏窗口」之间取的平衡。
- **服务端不再看见字节**：本地实现在 `receive` 时边写边算并与键内哈希比对，仍能挡住弱网传坏的文件；**将来 OSS 实现必须改用 OSS 返回的 ETag/校验和做同样的事，不能省**——「传坏的文件被记成已备份」会让用户删掉手机原件后真丢数据。
- **切换 provider 后新旧对象长期共存**，两边的连接信息都要一直配着。想彻底下线某个存储，需要先写迁移工具把存量对象搬过去并改写 `storage_provider`——本次不做，但表结构已经为它留好位置（一条 SQL 就能查出还剩多少行在老存储）。
- **孤儿对象只查不清**：本次建表与写记录，不写定时清理。删数据的动作应当由人确认后再上，留到迭代四的存储治理。
- **`derived/` 会随尺寸种类增长**，`ImageTransform.MAX_EDGE_LIMIT` 挡住了任意尺寸刷爆磁盘的路径。
- **旧的 `thumbnails/` 目录成为孤儿**（改名迁移后不再被引用）。内容寻址、体积小，不做清理。
- **本次不做**：不写 OSS/S3 实现、不引 SDK、不改客户端、不写迁移工具与清理任务、不动分层结构与 `echoes-common`。
```
