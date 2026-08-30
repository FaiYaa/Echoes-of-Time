# Echoes of Time

自建私人相册系统后端。产品需求见 `spec/`，实现方案见 `plan/`。

## 技术栈

Spring Boot 4.1.0 · Java 21 · Maven 多模块 · Spring Data JPA + Flyway · PostgreSQL 16 · Spring Security 7（JWT）

## 模块

| 模块 | 职责 |
|------|------|
| `echoes-common` | 与业务无关的公共组件：统一响应体、错误码契约、业务异常、全局异常拦截、参数校验基建、JPA 实体基类、常量 |
| `echoes-web` | 业务应用，内部按 DDD 四层组织 |

`echoes-common` 是横切工具库，按技术职责分包，**不套四层**——分层描述的是业务应用内部的依赖方向，对工具库不适用。

## 分层约定

`echoes-web` 按 **DDD 四层** 组织，分层在外、feature 在每层内分子包：

```
com.echoes.web
├── interfaces/rest/     只有 Controller 与 Web 适配（@CurrentUserId 等）
├── application/         应用服务（用例编排、事务边界）+ 它们的出入参 DTO
├── domain/              model / repository / service / port / error
└── infrastructure/      persistence / storage / media / security / config
```

**依赖方向：`interfaces → application → domain ← infrastructure`。** domain 是圆心，谁都能依赖它，它谁都不依赖。

这不是靠自觉——`ArchitectureTest`（ArchUnit）会在 `mvn test` 阶段把违规的构建打红。

### 定位规则

| 放什么 | 放哪 | 为什么 |
|--------|------|--------|
| Controller | `interfaces/rest/<feature>/` | — |
| **DTO（出参与入参都是）** | `application/<feature>/dto/` | 应用服务既返回 DTO 又接收 DTO；放 interfaces 会让 application 反向依赖 interfaces |
| 应用服务 | `application/<feature>/` | 不拆接口 + Impl，单实现拆接口只是噪音 |
| 实体、枚举、值对象 | `domain/model/<feature>/` | — |
| 仓储**接口** | `domain/repository/` | 纯抽象，签名里不许出现 `Limit`/`Sort`/`Page` 等 Spring Data 类型 |
| 仓储**实现** | `infrastructure/persistence/` | `*JpaRepository`（包级私有）+ `*RepositoryImpl` 适配 |
| 纯领域规则 | `domain/service/` | 如 `CapturedAtResolver`、`MediaTypeResolver` |
| 出站端口 | `domain/port/` | `MediaStorage`、`ObjectGateway`、`MediaMetadataExtractor`、`CredentialAuthenticator`、`AccessTokenIssuer` |
| 端口实现 | `infrastructure/<技术>/` | 实现类带技术前缀，如 `ExifMediaMetadataExtractor` |
| 错误码 | `domain/error/` | 是对外发布契约的一部分，集中一处才能一眼看全 |
| `@ConfigurationProperties` | 与被配置者同包 | `JwtProperties` 在 `security/`，`StorageProperties` 在 `storage/` |
| 测试脚手架 | `testsupport/` | `DatabaseCleaner`、`MediaTestFixtures`、`MediaIntegrationTestSupport` |

测试类按**被测对象所在层**摆放，与主源码镜像。

### 三处有意保留的例外

领域层本该零框架依赖，本工程为了避免「为洁癖付费」保留了三处，均已在 `ArchitectureTest` 里精确开口而非笼统放行：

1. **`domain/model` 带 JPA 注解** —— 不做「纯 POJO + 持久化实体 + 转换器」的双模型。分层管的是依赖方向，不是「有没有注解」。
2. **`domain/port` 签名里的 `org.springframework.core.io`** —— `Resource` 与 `MultipartFile` 都实现了 `InputStreamSource`，已落盘文件和刚上传的 part 都能直接传入；换成自造流抽象只增加转换代码。
3. **`domain/error` 里的 `HttpStatus`** —— HTTP 状态码是错误码对外契约的一部分（`ErrorCode` 接口要求）。**除错误码之外**，领域层不许出现 `org.springframework.http`，这条由独立规则守着。

## 本地启动

需要一个 PostgreSQL 16（或更高），并建好两个库：

```sql
CREATE DATABASE echoes_of_time;       -- 应用运行
CREATE DATABASE echoes_of_time_test;  -- 集成测试（会被反复清空，务必与上面分开）
```

表结构由 Flyway 自动建，不需要手写 DDL。

默认连接是 `localhost:5432`、账号 `postgres/postgres`，可用 `ECHOES_DB_URL` / `ECHOES_DB_USERNAME` / `ECHOES_DB_PASSWORD` 覆盖。

```bash
# 多模块项目：首次运行需先把 echoes-common 装进本地仓库
./mvnw install -DskipTests
./mvnw -pl echoes-web spring-boot:run
```

没有现成 PostgreSQL 的机器可以用仓库里的 `compose.yaml` 起一个（`docker compose up -d`）；已经有 PG 在 5432 上跑的话不要起它，会撞端口。

默认端口 `8080`，初始管理员账号 `admin` / `admin123456`（首次启动自动创建，请尽快修改）。

媒体文件默认落在项目下的 `data/media`（已 gitignore），生产用 `ECHOES_STORAGE_ROOT` 指到数据盘。

## 跑测试

```bash
./mvnw test      # 单元测试，不依赖外部环境
./mvnw verify    # 额外跑 *IT 集成测试，需要 echoes_of_time_test 库可连
```

**测试分层约定**：不依赖外部环境的用 `*Test` 命名（surefire 执行）；需要数据库的用 `*IT` 命名（failsafe 在 `verify` 阶段执行）。这样 `mvn test` 在任何机器上都能跑通。

集成测试跑在**真实的 PostgreSQL** 上（连接见 `echoes-web/src/test/resources/application-test.yml`，由 failsafe 统一激活 `test` profile，各 IT 无需 `@ActiveProfiles`），不用 Testcontainers——真实数据库能避免 H2 的方言差异，而 Testcontainers 需要构建机能直接访问 Docker 守护进程，这一点在「WSL 里跑 Docker」的 Windows 开发机上并不成立。

因为所有 IT 共享同一个测试库：**不要开启并行测试执行**，并且每个 IT 都要在 `@BeforeEach` 里调 `DatabaseCleaner.clean()`。新增业务表时把表名加进 `DatabaseCleaner` 即可，不要各 IT 自己 `deleteAll()`——表之间有外键，顺序很容易搞错。

> 测试配置必须放 `application-test.yml` 而不是 `application.yml`：同名文件会**遮蔽**主配置（classpath 上 test-classes 在 classes 之前，Spring 只加载第一个 `application.yml`），导致 `echoes.security.jwt.*` 等主配置全部丢失。

## 接口约定

所有接口统一返回：

```json
{ "success": true, "code": "OK", "message": "success", "data": { } }
```

失败时 `success=false`，`code` 为业务错误码，HTTP 状态码与错误语义一致。参数校验失败时 `data` 为「字段名 → 提示语」的对象。

响应体全局配置了 `default-property-inclusion: non_null`，**值为 null 的字段整个不出现**，客户端解析时要容忍字段缺失。

> 例外：`GET /media/o/**` 直接返回二进制流，不包 `ApiResponse`（它要支持 Range 与浏览器缓存）。该接口失败时仍返回统一 JSON。

已有接口：

| 方法 | 路径 | 权限 | 说明 |
|------|------|------|------|
| POST | `/api/auth/login` | 公开 | 登录，返回 JWT（有效期 30 天） |
| POST | `/api/auth/logout` | 登录 | 退出。无状态 JWT，服务端不保存会话，实际是客户端丢弃 token |
| GET | `/api/users/me` | 登录 | 当前登录用户信息 |
| POST | `/api/users` | ADMIN | 创建家庭成员账号（系统无公开注册） |
| GET | `/api/users` | ADMIN | 账号列表 |
| PATCH | `/api/users/me/password` | 登录 | 修改自己的密码，需带原密码。失败码 `USER_2003`（原密码不正确，401）/ `USER_2004`（新旧密码相同，400）。**不做 token 失效**：无状态 JWT 下做单点失效要引入黑名单表，超出本版范围——改完当前设备与其他设备的旧 token 都仍然有效 |
| POST | `/api/media/uploads` | 登录 | **申请上传**：换一个可直接 PUT 的签名 URL；已备份过的内容直接告知无需上传 |
| POST | `/api/media` | 登录 | **提交入库**（JSON）：字节传完后登记这一项，按内容哈希幂等去重 |
| POST | `/api/media/sync/check` | 登录 | 提交一批 SHA-256，返回其中还没备份的 |
| GET | `/api/media` | 登录 | 网格列表，拍摄时间倒序，游标分页；每项带 `originalUrl` / `thumbnailUrl`。可选 `kind=IMAGE\|VIDEO` 按类别筛选，不传即全部；取值非法返回 400 |
| GET | `/api/media/stats` | 登录 | 相册规模：`{total, imageCount, videoCount}`。相册列表页的条目数量与「我的」的已备份数量共用它 |
| PUT | `/media/o/{objectKey}` | **签名** | 直传字节。鉴权靠 URL 上的 `expires`+`sig`，不走 JWT |
| GET | `/media/o/{objectKey}` | **签名** | 取内容，支持 Range 与 ETag；带 `?process=resize,512` 取按需派生图 |
| GET | `/actuator/health` | 公开 | 健康检查 |

### 客户端同步流程

**字节不经过后端**：后端只下发 URL，客户端拿 URL 直接读写存储。客户端不需要知道字节到底存在哪。

1. `POST /api/auth/login` 拿 token（有效期 30 天，一次登录长期有效）。
2. 扫描本机相册，对每一项算 SHA-256，分批（每批 ≤ 500）调 `POST /api/media/sync/check`。
3. 对返回的 `missing` 逐项走**三步上传**：

   **① 申请** `POST /api/media/uploads`
   ```jsonc
   { "contentHash": "<SHA-256>", "filename": "IMG_0001.jpg", "fileSize": 25020,
     "needPoster": false }   // 视频与 HEIC 传 true
   ```
   返回 `alreadyExists=true` 时**直接跳到下一项**，连传都不用传。
   否则拿到 `upload: { url, method, headers, objectKey, expiresAt }`（`needPoster` 时还有 `posterUpload`）。

   **② 直传** 按 `upload.method`（`PUT`）请求 `upload.url`，带上 `upload.headers` 里的头，body 是**原文件裸字节**。
   **不要用 multipart**——对象端点只收裸字节，multipart 请求会被直接拒绝。
   **不要在客户端做任何压缩或转码**，原图保真是硬约束。

   **③ 提交** `POST /api/media`
   ```jsonc
   { "objectKey": "<①返回的 upload.objectKey>", "contentHash": "<SHA-256>", "filename": "IMG_0001.jpg",
     "capturedAt": "2019-05-01T08:30:00Z",      // 可选但强烈建议
     "posterObjectKey": "<②传了封面帧才有，取自 posterUpload.objectKey>" }
   ```
   `capturedAt` 取自 `PHAsset.creationDate` / `MediaStore.DATE_TAKEN`，不传的话老照片可能排到"今天"。

   **封面帧（`needPoster`）**：视频与 iPhone 的 HEIC **必须提供**——服务端的 Java 解不开这两类文件的原文件，
   没有封面帧就不会有缩略图（响应里 `thumbnailUrl` 字段整个不出现，客户端显示占位图）。

4. 中断了、断网了、重装了都不用特殊处理——**下次打开重新走 2、3 步即可**。
   整条流程是幂等的：重复申请不会产生第二条票据，重复提交同一份内容返回 `deduplicated=true`。
5. 浏览：`GET /api/media?size=60` 拿第一页，把响应里的 `nextCursor` 原样回传取下一页。
   `hasMore` 为 false（或 `nextCursor` 字段不出现）即到底。游标对客户端是不透明字符串，不要解析或自行构造。
   每项的 `originalUrl` 与 `thumbnailUrl` **可直接用于 `<img>`/`<video>`**，无需附加任何请求头。
   `thumbnailUrl` 可能整个不出现（无封面帧的视频），客户端要容忍缺失。

## 切换存储（本地 ↔ 对象存储 + CDN）

**一个开关**：`echoes.storage.provider`，改完重启即全面生效。

```yaml
echoes:
  storage:
    provider: local   # local = 本地文件系统；oss = 对象存储 + CDN
```

- **接口格式两种模式完全一致**。客户端只认 URL，不认识 provider 这个概念，切换时一行都不用改。
- **切换后老照片照常显示**：`media_item.storage_provider` 逐行记录了每个对象当初写进了哪个存储，
  读取按行分发，不看全局配置。切换只影响「新上传写哪里」。这一列由后端自动写入，运维不用管。
- 想彻底下线某个存储，需要先把存量对象搬过去并改写该列。查还剩多少行在老存储：
  ```sql
  SELECT storage_provider, count(*) FROM media_item GROUP BY storage_provider;
  ```
- 只想换个域名（例如在本服务前挂 CDN）而不换存储：改 `echoes.storage.local.public-base-url` 即可，
  下发的 URL 会全部换成新域名，**JSON 结构一个字段都不变**。

### 将来接对象存储要动哪些文件

1. 新增 `infrastructure/storage/OssMediaStorage implements MediaStorage`
   —— **不要实现 `ObjectGateway`**。那个端口是给「字节由本服务自己托管」的实现用的，OSS 自己收发字节。
   **`LocalMediaStorage` 必须继续注册为 bean，不能删或改成按开关禁用**：它是 `ObjectGateway` 唯一的实现，
   注册表里留着 `local` 正是为了让存量的 `storage_provider = local` 行还能被 `registry.of("local")`
   读出来——`LocalMediaStorage.issueDownloadUrl` 签出的就是指向 `/media/o/**` 的 URL。切到 `oss` 之后
   `/media/o/**` 不再服务新对象，但仍要服务这些存量对象，直到它们被搬去 OSS 并改写该列为止。
2. 新增 `StorageProperties.Oss` 配置段（endpoint / bucket / ak / sk / cdn 域名）。
3. 把 `echoes.storage.provider` 改成 `oss`。

**其余一律不动**——业务代码、接口契约、客户端全都不用改。
⚠️ 一处不能省：OSS 实现的 `requireUploaded` 必须用 OSS 返回的 ETag/校验和核对内容哈希。
「传坏的文件被记成已备份」会让用户删掉手机原件后真丢数据。

## 安全说明

- `/media/o/**` 在 `SecurityConstants.PUBLIC_PATHS` 里，Spring Security 完全放行，
  **URL 上的签名是唯一的鉴权**。签名覆盖 `{method}
{objectKey}
{transform}
{expires}` 四要素，
  改任何一个都会失效；`objectKey` 里含 `ownerId`，而签名只由后端在确认归属后签发——
  这是无 JWT 场景下用户隔离的落点。
- **两道防「未认证把磁盘写满」的闸，都不能删**：
  `ObjectEndpointMultipartRejectionFilter`（在参数绑定之前拒掉 `/media/o/**` 上的 multipart 请求）
  与 `spring.servlet.multipart.resolve-lazily: true`。二者堵的是同一漏洞的两条不同路径，
  曾实测未认证请求可让服务端落盘 31MB 后才返回 403。
- `echoes.storage.local.signing-secret` **至少 32 字节**，不足会启动即失败。生产务必用环境变量注入。

## 写新业务时的约定

1. **新增 feature**：按上面的「定位规则」在四层里各建一个 `<feature>` 子包，**不要**把 Controller / Service / Entity 堆在同一个包里。写完跑 `mvn test`，`ArchitectureTest` 会告诉你有没有放错。
2. **数据类一律用 Lombok，禁止 `record`**：DTO、值对象、配置属性统一 `@Data + @NoArgsConstructor + @AllArgsConstructor`，访问器一律 `getXxx()` / boolean 的 `isXxx()`，与实体类保持同一种风格。`ArchitectureTest` 有一条规则守着，写了 `record` 构建会直接失败。
3. **错误处理**：抛 `BusinessException(YourErrorCode.XXX)`，不要手写 `ResponseEntity` 返回错误，不要在 Controller 里 try-catch。
4. **错误码**：在 `domain/error/` 下定义枚举实现 `ErrorCode`，编码用 `模块前缀_四位数字`。已用：`AUTH_1xxx`、`USER_2xxx`、`STORAGE_3xxx`、`MEDIA_4xxx`。
5. **参数校验**：DTO 上加 Jakarta Validation 注解，Controller 上加 `@Valid`；复杂规则写自定义注解（参考 `@Username`）；新增/修改规则不同时用 `ValidationGroups`。
6. **返回值**：Controller 直接返回 `ApiResponse.ok(data)`，分页返回 `PageResult.of(page)`；无限滚动列表参考 `MediaPage` 的游标分页。
7. **实体**：继承 `BaseEntity`，主键与审计时间自动具备。
8. **改表结构**：新增 `db/migration/V{n}__xxx.sql`，**不要**改已提交的迁移脚本，也不要开 `ddl-auto: update`。
9. **公开接口**：把路径加进 `SecurityConstants.PUBLIC_PATHS`，不要改 `SecurityConfig`。
10. **接口权限**：方法上加 `@PreAuthorize("hasRole('ADMIN')")`（方法级安全已开启）。
11. **当前登录用户**：Controller 参数写 `@CurrentUserId Long userId`，值来自 JWT 的 `uid` claim，不查库。**每个按用户隔离的查询都必须带这个条件**；查不到自己的资源统一返回 404 而不是 403，避免泄漏资源存在性。
12. **常量放置**：领域约束常量放 `domain/model/<feature>/`（如 `MediaConstants`）；跨 feature 复用的才放 `com.echoes.common.constants`。
13. **访问外部世界**：一律经由 `domain/port/` 下的端口接口，不要在应用层直接依赖 `infrastructure`。存媒体文件用 `MediaStorage`，**存储路径怎么拼是存储实现的内部事务**——端口收语义参数、返回它自己决定的存储键，调用方只负责把键存进实体。换存储实现（迭代四的扩容）只需再写一个 `MediaStorage` 实现。

## 配置

生产部署需注入的环境变量：

| 变量 | 说明 |
|------|------|
| `SPRING_PROFILES_ACTIVE` | 设为 `prod` |
| `ECHOES_DB_URL` / `ECHOES_DB_USERNAME` / `ECHOES_DB_PASSWORD` | 数据库连接 |
| `ECHOES_JWT_SECRET` | JWT 签名密钥，**至少 32 字节随机串** |
| `ECHOES_STORAGE_PROVIDER` | 存储模式开关：`local` / `oss`。见「切换存储」一节 |
| `ECHOES_STORAGE_ROOT` | 媒体文件存放根目录，必须指向容量充足且有备份的磁盘 |
| `ECHOES_STORAGE_PUBLIC_BASE_URL` | 下发给客户端的 URL 前缀。挂 CDN 时改这里 |
| `ECHOES_STORAGE_SIGNING_SECRET` | URL 签名密钥，**至少 32 字节随机串**。这是媒体字节的唯一鉴权 |
| `ECHOES_ADMIN_PASSWORD` | 初始管理员密码（仅首次部署需要） |

## Spring Boot 4 注意事项

本工程用的是 Boot 4.1，与网上多数 3.x 教程有出入，改代码时注意：

- JSON mapper 注入的是 `tools.jackson.databind.json.JsonMapper`（Jackson 3），不是 `com.fasterxml.jackson.databind.ObjectMapper`。
- Spring Security 7 只支持 lambda DSL；`DaoAuthenticationProvider` 只有 `DaoAuthenticationProvider(UserDetailsService)` 一个构造器。
- Boot 4 模块化后，`@AutoConfigureMockMvc` / `@WebMvcTest` 在 `org.springframework.boot.webmvc.test.autoconfigure` 包，需要 `spring-boot-starter-webmvc-test` 依赖。
- `Jwt.getIssuer()` 会强行把 `iss` 转成 `java.net.URL`，而 JWT 规范允许 `iss` 是任意 StringOrURI。本工程的 issuer 是 `echoes-of-time`，读它要用 `getClaimAsString("iss")`。
