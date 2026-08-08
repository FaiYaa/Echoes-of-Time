# 后端目录结构重构：改为 DDD 四层 Implementation Plan

## Context

迭代一 MVP 后端功能已交付（12 次提交，145 个测试全绿，端到端验证通过），但**代码的物理组织方式不可接受**。当前是 package-by-feature 平铺：`com.echoes.web.media` 一个包里塞了 17 个文件——2 个 Controller、3 个 Service、Repository、实体、3 个枚举、错误码、常量，还混着 5 个纯工具类。

这个布局源自工程原有的 README 约定第 1 条（"Controller / Service / Repository / Entity / DTO / ErrorCode 放在一起"），本次迭代沿用了它。用户判定该约定本身不合理，要求改为分层清晰、有规范、可长期维护的结构。**README 约定随之作废重写。**

除分层问题外，review 还发现 5 处与分层无关的真实错放：

| 问题 | 现状 | 危害 |
|------|------|------|
| `AdminAccountInitializer` 放在 `config/` | 它是启动时建管理员账号的**业务动作**，不是配置 | 造成 `config` → `user` 的反向依赖 |
| 4 个 `@ConfigurationProperties` 全挤在 `config/` | `MediaProperties`/`StorageProperties` 的唯一使用者在 `media/`、`storage/` | 配置与被配置者分居两地，改一处要跨目录找 |
| `MediaContent` 放在 `dto/` | 它包着 `Resource`，永不参与序列化 | 名不副实，误导后来者 |
| 值对象放置不一致 | `MediaMetadata` 在 `media/`，`MediaContent` 在 `media/dto/` | 同类事物两个位置 |
| 测试脚手架不一致 | `MediaTestFixtures`/`MediaIntegrationTestSupport` 混在测试里，`DatabaseCleaner` 在 `support/` | 找不到、易重复造 |

**目标**：纯结构重构，**零行为变更**。对外 HTTP 契约、数据库 schema、配置项全部不变；145 个测试必须原样全绿。

**已确认的设计选择**（用户拍板）：
1. **DDD 四层**，`interfaces` / `application` / `domain` / `infrastructure`
2. **分层在外**，feature 在每层内部分子包
3. **务实型领域模型**：`domain/model` 直接带 JPA 注解，不做双模型 + 转换器
4. **Service 不拆接口 + Impl**，保持单类

---

## 目标结构

```
com.echoes.web
├── EchoesOfTimeApplication.java
│
├── interfaces/rest/                     ← 只有 Controller 与 Web 层适配
│   ├── auth/AuthController
│   ├── user/UserController
│   ├── media/{MediaController, MediaContentController}
│   └── support/{CurrentUserId, CurrentUserIdArgumentResolver}
│
├── application/                         ← 应用服务 + 它们的出入参模型
│   ├── auth/AuthService
│   │   └── dto/{LoginRequest, LoginResponse}
│   ├── user/{UserService, AdminAccountInitializer, AdminProperties}
│   │   └── dto/{CreateUserRequest, UserProfile}
│   └── media/{MediaUploadService, MediaQueryService, MediaContentService}
│       └── dto/{MediaItemView, MediaPage, MediaUploadResult,
│                SyncCheckRequest, SyncCheckResponse, MediaContent}
│
├── domain/                              ← 无框架依赖（JPA 注解除外）
│   ├── model/
│   │   ├── user/{UserAccount, UserRole}
│   │   └── media/{MediaItem, MediaKind, CapturedAtSource,
│   │              MediaMetadata, MediaCursor, StagedContent, MediaConstants}
│   ├── repository/{UserAccountRepository, MediaItemRepository}   ← 纯抽象接口
│   ├── service/{CapturedAtResolver, MediaTypeResolver}           ← 纯领域规则
│   ├── port/{MediaStorage, MediaMetadataExtractor, ThumbnailGenerator}  ← 出站端口
│   └── error/{AuthErrorCode, UserErrorCode, MediaErrorCode, StorageErrorCode}
│
└── infrastructure/                      ← 所有技术实现
    ├── persistence/{UserAccountJpaRepository, UserAccountRepositoryImpl,
    │                MediaItemJpaRepository, MediaItemRepositoryImpl}
    ├── storage/{LocalFileSystemMediaStorage, StorageKeys, StorageProperties}
    ├── media/{ExifMediaMetadataExtractor, ThumbnailatorThumbnailGenerator,
    │          MediaProperties}
    ├── security/{SecurityUser, DbUserDetailsService, JwtTokenService,
    │             SecurityUtils, JwtProperties, JwtConfig, SecurityConfig,
    │             RestAuthenticationEntryPoint, RestAccessDeniedHandler,
    │             SecurityResponseWriter}
    └── config/WebConfig
```

### 三条定位规则（写进 README，取代原第 1 条）

1. **DTO 一律放 `application/<feature>/dto/`**，不放 `interfaces/`。
   理由已实测确认：应用服务既**返回** DTO（`AuthService.login` → `LoginResponse`）又**接收** DTO（`UserService.createAccount(CreateUserRequest)`）。DTO 若放 interfaces 层，`application` 就会依赖 `interfaces`，依赖箭头反了。放 application 后方向是 `interfaces → application → domain`，干净。
2. **`@ConfigurationProperties` 与它配置的东西同包**（`JwtProperties` 进 `infrastructure/security/`，`StorageProperties` 进 `infrastructure/storage/`…）。`@ConfigurationPropertiesScan("com.echoes")` 已在启动类上，放哪都能被扫到。
3. **错误码集中在 `domain/error/`**。它们是对外发布的契约的一部分，集中一处才能一眼看全「系统有哪些错误码」。

### 为什么 `echoes-common` 不动

它是独立 Maven 模块，装的是与业务无关的技术设施（`ApiResponse`、`ErrorCode` 契约、`BusinessException`、`GlobalExceptionHandler`、`BaseEntity`、校验基建），已按技术职责分包且内部一致。DDD 分层描述的是**业务应用内部**的依赖方向，对一个横切工具库不适用。强行套四层只会制造无意义的空目录。

---

## 关键改动（非纯移动的部分）

### 1. 仓储：领域接口 + 基础设施实现

`domain/repository/MediaItemRepository` 变成**纯抽象接口**（不 extends `JpaRepository`），Spring Data 接口下沉到 infrastructure：

```java
// domain/repository/MediaItemRepository.java —— 领域只声明需要什么
public interface MediaItemRepository {
    MediaItem save(MediaItem item);
    Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash);
    Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId);
    Set<String> findExistingHashes(Long ownerId, Collection<String> hashes);
    List<MediaItem> findFirstPage(Long ownerId, int limit);
    List<MediaItem> findAfterCursor(Long ownerId, Instant capturedAt, Long id, int limit);
    long count();
    void deleteAll();
}

// infrastructure/persistence/MediaItemJpaRepository.java —— Spring Data 细节
interface MediaItemJpaRepository extends JpaRepository<MediaItem, Long> { /* 现有 @Query 原样搬来 */ }

// infrastructure/persistence/MediaItemRepositoryImpl.java —— 适配
@Repository @RequiredArgsConstructor
class MediaItemRepositoryImpl implements MediaItemRepository { /* 委托，int limit → Limit.of(limit) */ }
```

`Limit` 是 Spring Data 类型，不能出现在领域接口签名里 → 领域接口收 `int limit`，实现层转换。同理 `Sort` 不外泄（`UserAccountRepository.findAllOrderById()` 直接表达意图）。

`count()`/`deleteAll()` 只有测试在用，但放接口里比让测试绕过领域层更干净。

### 2. 两个新出站端口（与已有的 `MediaStorage` 对称）

`MediaMetadataExtractor` 与 `ThumbnailGenerator` 目前是直接被应用层调用的具体类，内部绑死 metadata-extractor / Thumbnailator。`MediaStorage` 早已是「接口 + 实现」，把这两个也补齐，三个出站端口形态一致：

- `domain/port/MediaMetadataExtractor`（接口，签名不变）← `infrastructure/media/ExifMediaMetadataExtractor`
- `domain/port/ThumbnailGenerator`（接口，签名不变）← `infrastructure/media/ThumbnailatorThumbnailGenerator`
- `domain/port/MediaStorage`（接口，原样搬）← `infrastructure/storage/LocalFileSystemMediaStorage`

**保留原接口名**，只给实现类加技术前缀，把改动面压到最小。

⚠️ 端口签名里出现了 Spring 的 `InputStreamSource`/`Resource`。严格 DDD 会嫌弃，但换掉它意味着自造一套流抽象，纯属为洁癖付费。**保持现状**，在 ArchUnit 规则里对 `org.springframework.core.io` 开白名单，并在 README 注明这是有意的例外。

### 3. ArchUnit 守卫（让分层真正生效）

只靠目录约定，三个月后必然被破坏。加一个 `ArchitectureTest`（`echoes-web` 测试作用域引入 `com.tngtech.archunit:archunit-junit5`），强制：

- `domain` 不得依赖 `application` / `interfaces` / `infrastructure`
- `domain` 不得依赖 `org.springframework.data`、`org.springframework.web`、`jakarta.servlet`
- `application` 不得依赖 `interfaces`、不得依赖 `infrastructure`
- `interfaces` 不得依赖 `infrastructure.persistence`
- Controller 只能在 `interfaces.rest`，`@Entity` 只能在 `domain.model`，`@Repository` 实现只能在 `infrastructure.persistence`
- 无循环依赖

这是「有规范」从文档变成构建门禁的唯一办法。它会在 `mvn test` 阶段跑（不需要数据库）。

### 4. 测试脚手架归位

`MediaTestFixtures`、`MediaIntegrationTestSupport`、`DatabaseCleaner` 三个全部移到 `com.echoes.web.testsupport/`，改为 `public`（跨包后包级私有不够用）。测试类本身镜像主代码结构摆放。

---

## 执行顺序

必须**自底向上**，每一步做完都是可编译、测试全绿的完整状态，绝不留中间破损态。每步一次提交。

| # | 步骤 | 内容 |
|---|------|------|
| 1 | domain 层 | 建 `domain/{model,repository,service,port,error}`，搬实体/枚举/值对象/领域规则/错误码；`MediaItemRepository`、`UserAccountRepository` 改为纯抽象接口 |
| 2 | infrastructure 层 | 建 `persistence`（含两个 `*JpaRepository` + `*RepositoryImpl`）、`storage`、`media`（两个适配器）、`security`、`config`；properties 就近安置 |
| 3 | application 层 | 搬 5 个 Service + 全部 DTO；`AdminAccountInitializer` + `AdminProperties` 从 `config/` 移入 `application/user/` |
| 4 | interfaces 层 | 搬 4 个 Controller；`@CurrentUserId` 与解析器移入 `interfaces/rest/support/` |
| 5 | 测试重组 | 测试类镜像新结构；三个脚手架类并入 `testsupport/` |
| 6 | 守卫与文档 | 加 ArchUnit 依赖与 `ArchitectureTest`；重写 README「模块」「写新业务时的约定」两节 |

**逐步验证**：第 1-5 步每步跑 `.\mvnw.cmd clean verify`，必须 `Tests run: 75`（单测，含 26 common）+ `Tests run: 70`（IT），全 0 失败。第 6 步 ArchUnit 会让单测数增加。

---

## 验证

1. **测试全绿且数量不减**
   ```powershell
   .\mvnw.cmd clean verify
   ```
   期望：`BUILD SUCCESS`；echoes-common 26 单测、echoes-web 49 单测（+ArchUnit）、70 个 IT，失败与错误均为 0。

2. **确认零行为变更 —— 对外契约必须逐字节一致**
   起服务后重跑迭代一验收里最关键的几条（完整 16 步见 git 历史中的端到端记录）：
   ```powershell
   .\mvnw.cmd -pl echoes-web spring-boot:run
   ```
   - `POST /api/auth/login` → 拿到 token
   - `POST /api/users`（管理员）→ 建号成功；普通用户调用 → 403
   - `POST /api/media` 传同一文件两次 → 第二次 `deduplicated=true`，`media_item` 仍只有一条
   - `GET /api/media` → 按 `capturedAt` 倒序，老照片在历史位置
   - `GET /api/media/{id}/original` → 下载后 SHA-256 与上传前**完全一致**（原图保真）
   - `Range: bytes=0-99` → `206` + `Content-Range: bytes 0-99/<总长>`
   - 带 `If-None-Match` → `304`
   - 换账号取他人媒体 → `404 / MEDIA_4005`

3. **确认分层守卫真的会拦人**（否则等于没加）
   临时在 `domain/model/media/MediaItem.java` 里加一行 `import org.springframework.web.bind.annotation.RestController;` 并引用它，跑 `.\mvnw.cmd -pl echoes-web test`，**必须** 因 ArchUnit 规则失败；确认后回滚该行。

4. **确认数据库无改动**
   ```powershell
   wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -d echoes_of_time_test -c '\d media_item'"
   ```
   期望：表结构、索引 `idx_media_item_owner_captured`、唯一约束 `uk_media_item_owner_hash` 与重构前完全相同。本次**不新增任何 Flyway 迁移脚本**——纯代码搬家，schema 一个字符都不该变。

---

## 风险与边界

- **实体包名变化不影响数据库**：JPA 用 `@Table(name = "media_item")` 显式指定表名，与 Java 包名无关。schema 不动，无需新迁移脚本。
- **`@ComponentScan` / `@ConfigurationPropertiesScan` 覆盖范围不变**：启动类上是 `scanBasePackages = "com.echoes"`，所有新包都在其下。
- **`spring.jpa` 实体扫描**：Boot 默认从启动类所在包递归扫描，`com.echoes.web.domain.model.**` 在范围内。若第 1 步后启动报「Not a managed type」，说明扫描没覆盖到，需在启动类补 `@EntityScan`——先跑再说，不预先加。
- **本次不做的事**：不改任何 HTTP 路径、不改 JSON 字段名、不改错误码取值、不改数据库、不加新功能、不动 `echoes-common`、不拆 Maven 模块。
