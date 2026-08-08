# 迭代一 MVP · 后端 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

## Context

`D:\proje\Echoes-of-Time` 目前是一个**只有地基、没有业务**的 Spring Boot 4.1 多模块工程：`echoes-common`（统一响应体 `ApiResponse`、错误码契约 `ErrorCode`、`BusinessException` + `GlobalExceptionHandler`、校验基建、`BaseEntity`）和 `echoes-web`（登录签发 JWT、`GET /api/users/me`、Flyway `V1__init_user_account.sql`、Testcontainers 测试基建）。相册业务一行都还没写。

`spec/01-iteration-1-mvp.md` 要求交付的闭环是：**登录 → 打开 App 自动补传照片/视频 → 网格浏览 → 大图左右滑动查看**。本次只做**后端**（客户端 App 不在本 plan 范围内），后端必须为这个闭环提供全部能力：

1. 管理员创建家庭成员账号（spec 4.1，目前只有启动时自建的那一个 admin，没有任何建号接口）。
2. 去重检查接口——App 启动后先问"这批内容哪些还没备份"，这是"打开即同步""不重复上传""中断后续传剩余项"三条需求共同的机制底座（spec 4.2）。
3. 原图原样上传接口——不压缩、不转码、字节级一致，并在服务端校验 SHA-256（spec 5「原图保真」+ 4.4「保证最终传全」）。
4. 按**拍摄时间倒序**的网格列表接口 + 缩略图接口——老照片必须落在正确的历史位置，而不是堆在"今天"（spec 3、4.3）。
5. 原图/视频内容读取接口，支持 HTTP Range——大图左右滑动与视频拖拽播放依赖它（spec 4.3）。
6. 内容按用户隔离——每人只能看到自己的（spec 4.1）。

**交付后的验收**：用 curl / Postman 就能完整走通"建号 → 登录 → 查缺 → 上传 → 翻网格 → 取缩略图 → 拉原图（含 Range）"，且换一个账号登录看不到对方任何内容。

**工程化要求**（用户明确提出）：延续现有工程约定——feature 分包、错误码自治、Flyway 管表、TDD、`*Test`/`*IT` 分层、每个 Task 一次提交。新增的存储层要是**可替换的抽象**，为迭代四"存储扩容"预留（spec 00 决策 2）。

**Goal:** 为迭代一 MVP 交付完整的后端能力：账号管理、去重检查、原图上传、按拍摄时间倒序的网格分页、缩略图与原图（含 Range）读取，全部按用户隔离。

**Architecture:** 在现有 `echoes-web` 中新增两个包：`storage/`（跨 feature 的存储基础设施，接口 `MediaStorage` + 本地文件系统实现，内容寻址、暂存-转正两阶段写入）与 `media/`（相册业务 feature，Controller/Service/Repository/Entity/DTO/ErrorCode 同处一包）。上传走一次流式读取：边写暂存文件边算 SHA-256，按 `(owner_id, content_hash)` 唯一约束做幂等去重，命中即直接返回已有记录。缩略图在上传请求内同步生成（Thumbnailator）；客户端可随原文件带一张封面帧 `poster`，服务端一旦收到 `poster` 就一律用它生成缩略图——这同时解决了视频封面与 iPhone HEIC 原图 Java 无法解码的问题。网格用 keyset（游标）分页而非 offset 分页，保证补传插入历史数据时翻页不重不漏。

**Tech Stack:** Spring Boot 4.1.0 · Java 21 · Spring Data JPA + Flyway · PostgreSQL 16 · Spring Security 7（oauth2-resource-server / HMAC JWT）· metadata-extractor 2.19.0（EXIF / MP4 元数据）· Thumbnailator 0.4.20（缩略图）· JUnit 5

## 执行环境（已实测确认）

| 项 | 实际情况 |
|----|----------|
| Java | 21.0.11 LTS ✅ |
| Maven | 3.8.9 ✅（工程带 wrapper，一律用 `.\mvnw.cmd`） |
| git | ✅ 当前分支 `demo`（不是 main，可直接开发） |
| PostgreSQL | **16**，跑在 WSL(Ubuntu-24.04) 里的 Docker 容器 `postgres` 中，映射 `127.0.0.1:5432`，账号 `postgres/postgres`。Windows 侧 `localhost:5432` 可直连 ✅ |
| Docker | ❌ **Windows 侧不可用**（WSL 内的 docker 守护进程只有 root 能访问，未暴露给 Windows） |
| 现有数据库 | 只有 `postgres`，`echoes_of_time` 不存在 |

**这直接推翻了工程原有的测试策略**：仓库里现存 4 个 `*IT` 都靠 Testcontainers 拉起容器（`EchoesOfTimeApplicationIT`、`AuthControllerIT`、`JwtTokenServiceIT`、`UserAccountRepositoryIT`），在这台机器上**一个都跑不起来**。所以本 plan 新增 **Task 0**，先把测试基建切到本机真实 PostgreSQL，再开始写业务——否则后面每个 Task 的"跑测试确认通过"都无从谈起。

## 执行状态

- 计划已批准，环境已实测（见上表），执行从 **Task 0** 开始，按 0 → 11 顺序推进。
- 工作分支：`demo`（非 main，可直接提交）。
- **待办遗留项**：`spec/01-iteration-1-mvp.md` 有一处未提交的误改——标题被粘成 `# 01 · 迭代一 PRD —— MVP：私人相册闭环[..](..)`。这是文档误操作，不影响实现；执行过程中不动它，由用户决定是否 `git checkout -- spec/01-iteration-1-mvp.md` 还原。

---

## Global Constraints

以下约束适用于**每一个** Task，不再逐条重复：

- **Spring Boot `4.1.0` / Java `21`**，沿用现有 `pom.xml`，不升级不降级。Boot 4 与 3.x 教程有出入，写代码前先读项目 `README.md` 末尾的「Spring Boot 4 注意事项」。
- **原图保真是硬约束**：原文件必须**字节级原样**落盘，任何情况下不得转码、压缩、改分辨率、剥 EXIF。缩略图是**另存的第二份文件**，永远不覆盖原文件。
- **每个接口都必须按用户隔离**：查询一律带 `owner_id` 条件；查不到自己的资源统一返回 **404**（`MEDIA_4005`）而不是 403，避免泄漏"这个 id 存在但不属于你"。
- **错误处理**：只抛 `BusinessException(XxxErrorCode.YYY)`，不在 Controller 里 try-catch，不手写 `ResponseEntity` 返回错误。
- **错误码分配**：`AUTH_1xxx`（已用）、`USER_2xxx`（已用）、`STORAGE_3xxx`（本次新增）、`MEDIA_4xxx`（本次新增）。枚举实现 `ErrorCode`，定义在**自己的包**里。
- **表结构只由 Flyway 改**：新增 `db/migration/V{n}__xxx.sql`，不改已提交的迁移脚本，`ddl-auto` 保持 `validate`。
- **测试分层**：不依赖外部环境的用 `*Test`（surefire，`mvn test`）；需要数据库的用 `*IT`（failsafe，`mvn verify`）。**新写的测试必须先跑失败再实现**。
- **`*IT` 跑在本机真实 PostgreSQL 的 `echoes_of_time_test` 库上**（Task 0 建立），不使用 Testcontainers。因此：IT 之间共享同一个库，**绝不允许开启并行测试执行**（failsafe 默认串行，不要去改）；每个 IT 必须在 `@BeforeEach` 里把自己要用的表 `deleteAll()`，不能依赖上一个测试留下的数据。
- **新写的 `*IT` 一律不加 `@Import(TestcontainersConfiguration.class)`**——那个类在 Task 0 里已被删除。数据源来自 `echoes-web/src/test/resources/application.yml`，自动生效，无需任何注解。
- **代码风格**：不可变数据用 `record`（DTO、配置属性、值对象）；实体用 Lombok `@Getter/@Setter` 并继承 `BaseEntity`；工具类 `final` + 私有构造器；不写"以后可能用得上"的扩展点。
- **注释与用户可见文案用中文，标识符用英文**；测试方法名沿用现有工程的中文命名风格。
- **每个 Task 结束必须 `git commit`**，Conventional Commits（`feat:` / `refactor:` / `test:` / `docs:` / `chore:`）。
- **Maven 命令一律用 wrapper**：PowerShell 下 `.\mvnw.cmd`。多模块工程改了 `echoes-common` 后要 `.\mvnw.cmd install -DskipTests` 才能被 `echoes-web` 看到。
- **不做迭代二的事**：不写删除接口、不写上传进度/失败列表接口、不写存储用量接口、不写"已备份"标记的展示接口。去重**机制**要有，去重的**界面契约**不做（`deduplicated` 字段除外，见 Task 7）。

---

## File Structure

新增与修改的文件（`→` 表示修改已有文件）：

```
echoes-web/src/main/java/com/echoes/web/
├── security/
│   ├── CurrentUserId.java                    # 新增：@CurrentUserId 参数注解
│   ├── CurrentUserIdArgumentResolver.java    # 新增：从 JWT 的 uid claim 取当前用户 id
│   └── JwtTokenService.java                → 签发时写入 uid claim
├── config/
│   ├── WebConfig.java                      → 实现 WebMvcConfigurer，注册上面的参数解析器
│   ├── StorageProperties.java                # 新增：echoes.storage.*
│   └── MediaProperties.java                  # 新增：echoes.media.*
├── storage/                                  # 新增包：跨 feature 的存储基础设施
│   ├── MediaStorage.java                     #   接口（迭代四换存储实现只需换这一个类）
│   ├── LocalFileSystemMediaStorage.java      #   本地磁盘实现：暂存 → 转正，路径穿越防护
│   ├── StagedContent.java                    #   暂存结果值对象（stagingKey + sha256 + size）
│   ├── StorageKeys.java                      #   存储键生成（内容寻址 + 两级目录打散）
│   └── StorageErrorCode.java                 #   STORAGE_3xxx
├── media/                                    # 新增包：相册业务 feature
│   ├── MediaItem.java                        #   实体
│   ├── MediaKind.java                        #   IMAGE / VIDEO
│   ├── CapturedAtSource.java                 #   CLIENT / EXIF / FALLBACK
│   ├── MediaItemRepository.java              #   含 keyset 分页查询
│   ├── MediaTypeResolver.java                #   扩展名 → (kind, contentType)
│   ├── CapturedAtResolver.java               #   拍摄时间取值顺序（纯函数，好测）
│   ├── MediaMetadataExtractor.java           #   EXIF / MP4 元数据
│   ├── MediaMetadata.java                    #   元数据值对象
│   ├── ThumbnailGenerator.java               #   Thumbnailator 封装
│   ├── MediaCursor.java                      #   游标编解码
│   ├── MediaConstants.java                   #   feature 内常量
│   ├── MediaUploadService.java               #   上传 + 去重 + 落盘 + 缩略图
│   ├── MediaQueryService.java                #   网格列表 + 去重检查
│   ├── MediaContentService.java              #   缩略图/原图定位 + 归属校验
│   ├── MediaController.java                  #   JSON 接口：上传、查缺、列表
│   ├── MediaContentController.java           #   二进制接口：缩略图、原图（Range）
│   ├── MediaErrorCode.java                   #   MEDIA_4xxx
│   └── dto/
│       ├── MediaItemView.java
│       ├── MediaUploadResult.java
│       ├── MediaPage.java
│       ├── SyncCheckRequest.java
│       ├── SyncCheckResponse.java
│       └── MediaContent.java
├── user/
│   ├── UserErrorCode.java                    # 新增位置（从 web/error/ 迁入，见 Task 5）
│   ├── UserController.java                 → 新增 POST /api/users、GET /api/users
│   ├── UserService.java                    → 新增 createAccount / listAccounts / getProfile(id)
│   └── dto/CreateUserRequest.java            # 新增
├── auth/AuthController.java                → 新增 POST /api/auth/logout
└── error/UserErrorCode.java                → 删除（迁到 user/ 包）

echoes-web/src/main/resources/
├── application.yml                         → 新增 echoes.storage.* / echoes.media.*
├── application-prod.yml                    → 存储根目录改为必填环境变量
└── db/migration/V2__init_media_item.sql      # 新增

echoes-web/src/test/java/com/echoes/web/
├── media/                                    # 新增：单测 + 集成测试
│   ├── MediaTypeResolverTest.java
│   ├── CapturedAtResolverTest.java
│   ├── MediaCursorTest.java
│   ├── ThumbnailGeneratorTest.java
│   ├── MediaMetadataExtractorTest.java
│   ├── MediaTestFixtures.java                #   程序化生成测试用 JPEG / 假视频
│   ├── MediaIntegrationTestSupport.java      #   所有 media IT 的共同基类（共享容器与上下文）
│   ├── MediaUploadIT.java
│   ├── MediaSyncCheckIT.java
│   ├── MediaQueryIT.java
│   ├── MediaItemRepositoryIT.java
│   └── MediaContentIT.java
├── storage/LocalFileSystemMediaStorageTest.java   # 新增（@TempDir，不碰数据库）
├── storage/StorageKeysTest.java                   # 新增
├── user/UserAdminIT.java                          # 新增
├── TestcontainersConfiguration.java             → 删除（Task 0）
├── TestEchoesOfTimeApplication.java             → 删除（Task 0）
└── {EchoesOfTimeApplicationIT, auth/AuthControllerIT,
     security/JwtTokenServiceIT, user/UserAccountRepositoryIT}.java
                                               → 去掉 @Import(TestcontainersConfiguration.class)（Task 0）

echoes-web/src/test/resources/application.yml    # 新增（Task 0）：*IT 的数据源指向 echoes_of_time_test

pom.xml                                      → 新增 metadata-extractor / thumbnailator 版本属性
echoes-web/pom.xml                           → 引入上述两个依赖；移除 2 个 testcontainers 依赖
compose.yaml                                 → 对齐 PostgreSQL 16 与 postgres/postgres
.gitignore                                   → 忽略本地存储目录 data/
README.md                                    → 接口表、配置项、启动方式、测试策略、新约定
```

**分包原则**（沿用并明确化现有约定）：`storage/` 是**跨 feature 的基础设施**，和 `security/`、`config/` 同级；`media/` 是**业务 feature**，Controller / Service / Repository / Entity / DTO / ErrorCode / 工具类全部同处一包，将来做共享相册就是新增 `album/` 包，不动 `media/`。**feature 内部专用的常量放 feature 包**（`MediaConstants`），只有跨 feature 复用的才进 `echoes-common/constants`——这是对 README 第 10 条约定的细化，Task 10 会把它写进 README。

---

## 接口总览（本迭代交付）

| 方法 | 路径 | 权限 | 说明 | Task |
|------|------|------|------|------|
| POST | `/api/auth/login` | 公开 | 已有 | - |
| POST | `/api/auth/logout` | 登录 | 无状态退出（客户端丢弃 token） | 10 |
| GET | `/api/users/me` | 登录 | 已有，改为走 `@CurrentUserId` | 4 |
| POST | `/api/users` | ADMIN | 创建家庭成员账号 | 5 |
| GET | `/api/users` | ADMIN | 账号列表 | 5 |
| POST | `/api/media` | 登录 | 上传原图/视频（multipart），按 hash 幂等 | 7 |
| POST | `/api/media/sync/check` | 登录 | 传一批 SHA-256，返回还没备份的 | 8 |
| GET | `/api/media` | 登录 | 网格列表，拍摄时间倒序，游标分页 | 9 |
| GET | `/api/media/{id}/thumbnail` | 登录 | 缩略图 JPEG | 10 |
| GET | `/api/media/{id}/original` | 登录 | 原文件，支持 Range（视频拖拽） | 10 |

**Task 顺序**：**0 环境适配（必须最先做）** → 1 存储抽象 → 2 类型/时间解析 → 3 元数据与缩略图 → 4 当前用户身份 → 5 账号管理 → 6 实体与仓储 → 7 上传 → 8 查缺 → 9 列表 → 10 内容读取与退出 → 11 文档与端到端验证。

---

## Task 0: 把测试基建从 Testcontainers 切到本机 PostgreSQL

**Files:**
- Create: `echoes-web/src/test/resources/application.yml`
- Delete: `echoes-web/src/test/java/com/echoes/web/TestcontainersConfiguration.java`
- Delete: `echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication.java`
- Modify: `echoes-web/pom.xml`（移除 2 个 testcontainers 依赖）
- Modify: `echoes-web/src/main/resources/application.yml`（数据源改为本机 PG，全部可用环境变量覆盖）
- Modify: `compose.yaml`（对齐到 PostgreSQL 16 与 postgres/postgres）
- Modify: `echoes-web/src/test/java/com/echoes/web/EchoesOfTimeApplicationIT.java`
- Modify: `echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java`
- Modify: `echoes-web/src/test/java/com/echoes/web/security/JwtTokenServiceIT.java`
- Modify: `echoes-web/src/test/java/com/echoes/web/user/UserAccountRepositoryIT.java`

**Interfaces:**
- Consumes: 无（这是全新的第一个 Task）
- Produces（后续每个 Task 的测试都依赖它）：
  - 数据库 `echoes_of_time`（开发运行）与 `echoes_of_time_test`（集成测试）
  - 测试类路径下的数据源配置，`*IT` **无需任何注解**即可连库
  - 干净的 `.\mvnw.cmd clean verify` 基线

**设计说明（实现者必读）**：

工程原本用 Testcontainers 跑集成测试，思路没错——真实 PostgreSQL 上跑测试能避免 H2 方言差异。但这台机器的 Docker 只存在于 WSL 内部、且只有 root 能访问，Windows 侧的 Maven 构建**够不着它**。留着一条永远跑不通的路径，等于让 `mvn verify` 永久性失败，后面每个 Task 的 TDD 循环都无法验证。所以直接切到本机已经在跑的那个 PostgreSQL。

**测试库必须独立于开发库**：所有 `*IT` 都会在 `@BeforeEach` 里 `deleteAll()`。如果测试指向开发库，你在本地上传的照片会在每次 `mvn verify` 时被清空。两个库都由 Flyway 自动建表，不需要手写 DDL。

**主配置的数据源改成 `${ENV:默认值}` 形式**：默认值正好是这台机器的实际配置，开箱即用；生产环境仍然靠 `application-prod.yml` 里的必填环境变量，不受影响。

`compose.yaml` 保留但对齐版本与账号——它现在的作用是"给一台没有自己 PG 的机器用"，而不是这台机器上要跑的东西。它和已在运行的容器都占 5432，**两者不能同时起**，README 里要写清楚。

- [ ] **Step 1: 建两个数据库**

```powershell
wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -c 'CREATE DATABASE echoes_of_time;' -c 'CREATE DATABASE echoes_of_time_test;'"
```

Expected: 输出两行 `CREATE DATABASE`。

验证：

```powershell
wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -tAc \"select datname from pg_database where datname like 'echoes%' order by 1\""
```

Expected: 输出 `echoes_of_time` 与 `echoes_of_time_test` 两行。

- [ ] **Step 2: 写测试专用数据源配置**

`echoes-web/src/test/resources/application.yml`：

```yaml
# 集成测试（*IT）专用配置，只在测试类路径下生效。
#
# 本工程不使用 Testcontainers（本机 Docker 未暴露给 Windows），*IT 直接跑在真实的
# PostgreSQL 上。测试库与开发库必须分开——每个 IT 都会 deleteAll() 清表。
spring:
  datasource:
    url: ${ECHOES_TEST_DB_URL:jdbc:postgresql://localhost:5432/echoes_of_time_test}
    username: ${ECHOES_TEST_DB_USERNAME:postgres}
    password: ${ECHOES_TEST_DB_PASSWORD:postgres}
  jpa:
    show-sql: false

# 测试里不要自动建管理员，各 IT 自己准备需要的账号
echoes:
  admin:
    init-enabled: false

logging:
  level:
    com.echoes: INFO
    org.hibernate.SQL: WARN
```

- [ ] **Step 3: 删掉 Testcontainers 相关的类与依赖**

```powershell
git rm echoes-web/src/test/java/com/echoes/web/TestcontainersConfiguration.java
git rm echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication.java
```

在 `echoes-web/pom.xml` 中删除这两段依赖（**保留** `spring-boot-starter-webmvc-test`，MockMvc 还要用）：

```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-testcontainers</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>testcontainers-postgresql</artifactId>
            <scope>test</scope>
        </dependency>
```

并把上方那条注释改成：

```xml
        <!-- 测试：MockMvc 切片（Boot 4 起需单独引入）。集成测试直接跑在本机 PostgreSQL 上，
             数据源见 src/test/resources/application.yml -->
```

- [ ] **Step 4: 改掉 4 个现存 IT 的容器依赖**

四个文件都做同样两件事：**删掉 `@Import(TestcontainersConfiguration.class)` 这一行**，以及 `import org.springframework.context.annotation.Import;`（若该文件没有别的 `@Import` 用法）。

`echoes-web/src/test/java/com/echoes/web/EchoesOfTimeApplicationIT.java` 改成：

```java
package com.echoes.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class EchoesOfTimeApplicationIT {

    @Test
    void contextLoads() {
        // Spring 容器能连上数据库并正常启动即通过
    }
}
```

`echoes-web/src/test/java/com/echoes/web/user/UserAccountRepositoryIT.java` 改成：

```java
package com.echoes.web.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class UserAccountRepositoryIT {

    @Autowired
    private UserAccountRepository userAccountRepository;

    @BeforeEach
    void setUp() {
        // 测试库是共享的，每个用例先把自己要用的表清干净，不依赖上一个测试的残留
        userAccountRepository.deleteAll();
    }

    @Test
    void 保存后应能按用户名查出并自动填充审计字段() {
        UserAccount account = new UserAccount();
        account.setUsername("echoes_user");
        account.setPassword("encoded-password");
        account.setNickname("小回声");
        account.setRole(UserRole.USER);

        UserAccount saved = userAccountRepository.saveAndFlush(account);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();

        assertThat(userAccountRepository.findByUsername("echoes_user"))
                .isPresent()
                .get()
                .satisfies(found -> {
                    assertThat(found.getNickname()).isEqualTo("小回声");
                    assertThat(found.getRole()).isEqualTo(UserRole.USER);
                    assertThat(found.isEnabled()).isTrue();
                });
    }

    @Test
    void 用户名不存在时existsBy应返回false() {
        assertThat(userAccountRepository.existsByUsername("not_exists")).isFalse();
    }
}
```

`JwtTokenServiceIT.java`：删掉 `@Import(TestcontainersConfiguration.class)`、`import org.springframework.context.annotation.Import;` 和 `import com.echoes.web.TestcontainersConfiguration;`，其余不动。

`AuthControllerIT.java`：删掉 `@Import(TestcontainersConfiguration.class)`、`import org.springframework.context.annotation.Import;` 和 `import com.echoes.web.TestcontainersConfiguration;`。`@TestPropertySource(properties = "echoes.admin.init-enabled=false")` 可以保留（与测试配置一致，留着更明确），其余不动。

- [ ] **Step 5: 主配置的数据源改为可覆盖并指向本机 PG**

`echoes-web/src/main/resources/application.yml`，把 `datasource` 段改成：

```yaml
  datasource:
    # 默认值对应本机 WSL 里的 PostgreSQL 容器；生产环境由 application-prod.yml 用必填环境变量覆盖
    url: ${ECHOES_DB_URL:jdbc:postgresql://localhost:5432/echoes_of_time}
    username: ${ECHOES_DB_USERNAME:postgres}
    password: ${ECHOES_DB_PASSWORD:postgres}
    driver-class-name: org.postgresql.Driver
    hikari:
      maximum-pool-size: 10
      minimum-idle: 2
      connection-timeout: 30000
```

- [ ] **Step 6: 对齐 compose.yaml**

`compose.yaml` 改成（版本与账号和本机实际一致，避免"照着 README 起一个和现实不一样的库"）：

```yaml
# 仅供没有自己 PostgreSQL 的机器使用。
# 注意：它和本机已在运行的 postgres 容器都占用 5432，两者不能同时启动。
services:
  postgres:
    image: postgres:16-alpine
    container_name: echoes-postgres
    environment:
      POSTGRES_DB: echoes_of_time
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: postgres
    ports:
      - "5432:5432"
    volumes:
      - echoes-postgres-data:/var/lib/postgresql/data

volumes:
  echoes-postgres-data:
```

- [ ] **Step 7: 跑全量构建，确认新基线是绿的**

```powershell
.\mvnw.cmd clean install -DskipTests
.\mvnw.cmd clean verify
```

Expected: `BUILD SUCCESS`。4 个 IT 全部通过（此前它们在这台机器上一个都跑不起来）。Flyway 会在 `echoes_of_time_test` 里自动建出 `user_account` 表与 `flyway_schema_history`。

验证表确实建出来了：

```powershell
wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -d echoes_of_time_test -tAc '\dt'"
```

Expected: 列出 `flyway_schema_history` 与 `user_account`。

**若 `verify` 失败**：先看是不是连不上库（`Connection refused`）——确认 WSL 里的 postgres 容器在跑（`wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker ps"`）。**不要**绕过失败继续往下做 Task 1，整个 plan 的验证链都建立在这一步之上。

- [ ] **Step 8: 提交**

```powershell
git add echoes-web/pom.xml echoes-web/src compose.yaml
git commit -m "chore(test): 集成测试改用本机 PostgreSQL，移除不可用的 Testcontainers"
```

---

## Task 1: 存储抽象与本地文件系统实现

**Files:**
- Modify: `pom.xml`（新增两个版本属性）
- Modify: `echoes-web/pom.xml`（引入 metadata-extractor、thumbnailator）
- Create: `echoes-web/src/main/java/com/echoes/web/config/StorageProperties.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/MediaProperties.java`
- Create: `echoes-web/src/main/java/com/echoes/web/storage/StorageErrorCode.java`
- Create: `echoes-web/src/main/java/com/echoes/web/storage/StorageKeys.java`
- Create: `echoes-web/src/main/java/com/echoes/web/storage/StagedContent.java`
- Create: `echoes-web/src/main/java/com/echoes/web/storage/MediaStorage.java`
- Create: `echoes-web/src/main/java/com/echoes/web/storage/LocalFileSystemMediaStorage.java`
- Modify: `echoes-web/src/main/resources/application.yml`
- Modify: `echoes-web/src/main/resources/application-prod.yml`
- Modify: `.gitignore`
- Test: `echoes-web/src/test/java/com/echoes/web/storage/LocalFileSystemMediaStorageTest.java`

**Interfaces:**
- Consumes: 已有的 `com.echoes.common.error.ErrorCode`、`com.echoes.common.exception.BusinessException`
- Produces（后续 Task 依赖这些确切签名）：
  - `record StagedContent(String stagingKey, String sha256Hex, long size)`
  - `interface MediaStorage`：`StagedContent stage(InputStreamSource content)` / `void promote(StagedContent staged, String storageKey)` / `void discard(StagedContent staged)` / `void store(String storageKey, byte[] content)` / `Resource load(String storageKey)` / `boolean exists(String storageKey)`
  - `StorageKeys.original(Long ownerId, String contentHash, String extension)` → `String`；`StorageKeys.thumbnail(Long ownerId, String contentHash)` → `String`
  - `record StorageProperties(Path root)`，前缀 `echoes.storage`
  - `record MediaProperties(int thumbnailMaxEdge, float thumbnailQuality, ZoneId exifFallbackZone)`，前缀 `echoes.media`
  - `StorageErrorCode.STORAGE_FAILURE`（`STORAGE_3001`, 500）、`StorageErrorCode.CONTENT_MISSING`（`STORAGE_3002`, 404）

**设计说明（实现者必读）**：

存储写入分**两阶段**，因为存储键里含内容哈希、而哈希要读完流才知道，鸡生蛋问题：
1. `stage(...)`：把内容流式写进 `{root}/staging/{uuid}`，**同一遍**用 `DigestInputStream` 算出 SHA-256。内容只读一次，2GB 视频也不进内存。
2. 调用方拿到哈希后算出正式键，`promote(...)` 做一次同盘 `Files.move` 把暂存文件改名到正式位置（近乎瞬时、不再拷贝字节）；去重命中时改调 `discard(...)` 删掉暂存文件。

`MediaStorage` 是**迭代四换存储实现的唯一改动点**（spec 00 决策 2「存储层可替换/可扩容」）。因此它的方法签名里**不出现 `java.nio.file.Path`**——`StagedContent` 只暴露不透明的 `stagingKey`，将来换成对象存储时接口不用动。

`resolve()` 必须做**路径穿越防护**：虽然本工程的存储键全部由服务端用十六进制哈希生成、不含用户输入，但这是纵深防御，成本只有三行。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/storage/LocalFileSystemMediaStorageTest.java`：

```java
package com.echoes.web.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.config.StorageProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileSystemMediaStorageTest {

    @TempDir
    Path root;

    private LocalFileSystemMediaStorage storage;

    @BeforeEach
    void setUp() {
        storage = new LocalFileSystemMediaStorage(new StorageProperties(root));
        storage.prepareDirectories();
    }

    @Test
    void 暂存时应算出内容的SHA256与字节数() {
        // "echoes" 的 SHA-256
        StagedContent staged = storage.stage(new ByteArrayResource("echoes".getBytes(StandardCharsets.UTF_8)));

        assertThat(staged.size()).isEqualTo(6);
        assertThat(staged.sha256Hex())
                .hasSize(64)
                .isEqualTo("bd3ff47540b31e62d4ca6b07794e5a886b0f655fc322730f26ecd65cc7dd5c90");
    }

    @Test
    void 转正后内容应能按存储键原样读出且暂存文件消失() throws IOException {
        byte[] content = "原图原样".getBytes(StandardCharsets.UTF_8);
        StagedContent staged = storage.stage(new ByteArrayResource(content));
        String key = StorageKeys.original(7L, staged.sha256Hex(), "jpg");

        storage.promote(staged, key);

        assertThat(storage.exists(key)).isTrue();
        Resource loaded = storage.load(key);
        assertThat(loaded.getContentAsByteArray()).isEqualTo(content);
        assertThat(Files.exists(root.resolve("staging"))).isTrue();
        assertThat(Files.list(root.resolve("staging"))).isEmpty();
    }

    @Test
    void 丢弃暂存内容后文件应被删除且转正位置不存在() throws IOException {
        StagedContent staged = storage.stage(new ByteArrayResource("待丢弃".getBytes(StandardCharsets.UTF_8)));

        storage.discard(staged);

        assertThat(Files.list(root.resolve("staging"))).isEmpty();
    }

    @Test
    void 小文件可直接按字节写入并读出() throws IOException {
        byte[] thumbnail = new byte[]{1, 2, 3, 4};

        storage.store(StorageKeys.thumbnail(7L, "a".repeat(64)), thumbnail);

        assertThat(storage.load(StorageKeys.thumbnail(7L, "a".repeat(64))).getContentAsByteArray())
                .isEqualTo(thumbnail);
    }

    @Test
    void 读取不存在的键应抛出内容缺失业务异常() {
        assertThatThrownBy(() -> storage.load("originals/7/aa/bb/nope.jpg"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3002"));
    }

    @Test
    void 越出根目录的存储键应被拒绝() {
        assertThatThrownBy(() -> storage.load("../../etc/passwd"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("STORAGE_3001"));
    }
}
```

`echoes-web/src/test/java/com/echoes/web/storage/StorageKeysTest.java`：

```java
package com.echoes.web.storage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StorageKeysTest {

    private static final String HASH = "bd3ff47540b31e62d4ca6b07794e5a886b0f655fc322730f26ecd65cc7dd5c90";

    @Test
    void 原文件键应按哈希前四位分两级目录打散() {
        assertThat(StorageKeys.original(12L, HASH, "jpg"))
                .isEqualTo("originals/12/bd/3f/" + HASH + ".jpg");
    }

    @Test
    void 缩略图键固定为jpg且与原文件分开存放() {
        assertThat(StorageKeys.thumbnail(12L, HASH))
                .isEqualTo("thumbnails/12/bd/3f/" + HASH + ".jpg");
    }

    @Test
    void 哈希过短时应立即失败而不是生成畸形路径() {
        assertThatThrownBy(() -> StorageKeys.original(1L, "ab", "jpg"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='LocalFileSystemMediaStorageTest,StorageKeysTest'`
Expected: 编译失败，提示找不到符号 `LocalFileSystemMediaStorage` / `StorageKeys` / `StagedContent` / `StorageProperties`。

- [ ] **Step 3: 加依赖版本属性到根 POM**

在 `pom.xml` 的 `<properties>` 块内追加两行（放在 `java.version` 之后）：

```xml
        <metadata-extractor.version>2.19.0</metadata-extractor.version>
        <thumbnailator.version>0.4.20</thumbnailator.version>
```

- [ ] **Step 4: 在 echoes-web 引入两个依赖**

在 `echoes-web/pom.xml` 的 `<dependencies>` 里、`postgresql` 那段之后追加：

```xml
        <!-- 读 EXIF / MP4 元数据，用于取拍摄时间与分辨率 -->
        <dependency>
            <groupId>com.drewnoakes</groupId>
            <artifactId>metadata-extractor</artifactId>
            <version>${metadata-extractor.version}</version>
        </dependency>
        <!-- 生成网格缩略图；原图本身绝不经过它 -->
        <dependency>
            <groupId>net.coobird</groupId>
            <artifactId>thumbnailator</artifactId>
            <version>${thumbnailator.version}</version>
        </dependency>
```

- [ ] **Step 5: 写两个配置属性 record**

`echoes-web/src/main/java/com/echoes/web/config/StorageProperties.java`：

```java
package com.echoes.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * 存储配置。
 *
 * @param root 媒体文件的存放根目录。目录下会自动分出 originals/ thumbnails/ staging/ 三个子目录。
 *             生产环境必须指向一块容量充足、有备份的磁盘（spec 00 已知风险「存储容量」）。
 */
@ConfigurationProperties(prefix = "echoes.storage")
public record StorageProperties(Path root) {
}
```

`echoes-web/src/main/java/com/echoes/web/config/MediaProperties.java`：

```java
package com.echoes.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/**
 * 媒体处理配置。
 *
 * @param thumbnailMaxEdge  缩略图长边像素上限，等比缩放。只影响缩略图，原图永远原样保存。
 * @param thumbnailQuality  缩略图 JPEG 质量，0-1。
 * @param exifFallbackZone  EXIF 的 DateTimeOriginal 不带时区，取不到偏移量时按这个时区解释。
 */
@ConfigurationProperties(prefix = "echoes.media")
public record MediaProperties(int thumbnailMaxEdge, float thumbnailQuality, ZoneId exifFallbackZone) {
}
```

- [ ] **Step 6: 写 StorageErrorCode 与 StorageKeys**

`echoes-web/src/main/java/com/echoes/web/storage/StorageErrorCode.java`：

```java
package com.echoes.web.storage;

import com.echoes.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 存储层错误码。 */
@Getter
@RequiredArgsConstructor
public enum StorageErrorCode implements ErrorCode {

    STORAGE_FAILURE("STORAGE_3001", "文件存储失败，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR),
    CONTENT_MISSING("STORAGE_3002", "文件内容已丢失", HttpStatus.NOT_FOUND);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
```

`echoes-web/src/main/java/com/echoes/web/storage/StorageKeys.java`：

```java
package com.echoes.web.storage;

import org.springframework.util.Assert;

/**
 * 存储键生成规则。
 *
 * <p>内容寻址：文件名就是内容的 SHA-256，同样的字节永远落在同一个位置，
 * 重复上传只是覆盖成一模一样的内容，不会产生副本。
 *
 * <p>用哈希前 4 位分两级目录，避免单个目录里塞进几十万个文件拖垮文件系统。
 */
public final class StorageKeys {

    /** 缩略图统一转成 JPEG。 */
    public static final String THUMBNAIL_EXTENSION = "jpg";

    private static final String ORIGINAL_PREFIX = "originals";
    private static final String THUMBNAIL_PREFIX = "thumbnails";
    private static final int FANOUT_LENGTH = 4;

    private StorageKeys() {
    }

    /** 原文件的存储键。 */
    public static String original(Long ownerId, String contentHash, String extension) {
        return build(ORIGINAL_PREFIX, ownerId, contentHash, extension);
    }

    /** 缩略图的存储键，与原文件分树存放，方便将来单独迁移或重建。 */
    public static String thumbnail(Long ownerId, String contentHash) {
        return build(THUMBNAIL_PREFIX, ownerId, contentHash, THUMBNAIL_EXTENSION);
    }

    private static String build(String prefix, Long ownerId, String contentHash, String extension) {
        Assert.notNull(ownerId, "ownerId 不能为空");
        Assert.hasText(contentHash, "contentHash 不能为空");
        Assert.isTrue(contentHash.length() >= FANOUT_LENGTH, "contentHash 至少需要 4 个字符");
        Assert.hasText(extension, "extension 不能为空");
        return "%s/%d/%s/%s/%s.%s".formatted(prefix, ownerId,
                contentHash.substring(0, 2), contentHash.substring(2, 4), contentHash, extension);
    }
}
```

- [ ] **Step 7: 写 StagedContent 与 MediaStorage 接口**

`echoes-web/src/main/java/com/echoes/web/storage/StagedContent.java`：

```java
package com.echoes.web.storage;

/**
 * 已写入暂存区、但还没转正的内容。
 *
 * @param stagingKey 暂存位置的不透明标识，只有 {@link MediaStorage} 自己认识
 * @param sha256Hex  内容的 SHA-256（小写十六进制），既是去重依据也是完整性校验值
 * @param size       字节数
 */
public record StagedContent(String stagingKey, String sha256Hex, long size) {
}
```

`echoes-web/src/main/java/com/echoes/web/storage/MediaStorage.java`：

```java
package com.echoes.web.storage;

import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;

/**
 * 媒体文件存储。
 *
 * <p><b>迭代四要把存储换成别的（大盘/对象存储）时，只需要再写一个本接口的实现</b>——
 * 所以这里的签名刻意不出现任何本地文件系统的类型（Path、File）。
 *
 * <p>写入分两阶段，因为正式存储键里含有内容哈希、而哈希必须读完整个流才知道：
 * 先 {@link #stage} 边写边算哈希，再 {@link #promote} 转正或 {@link #discard} 丢弃。
 */
public interface MediaStorage {

    /**
     * 把内容流式写入暂存区，同一遍算出 SHA-256。
     *
     * <p>内容只被读取一次，几 GB 的视频也不会进内存。
     */
    StagedContent stage(InputStreamSource content);

    /** 把暂存内容移到正式位置。目标已存在时覆盖（内容寻址下二者字节相同）。 */
    void promote(StagedContent staged, String storageKey);

    /** 丢弃暂存内容。去重命中、或流程中途失败时调用；不存在也不报错。 */
    void discard(StagedContent staged);

    /** 直接写入一小段字节。用于缩略图这类已经在内存里、无需算哈希的内容。 */
    void store(String storageKey, byte[] content);

    /** 读取内容。不存在时抛 {@link StorageErrorCode#CONTENT_MISSING}。 */
    Resource load(String storageKey);

    boolean exists(String storageKey);
}
```

- [ ] **Step 8: 写 LocalFileSystemMediaStorage**

`echoes-web/src/main/java/com/echoes/web/storage/LocalFileSystemMediaStorage.java`：

```java
package com.echoes.web.storage;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.config.StorageProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** 本地磁盘实现：内容直接以文件形式放在 {@code echoes.storage.root} 下。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalFileSystemMediaStorage implements MediaStorage {

    private static final String STAGING_PREFIX = "staging";
    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final StorageProperties storageProperties;

    /** 启动时就把根目录建好，避免第一次上传才发现磁盘不可写。 */
    @PostConstruct
    public void prepareDirectories() {
        Path root = root();
        try {
            Files.createDirectories(root.resolve(STAGING_PREFIX));
        } catch (IOException ex) {
            throw new IllegalStateException("无法创建存储根目录: " + root, ex);
        }
        log.info("媒体存储根目录: {}", root);
    }

    @Override
    public StagedContent stage(InputStreamSource content) {
        String stagingKey = STAGING_PREFIX + "/" + UUID.randomUUID();
        Path target = resolve(stagingKey);
        MessageDigest digest = newDigest();
        long size;
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = new DigestInputStream(content.getInputStream(), digest)) {
                size = Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "写入暂存文件失败", ex);
        }
        return new StagedContent(stagingKey, HexFormat.of().formatHex(digest.digest()), size);
    }

    @Override
    public void promote(StagedContent staged, String storageKey) {
        Path source = resolve(staged.stagingKey());
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "保存文件失败", ex);
        }
    }

    @Override
    public void discard(StagedContent staged) {
        try {
            Files.deleteIfExists(resolve(staged.stagingKey()));
        } catch (IOException ex) {
            // 暂存文件残留不影响正确性，记日志即可，不要让上传因此失败
            log.warn("清理暂存文件失败: {}", staged.stagingKey(), ex);
        }
    }

    @Override
    public void store(String storageKey, byte[] content) {
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException ex) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "保存文件失败", ex);
        }
    }

    @Override
    public Resource load(String storageKey) {
        Path path = resolve(storageKey);
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(StorageErrorCode.CONTENT_MISSING);
        }
        return new FileSystemResource(path);
    }

    @Override
    public boolean exists(String storageKey) {
        return Files.isRegularFile(resolve(storageKey));
    }

    /** 解析存储键并做路径穿越防护：结果必须仍在根目录之内。 */
    private Path resolve(String storageKey) {
        Path root = root();
        Path resolved = root.resolve(storageKey).normalize();
        if (!resolved.startsWith(root)) {
            throw new BusinessException(StorageErrorCode.STORAGE_FAILURE, "非法的存储路径");
        }
        return resolved;
    }

    private Path root() {
        return storageProperties.root().toAbsolutePath().normalize();
    }

    private MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance(DIGEST_ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 不支持 " + DIGEST_ALGORITHM, ex);
        }
    }
}
```

- [ ] **Step 9: 加配置项**

`echoes-web/src/main/resources/application.yml`，在文件末尾 `echoes:` 块内、`admin:` 之后追加：

```yaml
  storage:
    # 媒体文件根目录。开发默认放在项目下的 data/（已 gitignore），生产用 ECHOES_STORAGE_ROOT 指到数据盘
    root: ${ECHOES_STORAGE_ROOT:./data/media}
  media:
    # 只影响缩略图；原图/原视频永远原样保存，不受这里影响
    thumbnail-max-edge: 512
    thumbnail-quality: 0.8
    # EXIF 的拍摄时间不带时区，取不到偏移量时按这个时区解释
    exif-fallback-zone: Asia/Shanghai
```

`echoes-web/src/main/resources/application-prod.yml`，在 `echoes:` 块内 `admin:` 之前追加：

```yaml
  storage:
    # 生产必须显式指定数据盘路径，不允许落在应用目录里
    root: ${ECHOES_STORAGE_ROOT}
```

`.gitignore`，在「日志与本地配置」一节追加：

```gitignore
data/
```

- [ ] **Step 10: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='LocalFileSystemMediaStorageTest,StorageKeysTest'`
Expected: `Tests run: 9, Failures: 0, Errors: 0` / `BUILD SUCCESS`。

若 `暂存时应算出内容的SHA256与字节数` 因期望值不符而失败，先用 PowerShell 核对基准值：
`'echoes' | Out-File -NoNewline -Encoding utf8 tmp.txt; Get-FileHash tmp.txt -Algorithm SHA256`，把真实值填回测试。

- [ ] **Step 11: 跑一次全量构建，确认没破坏已有代码**

Run: `.\mvnw.cmd clean test`
Expected: `BUILD SUCCESS`，reactor 三个模块全绿。

- [ ] **Step 12: 提交**

```powershell
git add pom.xml echoes-web/pom.xml echoes-web/src .gitignore
git commit -m "feat(storage): 新增可替换的媒体存储抽象与本地文件系统实现"
```

---

## Task 2: 媒体类型识别与拍摄时间取值规则

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaKind.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaErrorCode.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaConstants.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaTypeResolver.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/CapturedAtSource.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/CapturedAtResolver.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaTypeResolverTest.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/CapturedAtResolverTest.java`

**Interfaces:**
- Consumes: `BusinessException`、`ErrorCode`（common）
- Produces：
  - `enum MediaKind { IMAGE, VIDEO }`
  - `record MediaTypeResolver.ResolvedMediaType(MediaKind kind, String contentType, String extension)`
  - `MediaTypeResolver.resolve(String originalFilename)` → `ResolvedMediaType`，无法识别时抛 `MediaErrorCode.UNSUPPORTED_MEDIA_KIND`
  - `enum CapturedAtSource { CLIENT, EXIF, FALLBACK }`
  - `record CapturedAtResolver.Resolved(Instant capturedAt, CapturedAtSource source)`
  - `CapturedAtResolver.resolve(Instant clientCapturedAt, Instant exifCapturedAt, Instant uploadedAt)` → `Resolved`
  - `MediaErrorCode`：`UNSUPPORTED_MEDIA_KIND`(MEDIA_4001,415)、`EMPTY_FILE`(MEDIA_4002,400)、`CONTENT_HASH_MISMATCH`(MEDIA_4003,400)、`INVALID_CURSOR`(MEDIA_4004,400)、`MEDIA_NOT_FOUND`(MEDIA_4005,404)、`THUMBNAIL_NOT_FOUND`(MEDIA_4006,404)
  - `MediaConstants.SYNC_CHECK_MAX_HASHES = 500`、`MediaConstants.CONTENT_HASH_PATTERN = "^[0-9a-fA-F]{64}$"`

**设计说明（实现者必读）**：

**为什么按扩展名而不是按 `Content-Type` 判断类型**：手机客户端上传 multipart 时，各端给 part 填的 `Content-Type` 五花八门，很多直接是 `application/octet-stream`。文件名后缀反而稳定。识别不出后缀就直接 415 拒绝——宁可拒收也不要往库里塞一个不知道怎么渲染的东西。

**拍摄时间的取值顺序是 spec 的核心正确性要求**（"补传的老照片按拍摄时间排在正确的历史位置，而不是堆在今天"）：

1. **客户端给的 `capturedAt`** 优先。iOS 的 `PHAsset.creationDate` 与安卓的 `MediaStore.DATE_TAKEN` 都是**带时区的绝对时刻**，无歧义。
2. **EXIF / MP4 元数据**次之。EXIF 的 `DateTimeOriginal` 是**不带时区的本地时间**，需要用 `echoes.media.exif-fallback-zone` 解释，本身就有歧义，所以排在客户端之后，作为客户端没给时的兜底。
3. **上传时刻**最后兜底。

再加一道**合理性闸门**：早于 1900 年或晚于"上传时刻 + 1 天"的候选值一律不采信（手机时钟跑飞、元数据是 0 值时很常见）。一个错误的未来时间会把这张照片永久钉在网格最顶端，比排在今天更糟。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaTypeResolverTest.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaTypeResolverTest {

    @ParameterizedTest
    @CsvSource({
            "IMG_0001.JPG,     IMAGE, image/jpeg,      jpg",
            "photo.jpeg,       IMAGE, image/jpeg,      jpeg",
            "shot.png,         IMAGE, image/png,       png",
            "IMG_0002.HEIC,    IMAGE, image/heic,      heic",
            "clip.mp4,         VIDEO, video/mp4,       mp4",
            "IMG_0003.MOV,     VIDEO, video/quicktime, mov"
    })
    void 应按扩展名识别类型且大小写不敏感(String filename, String kind, String contentType, String extension) {
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(filename);

        assertThat(resolved.kind()).isEqualTo(MediaKind.valueOf(kind));
        assertThat(resolved.contentType()).isEqualTo(contentType);
        assertThat(resolved.extension()).isEqualTo(extension);
    }

    @Test
    void 扩展名应统一转成小写以保证同一内容只有一个存储键() {
        assertThat(MediaTypeResolver.resolve("A.JPG").extension()).isEqualTo("jpg");
    }

    @ParameterizedTest
    @ValueSource(strings = {"notes.txt", "archive.zip", "noextension", "trailingdot."})
    @NullAndEmptySource
    void 无法识别的文件应被拒绝(String filename) {
        assertThatThrownBy(() -> MediaTypeResolver.resolve(filename))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4001"));
    }

    @Test
    void 带路径的文件名应只取最后一段() {
        assertThat(MediaTypeResolver.resolve("DCIM/100APPLE/IMG_0004.jpg").extension()).isEqualTo("jpg");
    }
}
```

`echoes-web/src/test/java/com/echoes/web/media/CapturedAtResolverTest.java`：

```java
package com.echoes.web.media;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CapturedAtResolverTest {

    private static final Instant UPLOADED_AT = Instant.parse("2026-08-08T10:00:00Z");
    private static final Instant CLIENT_TIME = Instant.parse("2019-05-01T08:30:00Z");
    private static final Instant EXIF_TIME = Instant.parse("2019-05-01T09:30:00Z");

    @Test
    void 客户端给了拍摄时间时优先采用它() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(CLIENT_TIME, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(CLIENT_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.CLIENT);
    }

    @Test
    void 客户端没给时退回EXIF时间() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(null, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(EXIF_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.EXIF);
    }

    @Test
    void 两者都没有时退回上传时刻() {
        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(null, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(UPLOADED_AT);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.FALLBACK);
    }

    @Test
    void 明显是未来的时间不可信应跳过以免永久钉在网格顶端() {
        Instant absurdFuture = UPLOADED_AT.plus(Duration.ofDays(30));

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(absurdFuture, EXIF_TIME, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(EXIF_TIME);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.EXIF);
    }

    @Test
    void 允许一天以内的时钟误差() {
        Instant slightlyAhead = UPLOADED_AT.plus(Duration.ofHours(2));

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(slightlyAhead, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(slightlyAhead);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.CLIENT);
    }

    @Test
    void 元数据是零值这类史前时间应被跳过() {
        Instant prehistoric = Instant.parse("1899-12-31T00:00:00Z");

        CapturedAtResolver.Resolved resolved =
                CapturedAtResolver.resolve(prehistoric, null, UPLOADED_AT);

        assertThat(resolved.capturedAt()).isEqualTo(UPLOADED_AT);
        assertThat(resolved.source()).isEqualTo(CapturedAtSource.FALLBACK);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='MediaTypeResolverTest,CapturedAtResolverTest'`
Expected: 编译失败，找不到 `MediaTypeResolver` / `MediaKind` / `CapturedAtResolver`。

- [ ] **Step 3: 写 MediaKind、MediaErrorCode、MediaConstants**

`echoes-web/src/main/java/com/echoes/web/media/MediaKind.java`：

```java
package com.echoes.web.media;

/**
 * 媒体大类。
 *
 * <p>刻意不叫 MediaType——那个名字会和 {@code org.springframework.http.MediaType} 撞车。
 */
public enum MediaKind {

    /** 照片。 */
    IMAGE,

    /** 视频。 */
    VIDEO
}
```

`echoes-web/src/main/java/com/echoes/web/media/MediaErrorCode.java`：

```java
package com.echoes.web.media;

import com.echoes.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 相册模块错误码。 */
@Getter
@RequiredArgsConstructor
public enum MediaErrorCode implements ErrorCode {

    UNSUPPORTED_MEDIA_KIND("MEDIA_4001", "不支持的文件类型", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    EMPTY_FILE("MEDIA_4002", "上传的文件为空", HttpStatus.BAD_REQUEST),
    CONTENT_HASH_MISMATCH("MEDIA_4003", "文件内容与校验值不一致，请重新上传", HttpStatus.BAD_REQUEST),
    INVALID_CURSOR("MEDIA_4004", "分页游标不合法", HttpStatus.BAD_REQUEST),
    /** 越权访问别人的媒体也返回它：不告诉调用方"这个 id 存在但不属于你"。 */
    MEDIA_NOT_FOUND("MEDIA_4005", "媒体不存在", HttpStatus.NOT_FOUND),
    THUMBNAIL_NOT_FOUND("MEDIA_4006", "该媒体没有缩略图", HttpStatus.NOT_FOUND);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
```

`echoes-web/src/main/java/com/echoes/web/media/MediaConstants.java`：

```java
package com.echoes.web.media;

/**
 * 相册模块常量。
 *
 * <p>只在本 feature 内使用的常量放这里；跨 feature 复用的才进 {@code com.echoes.common.constants}。
 */
public final class MediaConstants {

    /** 一次去重检查最多允许提交的哈希个数，防止客户端一把梭几万条把 SQL 打爆。 */
    public static final int SYNC_CHECK_MAX_HASHES = 500;

    /** SHA-256 的十六进制表示。 */
    public static final String CONTENT_HASH_PATTERN = "^[0-9a-fA-F]{64}$";

    private MediaConstants() {
    }
}
```

- [ ] **Step 4: 写 MediaTypeResolver**

`echoes-web/src/main/java/com/echoes/web/media/MediaTypeResolver.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;
import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.Map;

/**
 * 按文件扩展名识别媒体类型。
 *
 * <p>不用 multipart part 上的 Content-Type：各端填得五花八门，很多直接是
 * {@code application/octet-stream}，反倒是文件名后缀稳定。
 *
 * <p>白名单之外的一律拒收——宁可 415 让客户端知道，也不要往库里塞一个不知道怎么渲染的东西。
 */
public final class MediaTypeResolver {

    private static final Map<String, ResolvedMediaType> BY_EXTENSION = Map.ofEntries(
            image("jpg", "image/jpeg"),
            image("jpeg", "image/jpeg"),
            image("png", "image/png"),
            image("gif", "image/gif"),
            image("webp", "image/webp"),
            image("bmp", "image/bmp"),
            image("heic", "image/heic"),
            image("heif", "image/heif"),
            image("dng", "image/x-adobe-dng"),
            video("mp4", "video/mp4"),
            video("mov", "video/quicktime"),
            video("m4v", "video/x-m4v"),
            video("3gp", "video/3gpp"),
            video("avi", "video/x-msvideo"),
            video("mkv", "video/x-matroska"));

    private MediaTypeResolver() {
    }

    /**
     * @param originalFilename 客户端提交的文件名，可以带路径
     * @throws BusinessException 扩展名不在白名单内时抛 {@link MediaErrorCode#UNSUPPORTED_MEDIA_KIND}
     */
    public static ResolvedMediaType resolve(String originalFilename) {
        String extension = StringUtils.getFilenameExtension(StringUtils.getFilename(originalFilename));
        if (!StringUtils.hasText(extension)) {
            throw new BusinessException(MediaErrorCode.UNSUPPORTED_MEDIA_KIND);
        }
        ResolvedMediaType resolved = BY_EXTENSION.get(extension.toLowerCase(Locale.ROOT));
        if (resolved == null) {
            throw new BusinessException(MediaErrorCode.UNSUPPORTED_MEDIA_KIND);
        }
        return resolved;
    }

    private static Map.Entry<String, ResolvedMediaType> image(String extension, String contentType) {
        return Map.entry(extension, new ResolvedMediaType(MediaKind.IMAGE, contentType, extension));
    }

    private static Map.Entry<String, ResolvedMediaType> video(String extension, String contentType) {
        return Map.entry(extension, new ResolvedMediaType(MediaKind.VIDEO, contentType, extension));
    }

    /**
     * @param kind        大类
     * @param contentType 回传给客户端的 MIME 类型
     * @param extension   小写扩展名，参与存储键的生成
     */
    public record ResolvedMediaType(MediaKind kind, String contentType, String extension) {
    }
}
```

- [ ] **Step 5: 写 CapturedAtSource 与 CapturedAtResolver**

`echoes-web/src/main/java/com/echoes/web/media/CapturedAtSource.java`：

```java
package com.echoes.web.media;

/**
 * 拍摄时间的来源。
 *
 * <p>入库保留它，是为了将来排查"某张老照片为什么排错了位置"时不用靠猜。
 */
public enum CapturedAtSource {

    /** 客户端从系统相册读到的绝对时刻，最可信。 */
    CLIENT,

    /** 文件自带的 EXIF / MP4 元数据。 */
    EXIF,

    /** 前两者都拿不到，退回上传时刻。 */
    FALLBACK
}
```

`echoes-web/src/main/java/com/echoes/web/media/CapturedAtResolver.java`：

```java
package com.echoes.web.media;

import java.time.Duration;
import java.time.Instant;

/**
 * 决定一个媒体项最终用哪个"拍摄时间"排序。
 *
 * <p>spec 要求"补传的老照片按拍摄时间排在正确的历史位置，而不是堆在今天"，
 * 这个类就是那条需求的全部实现，所以刻意做成不依赖任何框架的纯函数，便于覆盖各种边界。
 *
 * <p>取值顺序：客户端时间 → 文件元数据时间 → 上传时刻。客户端排在前面，是因为
 * iOS 的 {@code PHAsset.creationDate} 与安卓的 {@code MediaStore.DATE_TAKEN} 都是带时区的
 * 绝对时刻；EXIF 的 {@code DateTimeOriginal} 反而不带时区、需要猜时区。
 */
public final class CapturedAtResolver {

    /** 允许的时钟误差：手机时间比服务器快一点是常事，超过一天就当它坏了。 */
    private static final Duration MAX_CLOCK_SKEW = Duration.ofDays(1);

    /** 早于此时间的候选值一律视为脏数据（元数据缺失时常见的 0 值）。 */
    private static final Instant EARLIEST_PLAUSIBLE = Instant.parse("1900-01-01T00:00:00Z");

    private CapturedAtResolver() {
    }

    public static Resolved resolve(Instant clientCapturedAt, Instant exifCapturedAt, Instant uploadedAt) {
        Instant upperBound = uploadedAt.plus(MAX_CLOCK_SKEW);
        if (isPlausible(clientCapturedAt, upperBound)) {
            return new Resolved(clientCapturedAt, CapturedAtSource.CLIENT);
        }
        if (isPlausible(exifCapturedAt, upperBound)) {
            return new Resolved(exifCapturedAt, CapturedAtSource.EXIF);
        }
        return new Resolved(uploadedAt, CapturedAtSource.FALLBACK);
    }

    private static boolean isPlausible(Instant candidate, Instant upperBound) {
        return candidate != null
                && candidate.isAfter(EARLIEST_PLAUSIBLE)
                && candidate.isBefore(upperBound);
    }

    public record Resolved(Instant capturedAt, CapturedAtSource source) {
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='MediaTypeResolverTest,CapturedAtResolverTest'`
Expected: `Tests run: 16, Failures: 0, Errors: 0`。

- [ ] **Step 7: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增媒体类型识别与拍摄时间取值规则"
```

---

## Task 3: 元数据提取与缩略图生成

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaMetadata.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaMetadataExtractor.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/ThumbnailGenerator.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaTestFixtures.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaMetadataExtractorTest.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/ThumbnailGeneratorTest.java`

**Interfaces:**
- Consumes: Task 1 的 `MediaProperties`
- Produces：
  - `record MediaMetadata(Instant capturedAt, Integer width, Integer height)`，常量 `MediaMetadata.EMPTY`
  - `MediaMetadataExtractor.extract(InputStreamSource content)` → `MediaMetadata`（**永不抛异常**，解析不了就返回 `EMPTY`）
  - `ThumbnailGenerator.generate(InputStreamSource source)` → `Optional<byte[]>`（JPEG 字节；源图解不开就返回 `Optional.empty()`）
  - 测试工具 `MediaTestFixtures.jpeg(int width, int height)` → `byte[]`、`MediaTestFixtures.fakeVideo()` → `byte[]`

**设计说明（实现者必读）**：

**两个组件都必须"优雅降级、绝不抛异常"**。它们服务的是 spec 的"不丢数据优先"：元数据读不出来、缩略图生成不了，都**不应该导致整次上传失败**——原图已经安全落盘了，那才是用户真正在乎的东西。所以：

- `MediaMetadataExtractor` 解析失败 → 返回 `MediaMetadata.EMPTY`，拍摄时间自然退回上一 Task 的 FALLBACK 分支。
- `ThumbnailGenerator` 解不开源图 → 返回 `Optional.empty()`，该媒体项的 `thumbnailKey` 为 null，网格上显示占位图。

**这不是理论上的边界，是主流场景**：iPhone 默认拍 HEIC，而 Java 的 ImageIO **原生解不了 HEIC**；视频更是一开始就解不了。这正是"客户端上传封面帧 `poster`"方案要解决的问题——Task 7 的规则是：**只要请求带了 `poster`，缩略图就一律用 `poster` 生成**；没带才拿原文件试。一条规则同时覆盖视频封面和 HEIC。

`InputStreamSource` 是 Spring 的顶层接口，`Resource` 和 `MultipartFile` **都实现了它**，所以这两个组件既能吃已落盘的 `Resource`，也能直接吃上传上来的 `MultipartFile`，不需要写任何适配代码。

Thumbnailator 从 0.4.9 起默认会读 EXIF Orientation 自动旋转，所以竖拍照片的缩略图不会躺倒，这里不需要额外处理。

**关于 EXIF 测试的诚实说明**：本 Task 的单测用**程序化生成的 JPEG**（`ImageIO.write`），它有分辨率但**没有 EXIF**，因此只能验证"读得到宽高""没有拍摄时间时返回 null""坏文件不抛异常"三件事。"EXIF 里有真实拍摄时间时能正确读出"这条无法在单测里覆盖（需要一张真实手机照片作为二进制夹具），改由 Task 11 的端到端验证用真机照片人工确认。取值顺序本身已在 Task 2 被完整覆盖。

- [ ] **Step 1: 写测试夹具工具**

`echoes-web/src/test/java/com/echoes/web/media/MediaTestFixtures.java`：

```java
package com.echoes.web.media;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * 测试用媒体字节。
 *
 * <p>刻意用程序生成而不是往仓库里塞二进制夹具：生成的 JPEG 有真实的分辨率信息，
 * 足以覆盖本工程需要的分支，也不会让仓库随测试增长而变胖。
 */
final class MediaTestFixtures {

    private MediaTestFixtures() {
    }

    /** 生成一张指定尺寸的 JPEG（无 EXIF）。 */
    static byte[] jpeg(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(32, 96, 160));
        graphics.fillRect(0, 0, width, height);
        graphics.setColor(Color.WHITE);
        graphics.fillOval(width / 4, height / 4, width / 2, height / 2);
        graphics.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "jpg", out);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }

    /** 一段不是真视频的字节，用来验证"解不开的内容不会把上传搞挂"。 */
    static byte[] fakeVideo() {
        return "这不是一个真正的 mp4，解析器应该优雅地放弃".getBytes(StandardCharsets.UTF_8);
    }
}
```

- [ ] **Step 2: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaMetadataExtractorTest.java`：

```java
package com.echoes.web.media;

import com.echoes.web.config.MediaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class MediaMetadataExtractorTest {

    private final MediaMetadataExtractor extractor =
            new MediaMetadataExtractor(new MediaProperties(512, 0.8f, ZoneId.of("Asia/Shanghai")));

    @Test
    void 应从JPEG中读出分辨率() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.jpeg(640, 480)));

        assertThat(metadata.width()).isEqualTo(640);
        assertThat(metadata.height()).isEqualTo(480);
    }

    @Test
    void 没有EXIF拍摄时间时应返回null而不是当前时间() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.jpeg(64, 64)));

        assertThat(metadata.capturedAt()).isNull();
    }

    @Test
    void 解析不了的内容应返回空元数据而不是抛异常() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(MediaTestFixtures.fakeVideo()));

        assertThat(metadata).isEqualTo(MediaMetadata.EMPTY);
    }

    @Test
    void 空内容也不应抛异常() {
        MediaMetadata metadata = extractor.extract(new ByteArrayResource(new byte[0]));

        assertThat(metadata).isEqualTo(MediaMetadata.EMPTY);
    }
}
```

`echoes-web/src/test/java/com/echoes/web/media/ThumbnailGeneratorTest.java`：

```java
package com.echoes.web.media;

import com.echoes.web.config.MediaProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ThumbnailGeneratorTest {

    private final ThumbnailGenerator generator =
            new ThumbnailGenerator(new MediaProperties(512, 0.8f, ZoneId.of("Asia/Shanghai")));

    @Test
    void 大图应被等比缩到长边不超过配置上限() throws IOException {
        Optional<byte[]> thumbnail = generator.generate(new ByteArrayResource(MediaTestFixtures.jpeg(2000, 1000)));

        assertThat(thumbnail).isPresent();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(thumbnail.get()));
        assertThat(image.getWidth()).isEqualTo(512);
        assertThat(image.getHeight()).isEqualTo(256);
    }

    @Test
    void 缩略图应显著小于原图() {
        byte[] original = MediaTestFixtures.jpeg(2000, 1000);

        Optional<byte[]> thumbnail = generator.generate(new ByteArrayResource(original));

        assertThat(thumbnail).isPresent();
        assertThat(thumbnail.get().length).isLessThan(original.length);
    }

    @Test
    void 解不开的内容应返回空而不是抛异常() {
        assertThat(generator.generate(new ByteArrayResource(MediaTestFixtures.fakeVideo()))).isEmpty();
    }

    @Test
    void 空内容应返回空() {
        assertThat(generator.generate(new ByteArrayResource(new byte[0]))).isEmpty();
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='MediaMetadataExtractorTest,ThumbnailGeneratorTest'`
Expected: 编译失败，找不到 `MediaMetadataExtractor` / `MediaMetadata` / `ThumbnailGenerator`。

- [ ] **Step 4: 写 MediaMetadata**

`echoes-web/src/main/java/com/echoes/web/media/MediaMetadata.java`：

```java
package com.echoes.web.media;

import java.time.Instant;

/**
 * 从文件里读到的元数据，读不到的字段一律为 null。
 *
 * @param capturedAt 元数据中的拍摄时间
 * @param width      像素宽
 * @param height     像素高
 */
public record MediaMetadata(Instant capturedAt, Integer width, Integer height) {

    /** 什么都没读到。 */
    public static final MediaMetadata EMPTY = new MediaMetadata(null, null, null);
}
```

- [ ] **Step 5: 写 MediaMetadataExtractor**

`echoes-web/src/main/java/com/echoes/web/media/MediaMetadataExtractor.java`：

```java
package com.echoes.web.media;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.jpeg.JpegDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.mp4.media.Mp4VideoDirectory;
import com.echoes.web.config.MediaProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * 读取媒体文件自带的元数据（拍摄时间、分辨率）。
 *
 * <p><b>本类永不向外抛异常</b>：元数据读不出来只是"排序依据少了一个候选、详情少两个字段"，
 * 绝不能因此让一次已经落盘成功的上传失败（spec：不丢数据优先）。
 *
 * <p>参数用 {@link InputStreamSource} 而不是 {@code Resource}，这样已落盘的文件和
 * 刚上传的 {@code MultipartFile} 都能直接传进来。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MediaMetadataExtractor {

    private final MediaProperties mediaProperties;

    public MediaMetadata extract(InputStreamSource content) {
        try (InputStream in = content.getInputStream()) {
            Metadata metadata = ImageMetadataReader.readMetadata(in);
            return new MediaMetadata(readCapturedAt(metadata), readWidth(metadata), readHeight(metadata));
        } catch (Exception ex) {
            log.debug("读取媒体元数据失败，按无元数据处理: {}", ex.toString());
            return MediaMetadata.EMPTY;
        }
    }

    /** EXIF 的 DateTimeOriginal 不带时区，用配置的时区解释；MP4 的创建时间本身就是 UTC。 */
    private Instant readCapturedAt(Metadata metadata) {
        ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        if (exif != null) {
            Date original = exif.getDateOriginal(TimeZone.getTimeZone(mediaProperties.exifFallbackZone()));
            if (original != null) {
                return original.toInstant();
            }
        }
        Mp4Directory mp4 = metadata.getFirstDirectoryOfType(Mp4Directory.class);
        if (mp4 != null) {
            Date created = mp4.getDate(Mp4Directory.TAG_CREATION_TIME, TimeZone.getTimeZone("UTC"));
            if (created != null) {
                return created.toInstant();
            }
        }
        return null;
    }

    private Integer readWidth(Metadata metadata) {
        return firstInt(metadata, List.of(
                new TagRef(ExifSubIFDDirectory.class, ExifSubIFDDirectory.TAG_EXIF_IMAGE_WIDTH),
                new TagRef(JpegDirectory.class, JpegDirectory.TAG_IMAGE_WIDTH),
                new TagRef(Mp4VideoDirectory.class, Mp4VideoDirectory.TAG_WIDTH)));
    }

    private Integer readHeight(Metadata metadata) {
        return firstInt(metadata, List.of(
                new TagRef(ExifSubIFDDirectory.class, ExifSubIFDDirectory.TAG_EXIF_IMAGE_HEIGHT),
                new TagRef(JpegDirectory.class, JpegDirectory.TAG_IMAGE_HEIGHT),
                new TagRef(Mp4VideoDirectory.class, Mp4VideoDirectory.TAG_HEIGHT)));
    }

    /** 按顺序找第一个能读出正整数的 tag。 */
    private Integer firstInt(Metadata metadata, List<TagRef> candidates) {
        for (TagRef candidate : candidates) {
            Directory directory = metadata.getFirstDirectoryOfType(candidate.directoryType());
            if (directory == null || !directory.containsTag(candidate.tag())) {
                continue;
            }
            Integer value = directory.getInteger(candidate.tag());
            if (value != null && value > 0) {
                return value;
            }
        }
        return null;
    }

    private record TagRef(Class<? extends Directory> directoryType, int tag) {
    }
}
```

- [ ] **Step 6: 写 ThumbnailGenerator**

`echoes-web/src/main/java/com/echoes/web/media/ThumbnailGenerator.java`：

```java
package com.echoes.web.media;

import com.echoes.web.config.MediaProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Optional;

/**
 * 生成网格用的 JPEG 缩略图。
 *
 * <p><b>只生成第二份文件，永远不碰原图</b>——spec 的"原图原样、不压缩"是硬约束。
 *
 * <p>解不开源图时返回 {@link Optional#empty()} 而不是抛异常。这不是罕见分支：
 * iPhone 默认拍的 HEIC、以及所有视频，Java 的 ImageIO 都解不开。这些情况下客户端应当
 * 随原文件带一张封面帧（{@code poster}），由 {@code MediaUploadService} 改用它作为源图。
 *
 * <p>Thumbnailator 会自动按 EXIF Orientation 旋转，竖拍照片的缩略图不会躺倒。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ThumbnailGenerator {

    private static final String OUTPUT_FORMAT = "jpg";

    private final MediaProperties mediaProperties;

    public Optional<byte[]> generate(InputStreamSource source) {
        try (InputStream in = source.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thumbnails.of(in)
                    .size(mediaProperties.thumbnailMaxEdge(), mediaProperties.thumbnailMaxEdge())
                    .keepAspectRatio(true)
                    .outputFormat(OUTPUT_FORMAT)
                    .outputQuality(mediaProperties.thumbnailQuality())
                    .toOutputStream(out);
            return Optional.of(out.toByteArray());
        } catch (Exception ex) {
            log.debug("生成缩略图失败，该项将没有缩略图: {}", ex.toString());
            return Optional.empty();
        }
    }
}
```

- [ ] **Step 7: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web test -Dtest='MediaMetadataExtractorTest,ThumbnailGeneratorTest'`
Expected: `Tests run: 8, Failures: 0, Errors: 0`。

若编译时报某个 metadata-extractor 常量不存在（不同小版本的 tag 常量名偶有差异），用 IDE 补全查看该 Directory 类的实际常量名后替换，**不要**改成反射或字符串查找。

- [ ] **Step 8: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增元数据提取与缩略图生成，二者均优雅降级"
```

---

## Task 4: 用 @CurrentUserId 统一拿到当前登录用户

**Files:**
- Modify: `echoes-common/src/main/java/com/echoes/common/constants/SecurityConstants.java`（新增 `USER_ID_CLAIM`）
- Modify: `echoes-web/src/main/java/com/echoes/web/security/JwtTokenService.java`（签发时写入 uid claim）
- Create: `echoes-web/src/main/java/com/echoes/web/security/CurrentUserId.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/CurrentUserIdArgumentResolver.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/config/WebConfig.java`（注册解析器）
- Modify: `echoes-web/src/main/java/com/echoes/web/user/UserController.java`（`/me` 改用 `@CurrentUserId`）
- Modify: `echoes-web/src/main/java/com/echoes/web/user/UserService.java`（新增 `getProfile(Long)`）
- Test: `echoes-web/src/test/java/com/echoes/web/security/JwtTokenServiceIT.java`（补 uid claim 断言）

**Interfaces:**
- Consumes: 已有的 `SecurityUser`、`JwtTokenService`、`JwtConfig`
- Produces（后续所有业务 Controller 都靠它拿身份）：
  - `SecurityConstants.USER_ID_CLAIM = "uid"`
  - `@CurrentUserId`（参数注解），用在 `Long` 类型的 Controller 方法参数上
  - `JwtTokenService.issueToken(SecurityUser user)`（**参数类型从 `UserDetails` 收窄为 `SecurityUser`**）
  - `UserService.getProfile(Long userId)` → `UserProfile`

**设计说明（实现者必读）**：

媒体接口每一次调用都要知道"我是谁"，才能做用户隔离。有两条路：每次请求拿用户名回库查一次，或者把用户 id 直接放进 JWT。**选后者**——JWT 已经签过名，claim 不可篡改；每个请求省一次数据库往返，对"网格滚动一次几十个缩略图请求"的场景差别明显。

不用静态方法 `SecurityUtils.currentUserId()` 而做成参数注解，是因为参数注解让 Controller 的签名**显式**写着它依赖当前用户，读代码和写测试都不用去猜。`SecurityUtils` 保留原样，它服务于别的场景。

`issueToken` 的参数从 `UserDetails` 收窄成 `SecurityUser`，因为 id 只有 `SecurityUser` 有。`AuthService` 本来就已经把 principal 转成了 `SecurityUser`，改完更直白。

JWT 里的数字 claim 解码回来可能是 `Long` 也可能是 `Integer`（取决于 Nimbus 的处理），所以解析器里**按 `Number` 取再 `longValue()`**，不要直接强转 `Long`。

- [ ] **Step 1: 写失败的测试**

修改 `echoes-web/src/test/java/com/echoes/web/security/JwtTokenServiceIT.java`，在已有断言后追加一行，并把测试方法名改掉：

```java
    @Test
    void 签发的token应能被解码且携带用户id用户名与角色() {
        SecurityUser user = new SecurityUser(1L, "echoes_user", "irrelevant", "小回声", UserRole.ADMIN, true);

        String token = jwtTokenService.issueToken(user);
        Jwt decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("echoes_user");
        assertThat(decoded.getClaimAsString(SecurityConstants.ROLE_CLAIM)).isEqualTo("ROLE_ADMIN");
        assertThat(decoded.getIssuer().toString()).isEqualTo("echoes-of-time");
        assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
        assertThat(((Number) decoded.getClaim(SecurityConstants.USER_ID_CLAIM)).longValue()).isEqualTo(1L);
    }
```

在 `echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java` 末尾追加一个测试，确保 `/me` 换实现后仍然正确：

```java
    @Test
    void 当前用户接口应返回登录者本人的资料() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String token = JsonPath.read(loginResult.getResponse().getContentAsString(), "$.data.accessToken");
        Long expectedId = userAccountRepository.findByUsername("family_mom").orElseThrow().getId();

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(expectedId))
                .andExpect(jsonPath("$.data.nickname").value("妈妈"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=JwtTokenServiceIT -DfailIfNoTests=false`
Expected: 断言失败——`decoded.getClaim("uid")` 为 null，报 NullPointerException 或类型转换失败。

- [ ] **Step 3: 加 USER_ID_CLAIM 常量**

`echoes-common/src/main/java/com/echoes/common/constants/SecurityConstants.java`，在 `ROLE_CLAIM` 之后追加：

```java
    /** JWT 中存放用户主键的 claim 名。业务接口靠它做用户隔离，避免每个请求都回库查一次。 */
    public static final String USER_ID_CLAIM = "uid";
```

改了 common 模块，后面要 `install` 才能被 web 看到（Step 8 会做）。

- [ ] **Step 4: 签发时写入 uid claim**

修改 `echoes-web/src/main/java/com/echoes/web/security/JwtTokenService.java`：把 `import org.springframework.security.core.userdetails.UserDetails;` 删掉，方法签名与 claims 改为：

```java
    public String issueToken(SecurityUser user) {
        Instant now = Instant.now();
        String roles = user.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.joining(" "));

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenTtl()))
                .claim(SecurityConstants.ROLE_CLAIM, roles)
                .claim(SecurityConstants.USER_ID_CLAIM, user.id())
                .build();

        return jwtEncoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }
```

`AuthService` 无需改动——它传进来的本来就是 `SecurityUser`。

- [ ] **Step 5: 写 @CurrentUserId 与解析器**

`echoes-web/src/main/java/com/echoes/web/security/CurrentUserId.java`：

```java
package com.echoes.web.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 注入当前登录用户的主键。
 *
 * <p>用法：{@code public ApiResponse<X> foo(@CurrentUserId Long ownerId) { ... }}
 *
 * <p>只能用在 {@code Long} 类型的参数上。值来自 JWT 的 {@code uid} claim，不查库。
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUserId {
}
```

`echoes-web/src/main/java/com/echoes/web/security/CurrentUserIdArgumentResolver.java`：

```java
package com.echoes.web.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.common.error.CommonErrorCode;
import com.echoes.common.exception.BusinessException;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** 把 JWT 里的 uid claim 解析成 Controller 方法参数。 */
@Component
public class CurrentUserIdArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUserId.class)
                && Long.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        // 数字 claim 解码回来可能是 Long 也可能是 Integer，按 Number 取最稳
        if (!(jwt.getClaim(SecurityConstants.USER_ID_CLAIM) instanceof Number userId)) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED, "登录凭证缺少用户标识，请重新登录");
        }
        return userId.longValue();
    }
}
```

- [ ] **Step 6: 注册解析器**

修改 `echoes-web/src/main/java/com/echoes/web/config/WebConfig.java`，让它实现 `WebMvcConfigurer`（保留已有的 `corsConfigurationSource` bean 不动）：

```java
package com.echoes.web.config;

import com.echoes.web.security.CurrentUserIdArgumentResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** Web 层通用配置。 */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final CurrentUserIdArgumentResolver currentUserIdArgumentResolver;

    /** 让 Controller 能直接声明 {@code @CurrentUserId Long ownerId} 参数。 */
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentUserIdArgumentResolver);
    }

    /**
     * CORS 配置。当前放开所有来源，方便 App 与后续网页端联调；
     * 正式部署时把 allowedOriginPatterns 收敛到实际域名。
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of("*"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
```

- [ ] **Step 7: 让 /api/users/me 改走 @CurrentUserId**

`echoes-web/src/main/java/com/echoes/web/user/UserService.java`，把 `getProfileByUsername` 换成按 id 查（`getProfileByUsername` 改完就没有调用方了，删掉）：

```java
    @Transactional(readOnly = true)
    public UserProfile getProfile(Long userId) {
        return userAccountRepository.findById(userId)
                .map(UserProfile::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }
```

`echoes-web/src/main/java/com/echoes/web/user/UserController.java`：

```java
package com.echoes.web.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.security.CurrentUserId;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前登录用户信息。 */
    @GetMapping("/me")
    public ApiResponse<UserProfile> currentUser(@CurrentUserId Long userId) {
        return ApiResponse.ok(userService.getProfile(userId));
    }
}
```

- [ ] **Step 8: 安装 common 并跑集成测试确认通过**

```powershell
.\mvnw.cmd install -DskipTests -pl echoes-common
.\mvnw.cmd -pl echoes-web verify
```

Expected: `BUILD SUCCESS`；`JwtTokenServiceIT`、`AuthControllerIT`（含新增的两个用例）全绿。需要 WSL 里的 PostgreSQL 容器在运行。

- [ ] **Step 9: 提交**

```powershell
git add echoes-common/src echoes-web/src
git commit -m "feat(security): JWT 写入用户 id 并提供 @CurrentUserId 参数注解"
```

---

## Task 5: 管理员创建与查看家庭成员账号

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserErrorCode.java`（从 `web/error/` 迁入）
- Delete: `echoes-web/src/main/java/com/echoes/web/error/UserErrorCode.java`（以及空掉的 `error/` 目录）
- Create: `echoes-web/src/main/java/com/echoes/web/user/dto/CreateUserRequest.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/user/UserService.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/user/UserController.java`
- Test: `echoes-web/src/test/java/com/echoes/web/user/UserAdminIT.java`

**Interfaces:**
- Consumes: Task 4 的 `@CurrentUserId`；已有的 `UserAccountRepository`、`PasswordEncoder`、`UserProfile`
- Produces：
  - `record CreateUserRequest(String username, String password, String nickname)`
  - `UserService.createAccount(CreateUserRequest request)` → `UserProfile`
  - `UserService.listAccounts()` → `List<UserProfile>`
  - `POST /api/users`（ADMIN）、`GET /api/users`（ADMIN）

**设计说明（实现者必读）**：

spec 明确"**管理员创建账号，无公开注册**"（00 决策 7）。所以：

- 两个接口都加 `@PreAuthorize("hasRole('ADMIN')")`（方法级安全已在 `SecurityConfig` 打开），**不要**把它们加进 `SecurityConstants.PUBLIC_PATHS`。
- `CreateUserRequest` **不含 `role` 字段**，创建出来的账号一律是 `USER`。让调用方指定角色等于开了一个提权入口，而 spec 里根本没有"再造一个管理员"的需求。
- `UserErrorCode` 现在放在 `com.echoes.web.error` 包里，和项目自己 README 第 3 条"在自己的 feature 里定义错误码"的约定不一致（`AuthErrorCode` 就在 `auth/` 包里）。本 Task 顺手把它挪进 `user/` 包，让约定和代码一致——这是用户"文件和代码放置合理"要求的一部分。挪动只需改 `UserService` 的 import。
- 用户名唯一性做**两道防线**：Service 里 `existsByUsername` 先查（给出友好的 `USER_2002` 提示），数据库唯一约束兜底（并发下由 `GlobalExceptionHandler` 的 `DataIntegrityViolationException` 分支转成 409）。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/user/UserAdminIT.java`：

```java
package com.echoes.web.user;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserAdminIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userAccountRepository.deleteAll();
        save("family_admin", "admin123456", "管理员", UserRole.ADMIN);
        save("family_son", "secret123", "儿子", UserRole.USER);
    }

    private void save(String username, String rawPassword, String nickname, UserRole role) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword(passwordEncoder.encode(rawPassword));
        account.setNickname(nickname);
        account.setRole(role);
        userAccountRepository.save(account);
    }

    private String tokenOf(String username, String rawPassword) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, rawPassword)))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    @Test
    void 管理员能创建家庭成员账号且新账号能立刻登录() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123","nickname":"妈妈"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.username").value("family_mom"))
                .andExpect(jsonPath("$.data.nickname").value("妈妈"))
                .andExpect(jsonPath("$.data.role").value("USER"));

        assertThat(tokenOf("family_mom", "secret123")).isNotBlank();
    }

    @Test
    void 创建时不返回也不存储明文密码() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_dad","password":"secret123","nickname":"爸爸"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("secret123");
        assertThat(userAccountRepository.findByUsername("family_dad").orElseThrow().getPassword())
                .isNotEqualTo("secret123");
    }

    @Test
    void 不填昵称时应回退成用户名() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_sis","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("family_sis"));
    }

    @Test
    void 用户名重复应返回409与业务错误码() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_son","password":"secret123","nickname":"重名"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_2002"));
    }

    @Test
    void 用户名或密码不合规应在进业务前被拦下() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ab","password":"123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"))
                .andExpect(jsonPath("$.data.username").isNotEmpty())
                .andExpect(jsonPath("$.data.password").isNotEmpty());
    }

    @Test
    void 普通用户创建账号应被拒绝() throws Exception {
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_son", "secret123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_hack","password":"secret123"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_0403"));

        assertThat(userAccountRepository.existsByUsername("family_hack")).isFalse();
    }

    @Test
    void 未登录创建账号应返回401() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_anon","password":"secret123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    @Test
    void 管理员能列出全部账号而普通用户不能() throws Exception {
        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_admin", "admin123456")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenOf("family_son", "secret123")))
                .andExpect(status().isForbidden());
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=UserAdminIT -DfailIfNoTests=false`
Expected: 大部分用例失败——`POST /api/users` 与 `GET /api/users` 尚不存在，返回 404/405。

- [ ] **Step 3: 把 UserErrorCode 挪进 user 包**

新建 `echoes-web/src/main/java/com/echoes/web/user/UserErrorCode.java`，内容与原文件相同、只改包名：

```java
package com.echoes.web.user;

import com.echoes.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 用户模块错误码。 */
@Getter
@RequiredArgsConstructor
public enum UserErrorCode implements ErrorCode {

    USER_NOT_FOUND("USER_2001", "用户不存在", HttpStatus.NOT_FOUND),
    USERNAME_ALREADY_EXISTS("USER_2002", "用户名已被占用", HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
```

删除旧文件与空目录：

```powershell
git rm echoes-web/src/main/java/com/echoes/web/error/UserErrorCode.java
```

然后把 `UserService.java` 里的 `import com.echoes.web.error.UserErrorCode;` 删掉（同包不需要 import）。

- [ ] **Step 4: 写 CreateUserRequest**

`echoes-web/src/main/java/com/echoes/web/user/dto/CreateUserRequest.java`：

```java
package com.echoes.web.user.dto;

import com.echoes.common.validation.Username;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 管理员创建家庭成员账号。
 *
 * <p>刻意没有 role 字段：spec 只要求"管理员创建家庭成员"，让调用方指定角色等于开一个提权入口。
 *
 * @param nickname 展示用昵称，留空时回退成用户名
 */
public record CreateUserRequest(

        @NotBlank(message = "用户名不能为空")
        @Username
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需在 6-64 位之间")
        String password,

        @Size(max = 64, message = "昵称最长 64 个字符")
        String nickname) {
}
```

- [ ] **Step 5: 补 UserService**

`echoes-web/src/main/java/com/echoes/web/user/UserService.java` 完整内容：

```java
package com.echoes.web.user;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.user.dto.CreateUserRequest;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public UserProfile getProfile(Long userId) {
        return userAccountRepository.findById(userId)
                .map(UserProfile::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<UserProfile> listAccounts() {
        return userAccountRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(UserProfile::from)
                .toList();
    }

    /** 创建家庭成员账号。角色固定为 USER，密码只以 BCrypt 密文入库。 */
    @Transactional
    public UserProfile createAccount(CreateUserRequest request) {
        if (userAccountRepository.existsByUsername(request.username())) {
            throw new BusinessException(UserErrorCode.USERNAME_ALREADY_EXISTS);
        }

        UserAccount account = new UserAccount();
        account.setUsername(request.username());
        account.setPassword(passwordEncoder.encode(request.password()));
        account.setNickname(StringUtils.hasText(request.nickname()) ? request.nickname() : request.username());
        account.setRole(UserRole.USER);
        UserAccount saved = userAccountRepository.save(account);

        log.info("已创建家庭成员账号 [{}]", saved.getUsername());
        return UserProfile.from(saved);
    }
}
```

- [ ] **Step 6: 补 UserController**

`echoes-web/src/main/java/com/echoes/web/user/UserController.java` 完整内容：

```java
package com.echoes.web.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.security.CurrentUserId;
import com.echoes.web.user.dto.CreateUserRequest;
import com.echoes.web.user.dto.UserProfile;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前登录用户信息。 */
    @GetMapping("/me")
    public ApiResponse<UserProfile> currentUser(@CurrentUserId Long userId) {
        return ApiResponse.ok(userService.getProfile(userId));
    }

    /** 管理员创建家庭成员账号。系统无公开注册，这是唯一的建号入口。 */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserProfile> createAccount(@Valid @RequestBody CreateUserRequest request) {
        return ApiResponse.ok(userService.createAccount(request));
    }

    /** 管理员查看已有账号，便于分发用户名/初始密码时对照。 */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<UserProfile>> listAccounts() {
        return ApiResponse.ok(userService.listAccounts());
    }
}
```

- [ ] **Step 7: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=UserAdminIT -DfailIfNoTests=false`
Expected: `Tests run: 8, Failures: 0, Errors: 0`。

- [ ] **Step 8: 跑全量确认没破坏已有测试**

Run: `.\mvnw.cmd clean verify`
Expected: `BUILD SUCCESS`。

- [ ] **Step 9: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(user): 管理员创建与查看家庭成员账号，错误码归位到 user 包"
```

---

## Task 6: MediaItem 实体、数据库迁移与游标仓储

**Files:**
- Create: `echoes-web/src/main/resources/db/migration/V2__init_media_item.sql`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaItem.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaItemRepository.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaCursor.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaCursorTest.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaItemRepositoryIT.java`

**Interfaces:**
- Consumes: Task 2 的 `MediaKind` / `CapturedAtSource` / `MediaErrorCode`；已有的 `BaseEntity`
- Produces（Task 7-10 全部依赖）：
  - 实体 `MediaItem`，属性：`ownerId`(Long) / `contentHash`(String) / `kind`(MediaKind) / `originalFilename`(String) / `contentType`(String) / `fileSize`(long) / `width`(Integer) / `height`(Integer) / `capturedAt`(Instant) / `capturedAtSource`(CapturedAtSource) / `storageKey`(String) / `thumbnailKey`(String)，另继承 `id` / `createdAt` / `updatedAt`
  - `MediaItemRepository`：`findByOwnerIdAndContentHash(Long, String)` → `Optional<MediaItem>`；`findByIdAndOwnerId(Long, Long)` → `Optional<MediaItem>`；`findExistingHashes(Long, Collection<String>)` → `Set<String>`；`findFirstPage(Long, Limit)` → `List<MediaItem>`；`findAfterCursor(Long, Instant, Long, Limit)` → `List<MediaItem>`
  - `record MediaCursor(Instant capturedAt, Long id)`，方法 `String encode()` / 静态 `MediaCursor decode(String)`

**设计说明（实现者必读）**：

**为什么用游标（keyset）分页而不是 `page/size` offset 分页**：这正是 spec 场景的要害——用户一边翻网格，App 一边在后台补传几年前的老照片，这些老照片会**插进列表中间**。offset 分页在底层数据插入后会出现**重复项和漏项**；keyset 分页用"上一页最后一条的 (拍摄时间, id)"当锚点，插入多少都不受影响。而且 `(owner_id, captured_at DESC, id DESC)` 复合索引让它在几十万行上也是走索引的常数级查询，offset 分页翻到深处则会越来越慢。

`id` 是排序第二键，用来给**拍摄时间完全相同**的项（连拍、同一秒导入的老照片）定一个稳定顺序，否则翻页会抖。

**精度陷阱**：PostgreSQL 的 `TIMESTAMPTZ` 是微秒精度，而游标里把时间编码成了毫秒。若两行的 `captured_at` 只差微秒，解码回来的锚点就会错位。解决办法是**入库时就把 `capturedAt` 截断到毫秒**（Task 7 的 `MediaUploadService` 负责，`truncatedTo(ChronoUnit.MILLIS)`），让库里的精度和游标精度一致。

`ownerId` 用普通 `Long` 而不是 `@ManyToOne UserAccount`：这些接口从来不需要用户对象，用关联只会带来懒加载与 N+1 的风险（何况本工程 `open-in-view: false`）。外键约束仍然在数据库层建着。

游标做成 Base64 的**不透明字符串**，客户端只负责原样回传，不解析、不构造。将来排序依据变了，服务端改编码即可，客户端不用跟着改。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaCursorTest.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaCursorTest {

    @Test
    void 编码后再解码应还原出原值() {
        MediaCursor original = new MediaCursor(Instant.parse("2019-05-01T08:30:00.123Z"), 4321L);

        assertThat(MediaCursor.decode(original.encode())).isEqualTo(original);
    }

    @Test
    void 游标应是对客户端不透明的URL安全字符串() {
        String encoded = new MediaCursor(Instant.parse("2019-05-01T08:30:00Z"), 1L).encode();

        assertThat(encoded)
                .doesNotContain("=", "+", "/")
                .doesNotContain("2019");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-base64!!", "", "YWJj", "MTIzNDU2"})
    void 非法游标应转成明确的业务错误而不是500(String cursor) {
        assertThatThrownBy(() -> MediaCursor.decode(cursor))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode().getCode())
                        .isEqualTo("MEDIA_4004"));
    }
}
```

`echoes-web/src/test/java/com/echoes/web/media/MediaItemRepositoryIT.java`：

```java
package com.echoes.web.media;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class MediaItemRepositoryIT {

    private static final Long OWNER = 1L;
    private static final Long OTHER_OWNER = 2L;

    @Autowired
    private MediaItemRepository mediaItemRepository;

    @Autowired
    private com.echoes.web.user.UserAccountRepository userAccountRepository;

    @BeforeEach
    void setUp() {
        mediaItemRepository.deleteAll();
        userAccountRepository.deleteAll();
        // media_item.owner_id 有外键，先把两个用户建出来
        saveUser("owner_one");
        saveUser("owner_two");
    }

    private Long saveUser(String username) {
        com.echoes.web.user.UserAccount account = new com.echoes.web.user.UserAccount();
        account.setUsername(username);
        account.setPassword("encoded");
        account.setNickname(username);
        account.setRole(com.echoes.web.user.UserRole.USER);
        return userAccountRepository.save(account).getId();
    }

    private MediaItem save(Long ownerId, String hashSeed, String capturedAt) {
        MediaItem item = new MediaItem();
        item.setOwnerId(ownerId);
        item.setContentHash(hashSeed.repeat(64).substring(0, 64));
        item.setKind(MediaKind.IMAGE);
        item.setOriginalFilename(hashSeed + ".jpg");
        item.setContentType("image/jpeg");
        item.setFileSize(1024L);
        item.setWidth(100);
        item.setHeight(200);
        item.setCapturedAt(Instant.parse(capturedAt));
        item.setCapturedAtSource(CapturedAtSource.CLIENT);
        item.setStorageKey("originals/" + ownerId + "/x/y/" + hashSeed + ".jpg");
        item.setThumbnailKey(null);
        return mediaItemRepository.saveAndFlush(item);
    }

    @Test
    void 保存后应能按归属与哈希查出并自动填充审计字段() {
        Long ownerId = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();

        MediaItem saved = save(ownerId, "a", "2019-05-01T00:00:00Z");

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(ownerId, saved.getContentHash())).isPresent();
    }

    @Test
    void 同一用户重复入库同一哈希应被唯一约束挡住() {
        Long ownerId = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        save(ownerId, "a", "2019-05-01T00:00:00Z");

        assertThatThrownBy(() -> save(ownerId, "a", "2020-05-01T00:00:00Z"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 不同用户可以各自持有同一份内容() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        Long two = userAccountRepository.findByUsername("owner_two").orElseThrow().getId();

        save(one, "a", "2019-05-01T00:00:00Z");
        save(two, "a", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(one, "a".repeat(64))).isPresent();
        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(two, "a".repeat(64))).isPresent();
    }

    @Test
    void 首页应按拍摄时间倒序返回且不包含别人的内容() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        Long two = userAccountRepository.findByUsername("owner_two").orElseThrow().getId();
        save(one, "a", "2019-05-01T00:00:00Z");
        save(one, "b", "2026-01-01T00:00:00Z");
        save(one, "c", "2022-07-07T00:00:00Z");
        save(two, "d", "2026-08-08T00:00:00Z");

        List<MediaItem> page = mediaItemRepository.findFirstPage(one, Limit.of(10));

        assertThat(page).extracting(MediaItem::getOriginalFilename)
                .containsExactly("b.jpg", "c.jpg", "a.jpg");
    }

    @Test
    void 游标之后应接着上一页继续返回() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        save(one, "a", "2019-05-01T00:00:00Z");
        MediaItem anchor = save(one, "b", "2026-01-01T00:00:00Z");
        save(one, "c", "2022-07-07T00:00:00Z");

        List<MediaItem> next = mediaItemRepository.findAfterCursor(
                one, anchor.getCapturedAt(), anchor.getId(), Limit.of(10));

        assertThat(next).extracting(MediaItem::getOriginalFilename).containsExactly("c.jpg", "a.jpg");
    }

    @Test
    void 拍摄时间相同的项应按id倒序稳定排列且游标不会漏项() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        MediaItem first = save(one, "a", "2020-01-01T00:00:00Z");
        MediaItem second = save(one, "b", "2020-01-01T00:00:00Z");

        assertThat(mediaItemRepository.findFirstPage(one, Limit.of(10)))
                .extracting(MediaItem::getId)
                .containsExactly(second.getId(), first.getId());
        assertThat(mediaItemRepository.findAfterCursor(one, second.getCapturedAt(), second.getId(), Limit.of(10)))
                .extracting(MediaItem::getId)
                .containsExactly(first.getId());
    }

    @Test
    void 查已存在的哈希应只返回本人拥有的那些() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        Long two = userAccountRepository.findByUsername("owner_two").orElseThrow().getId();
        save(one, "a", "2019-05-01T00:00:00Z");
        save(two, "b", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findExistingHashes(one, List.of("a".repeat(64), "b".repeat(64))))
                .containsExactly("a".repeat(64));
    }

    @Test
    void 按id取别人的内容应查不到() {
        Long one = userAccountRepository.findByUsername("owner_one").orElseThrow().getId();
        Long two = userAccountRepository.findByUsername("owner_two").orElseThrow().getId();
        MediaItem mine = save(one, "a", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findByIdAndOwnerId(mine.getId(), one)).isPresent();
        assertThat(mediaItemRepository.findByIdAndOwnerId(mine.getId(), two)).isEmpty();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dtest=MediaCursorTest -Dit.test=MediaItemRepositoryIT -DfailIfNoTests=false`
Expected: 编译失败，找不到 `MediaItem` / `MediaItemRepository` / `MediaCursor`。

- [ ] **Step 3: 写 Flyway 迁移脚本**

`echoes-web/src/main/resources/db/migration/V2__init_media_item.sql`：

```sql
-- 媒体项：一条记录 = 某个用户的一份已备份照片或视频
CREATE TABLE media_item
(
    id                 BIGSERIAL PRIMARY KEY,
    owner_id           BIGINT       NOT NULL REFERENCES user_account (id),
    content_hash       VARCHAR(64)  NOT NULL,
    kind               VARCHAR(16)  NOT NULL,
    original_filename  VARCHAR(255) NOT NULL,
    content_type       VARCHAR(128) NOT NULL,
    file_size          BIGINT       NOT NULL,
    width              INTEGER,
    height             INTEGER,
    captured_at        TIMESTAMPTZ  NOT NULL,
    captured_at_source VARCHAR(16)  NOT NULL,
    storage_key        VARCHAR(512) NOT NULL,
    thumbnail_key      VARCHAR(512),
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    -- 去重的唯一事实来源：同一个人上传同样的内容只会有一条记录
    CONSTRAINT uk_media_item_owner_hash UNIQUE (owner_id, content_hash)
);

-- 网格列表的唯一查询形态：按归属过滤 + 拍摄时间倒序 + id 倒序，游标分页全靠它走索引
CREATE INDEX idx_media_item_owner_captured ON media_item (owner_id, captured_at DESC, id DESC);

COMMENT ON TABLE media_item IS '媒体项：用户已备份的照片/视频';
COMMENT ON COLUMN media_item.content_hash IS '原文件内容的 SHA-256（小写十六进制），去重与完整性校验依据';
COMMENT ON COLUMN media_item.kind IS 'IMAGE=照片, VIDEO=视频';
COMMENT ON COLUMN media_item.captured_at IS '排序用的拍摄时间，已截断到毫秒以与分页游标精度一致';
COMMENT ON COLUMN media_item.captured_at_source IS 'CLIENT=客户端提供, EXIF=文件元数据, FALLBACK=退回上传时刻';
COMMENT ON COLUMN media_item.storage_key IS '原文件在 MediaStorage 中的键';
COMMENT ON COLUMN media_item.thumbnail_key IS '缩略图的键；为空表示这一项没有缩略图（如无封面帧的视频）';
```

- [ ] **Step 4: 写 MediaItem 实体**

`echoes-web/src/main/java/com/echoes/web/media/MediaItem.java`：

```java
package com.echoes.web.media;

import com.echoes.common.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 一份已备份的照片或视频。
 *
 * <p>{@code ownerId} 用普通 Long 而不是 {@code @ManyToOne}：本模块从不需要用户对象，
 * 用关联只会引入懒加载与 N+1 的风险（本工程 open-in-view 已关闭）。外键约束仍由数据库保证。
 */
@Getter
@Setter
@Entity
@Table(name = "media_item")
public class MediaItem extends BaseEntity {

    /** 归属用户。所有查询都必须带上它，这是用户隔离的落点。 */
    @Column(name = "owner_id", nullable = false, updatable = false)
    private Long ownerId;

    /** 原文件内容的 SHA-256（小写十六进制）。与 ownerId 组成唯一键，是去重的依据。 */
    @Column(name = "content_hash", nullable = false, updatable = false, length = 64)
    private String contentHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MediaKind kind;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column
    private Integer width;

    @Column
    private Integer height;

    /** 排序依据。已截断到毫秒，与分页游标的精度保持一致。 */
    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "captured_at_source", nullable = false, length = 16)
    private CapturedAtSource capturedAtSource;

    @Column(name = "storage_key", nullable = false, length = 512)
    private String storageKey;

    /** 为空表示这一项没有缩略图（例如客户端没提供封面帧的视频）。 */
    @Column(name = "thumbnail_key", length = 512)
    private String thumbnailKey;
}
```

- [ ] **Step 5: 写 MediaItemRepository**

`echoes-web/src/main/java/com/echoes/web/media/MediaItemRepository.java`：

```java
package com.echoes.web.media;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 媒体项仓储。
 *
 * <p><b>约定：每个查询方法都必须带 ownerId 条件</b>，这是用户隔离的最后一道防线。
 */
public interface MediaItemRepository extends JpaRepository<MediaItem, Long> {

    /** 去重查询：这个用户是不是已经有这份内容了。 */
    Optional<MediaItem> findByOwnerIdAndContentHash(Long ownerId, String contentHash);

    /** 按 id 取自己的媒体项。别人的会查不到，调用方据此返回 404 而不是 403。 */
    Optional<MediaItem> findByIdAndOwnerId(Long id, Long ownerId);

    /** 批量去重检查：从给定哈希里挑出这个用户已经有的。 */
    @Query("select m.contentHash from MediaItem m where m.ownerId = :ownerId and m.contentHash in :hashes")
    Set<String> findExistingHashes(@Param("ownerId") Long ownerId,
                                   @Param("hashes") Collection<String> hashes);

    /** 网格第一页。 */
    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findFirstPage(@Param("ownerId") Long ownerId, Limit limit);

    /**
     * 网格后续页：取排在锚点之后的项。
     *
     * <p>keyset 分页而非 offset 分页——后台补传会把老照片插进列表中间，
     * offset 分页在这种情况下会重复和漏项。
     */
    @Query("""
            select m from MediaItem m
            where m.ownerId = :ownerId
              and (m.capturedAt < :capturedAt
                   or (m.capturedAt = :capturedAt and m.id < :id))
            order by m.capturedAt desc, m.id desc
            """)
    List<MediaItem> findAfterCursor(@Param("ownerId") Long ownerId,
                                    @Param("capturedAt") Instant capturedAt,
                                    @Param("id") Long id,
                                    Limit limit);
}
```

- [ ] **Step 6: 写 MediaCursor**

`echoes-web/src/main/java/com/echoes/web/media/MediaCursor.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * 网格分页游标：上一页最后一项的 (拍摄时间, 主键)。
 *
 * <p>编码成 Base64 是为了让客户端把它当作**不透明字符串**原样回传。
 * 将来排序依据变了，只改服务端即可，客户端不用跟着改。
 *
 * <p>时间按毫秒编码；入库时 {@code capturedAt} 也已截断到毫秒，两边精度一致，
 * 不会因为数据库的微秒精度导致锚点错位。
 */
public record MediaCursor(Instant capturedAt, Long id) {

    private static final String SEPARATOR = ":";

    public String encode() {
        String raw = capturedAt.toEpochMilli() + SEPARATOR + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BusinessException 游标不可解析时抛 {@link MediaErrorCode#INVALID_CURSOR}
     */
    public static MediaCursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split(SEPARATOR);
            if (parts.length != 2) {
                throw new IllegalArgumentException("游标应由时间与主键两段组成");
            }
            return new MediaCursor(Instant.ofEpochMilli(Long.parseLong(parts[0])), Long.parseLong(parts[1]));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(MediaErrorCode.INVALID_CURSOR,
                    MediaErrorCode.INVALID_CURSOR.getMessage(), ex);
        }
    }
}
```

- [ ] **Step 7: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dtest=MediaCursorTest -Dit.test=MediaItemRepositoryIT -DfailIfNoTests=false`
Expected: `MediaCursorTest` 6 个用例、`MediaItemRepositoryIT` 8 个用例全绿。

若启动时报 Hibernate schema validation 失败，说明实体与 `V2` 脚本对不上，按报错信息核对列名与类型——**改实体或改脚本都可以，但脚本一旦提交过就只能新增 V3 来改**。本 Task 尚未提交，直接改 V2 即可。

- [ ] **Step 8: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增 media_item 表、实体与游标分页仓储"
```

---

## Task 7: 原图上传接口 POST /api/media

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/MediaItemView.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/MediaUploadResult.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaUploadService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaController.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaIntegrationTestSupport.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaUploadIT.java`

**Interfaces:**
- Consumes: Task 1 `MediaStorage`/`StorageKeys`/`StagedContent`；Task 2 `MediaTypeResolver`/`CapturedAtResolver`/`MediaErrorCode`/`MediaConstants`；Task 3 `MediaMetadataExtractor`/`ThumbnailGenerator`；Task 4 `@CurrentUserId`；Task 6 `MediaItem`/`MediaItemRepository`
- Produces（Task 8-10 依赖）：
  - `record MediaItemView(Long id, String kind, String originalFilename, String contentType, long fileSize, Integer width, Integer height, Instant capturedAt, String contentHash, boolean thumbnailReady)`，静态工厂 `MediaItemView.from(MediaItem)`
  - `record MediaUploadResult(MediaItemView item, boolean deduplicated)`
  - `MediaUploadService.upload(Long ownerId, MultipartFile file, MultipartFile poster, Instant clientCapturedAt, String expectedHash)` → `MediaUploadResult`
  - `POST /api/media`（multipart，字段 `file` 必填、`poster` 可选、`capturedAt` 可选、`contentHash` 可选）
  - 测试基类 `MediaIntegrationTestSupport`（`tokenOf(...)`、`ownerId(...)`、`uploadJpeg(...)` 等 helper）

**设计说明（实现者必读）**：

**上传的完整流程与每一步的理由**：

1. `MediaTypeResolver.resolve(filename)` —— 先卡类型，认不出来直接 415，不浪费磁盘。
2. `mediaStorage.stage(file)` —— **一遍流式**读取：边写暂存文件边算 SHA-256。几 GB 的视频不进内存。
3. 若客户端带了 `contentHash`，比对；**不一致直接 400**。这是"不丢数据"的具体落点：弱网下传坏的文件绝不能被当成"已备份"记下来，否则用户手机里删掉原件就真丢了。
4. 查 `(ownerId, hash)` —— 命中就丢弃暂存文件、**直接返回已有记录**，`deduplicated = true`。这就是 spec 的"反复打开 App 不会重复上传"与"中断后续传剩余项"两条需求的服务端底座：**重传是完全安全的幂等操作**，客户端不确定时重传一次即可，代价只是一次上传带宽。
5. `promote` 转正 —— 同盘改名，字节不再拷贝。
6. 读元数据、生成缩略图 —— 两者都不会抛异常（Task 3），失败只是少两个字段/没缩略图，**不影响已落盘的原图**。
7. 落库。

**`@Transactional` 刻意没有加在 `upload` 上**。原因：并发上传同一份内容时会撞唯一约束，我们希望捕获后**重新查一次**并按"去重命中"返回，让客户端拿到正常结果。但如果整个方法在一个事务里，约束冲突会把事务标成 rollback-only，后续那次查询根本执行不了。方法内只有一次 `saveAndFlush`，它自带事务，本来就是原子的，没有需要跨语句保证的一致性。

**缩略图源的唯一规则**：请求带了 `poster` 就一律用 `poster` 生成缩略图，没带才拿原文件试。一条规则同时解决视频封面和 iPhone HEIC（Java 解不开）两个问题。

**`capturedAt` 入库前 `truncatedTo(ChronoUnit.MILLIS)`**，与分页游标的精度对齐（见 Task 6 设计说明）。

- [ ] **Step 1: 写集成测试基类**

`echoes-web/src/test/java/com/echoes/web/media/MediaIntegrationTestSupport.java`：

```java
package com.echoes.web.media;

import com.echoes.web.user.UserAccount;
import com.echoes.web.user.UserAccountRepository;
import com.echoes.web.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * media 集成测试的共同基类。
 *
 * <p>所有 media IT 用**完全相同**的 {@code @TestPropertySource}，这样 Spring 只会建一份
 * 应用上下文，整套 IT 跑得快很多。新增 media IT 时请一律继承本类，不要自己另写一套注解。
 *
 * <p>数据库来自 {@code src/test/resources/application.yml} 指向的 echoes_of_time_test，
 * 由所有 IT 共享，所以 {@link #resetData()} 每次都要把表清干净。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "echoes.storage.root=${java.io.tmpdir}/echoes-of-time-test/media")
abstract class MediaIntegrationTestSupport {

    protected static final String MOM = "family_mom";
    protected static final String DAD = "family_dad";
    protected static final String PASSWORD = "secret123";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected MediaItemRepository mediaItemRepository;

    @Autowired
    protected UserAccountRepository userAccountRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @BeforeEach
    void resetData() {
        mediaItemRepository.deleteAll();
        userAccountRepository.deleteAll();
        createUser(MOM, "妈妈");
        createUser(DAD, "爸爸");
    }

    private void createUser(String username, String nickname) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword(passwordEncoder.encode(PASSWORD));
        account.setNickname(nickname);
        account.setRole(UserRole.USER);
        userAccountRepository.save(account);
    }

    protected Long ownerId(String username) {
        return userAccountRepository.findByUsername(username).orElseThrow().getId();
    }

    protected String tokenOf(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
    }

    protected MockMultipartFile jpegPart(String name, String filename, int width, int height) {
        return new MockMultipartFile(name, filename, "image/jpeg", MediaTestFixtures.jpeg(width, height));
    }

    /** 上传一张 JPEG 并返回响应 JSON，供各用例自行断言。 */
    protected String uploadJpeg(String username, String filename, int width, int height, String capturedAt)
            throws Exception {
        var request = multipart("/api/media")
                .file(jpegPart("file", filename, width, height))
                .header("Authorization", "Bearer " + tokenOf(username));
        if (capturedAt != null) {
            request = request.param("capturedAt", capturedAt);
        }
        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }
}
```

- [ ] **Step 2: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaUploadIT.java`：

```java
package com.echoes.web.media;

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
```

- [ ] **Step 3: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaUploadIT -DfailIfNoTests=false`
Expected: 编译失败或全部 404——`POST /api/media` 还不存在。

- [ ] **Step 4: 写两个 DTO**

`echoes-web/src/main/java/com/echoes/web/media/dto/MediaItemView.java`：

```java
package com.echoes.web.media.dto;

import com.echoes.web.media.MediaItem;

import java.time.Instant;

/**
 * 对外暴露的媒体项信息。
 *
 * <p>不暴露 storageKey / thumbnailKey——那是服务端内部的存储细节，客户端只需要用
 * {@code /api/media/{id}/thumbnail} 与 {@code /api/media/{id}/original} 取内容。
 *
 * @param contentHash    回传给客户端，便于它在本地建立"这张已经备份过"的映射
 * @param thumbnailReady 为 false 时客户端应显示占位图
 */
public record MediaItemView(Long id,
                            String kind,
                            String originalFilename,
                            String contentType,
                            long fileSize,
                            Integer width,
                            Integer height,
                            Instant capturedAt,
                            String contentHash,
                            boolean thumbnailReady) {

    public static MediaItemView from(MediaItem item) {
        return new MediaItemView(
                item.getId(),
                item.getKind().name(),
                item.getOriginalFilename(),
                item.getContentType(),
                item.getFileSize(),
                item.getWidth(),
                item.getHeight(),
                item.getCapturedAt(),
                item.getContentHash(),
                item.getThumbnailKey() != null);
    }
}
```

`echoes-web/src/main/java/com/echoes/web/media/dto/MediaUploadResult.java`：

```java
package com.echoes.web.media.dto;

/**
 * 上传结果。
 *
 * @param deduplicated true 表示服务端本来就有这份内容，本次没有新增。
 *                     迭代一不要求把它展示给用户（去重的界面提示属于迭代二），
 *                     但机制必须存在，客户端可据此跳过后续处理。
 */
public record MediaUploadResult(MediaItemView item, boolean deduplicated) {
}
```

- [ ] **Step 5: 写 MediaUploadService**

`echoes-web/src/main/java/com/echoes/web/media/MediaUploadService.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.media.dto.MediaItemView;
import com.echoes.web.media.dto.MediaUploadResult;
import com.echoes.web.storage.MediaStorage;
import com.echoes.web.storage.StagedContent;
import com.echoes.web.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * 上传一份照片或视频。
 *
 * <p><b>本方法刻意没有 {@code @Transactional}。</b>并发上传同一份内容会撞唯一约束，
 * 我们要在捕获后重新查一次、按"去重命中"返回给客户端；如果整个方法在一个事务里，
 * 冲突会把事务标成 rollback-only，那次补查根本执行不了。方法内只有一次写库操作，
 * 它自身就是原子的，没有需要跨语句保证的一致性。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaUploadService {

    private static final int MAX_FILENAME_LENGTH = 255;

    private final MediaStorage mediaStorage;
    private final MediaItemRepository mediaItemRepository;
    private final MediaMetadataExtractor mediaMetadataExtractor;
    private final ThumbnailGenerator thumbnailGenerator;

    /**
     * @param poster           客户端提供的封面帧，可为 null。一旦提供就用它生成缩略图——
     *                         视频和 iPhone 的 HEIC，Java 都解不开原文件
     * @param clientCapturedAt 客户端从系统相册读到的拍摄时刻，可为 null
     * @param expectedHash     客户端算的 SHA-256，可为 null；提供时服务端会核对，不一致直接拒收
     */
    public MediaUploadResult upload(Long ownerId, MultipartFile file, MultipartFile poster,
                                    Instant clientCapturedAt, String expectedHash) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(MediaErrorCode.EMPTY_FILE);
        }
        MediaTypeResolver.ResolvedMediaType resolved = MediaTypeResolver.resolve(file.getOriginalFilename());

        // 一遍流式读取：边写暂存文件边算哈希，几 GB 的视频也不进内存
        StagedContent staged = mediaStorage.stage(file);
        boolean promoted = false;
        try {
            verifyHash(staged, expectedHash);

            Optional<MediaItem> existing =
                    mediaItemRepository.findByOwnerIdAndContentHash(ownerId, staged.sha256Hex());
            if (existing.isPresent()) {
                log.debug("内容已备份过，跳过写入 owner={} hash={}", ownerId, staged.sha256Hex());
                return new MediaUploadResult(MediaItemView.from(existing.get()), true);
            }

            String storageKey = StorageKeys.original(ownerId, staged.sha256Hex(), resolved.extension());
            mediaStorage.promote(staged, storageKey);
            promoted = true;

            return new MediaUploadResult(
                    persist(ownerId, file, poster, clientCapturedAt, resolved, staged, storageKey),
                    false);
        } finally {
            if (!promoted) {
                mediaStorage.discard(staged);
            }
        }
    }

    private void verifyHash(StagedContent staged, String expectedHash) {
        if (StringUtils.hasText(expectedHash) && !expectedHash.equalsIgnoreCase(staged.sha256Hex())) {
            // 弱网传坏的文件绝不能被记成"已备份"——用户可能据此删掉手机上的原件
            throw new BusinessException(MediaErrorCode.CONTENT_HASH_MISMATCH);
        }
    }

    private MediaItemView persist(Long ownerId, MultipartFile file, MultipartFile poster,
                                  Instant clientCapturedAt, MediaTypeResolver.ResolvedMediaType resolved,
                                  StagedContent staged, String storageKey) {
        MediaMetadata metadata = mediaMetadataExtractor.extract(mediaStorage.load(storageKey));
        String thumbnailKey = buildThumbnail(ownerId, poster, staged, storageKey);

        CapturedAtResolver.Resolved capturedAt =
                CapturedAtResolver.resolve(clientCapturedAt, metadata.capturedAt(), Instant.now());

        MediaItem item = new MediaItem();
        item.setOwnerId(ownerId);
        item.setContentHash(staged.sha256Hex());
        item.setKind(resolved.kind());
        item.setOriginalFilename(safeFilename(file.getOriginalFilename()));
        item.setContentType(resolved.contentType());
        item.setFileSize(staged.size());
        item.setWidth(metadata.width());
        item.setHeight(metadata.height());
        // 截断到毫秒，与分页游标的精度对齐
        item.setCapturedAt(capturedAt.capturedAt().truncatedTo(ChronoUnit.MILLIS));
        item.setCapturedAtSource(capturedAt.source());
        item.setStorageKey(storageKey);
        item.setThumbnailKey(thumbnailKey);

        try {
            return MediaItemView.from(mediaItemRepository.saveAndFlush(item));
        } catch (DataIntegrityViolationException ex) {
            // 并发下另一个请求先落库了。原文件内容寻址、字节相同，直接返回它已有的那条
            return mediaItemRepository.findByOwnerIdAndContentHash(ownerId, staged.sha256Hex())
                    .map(MediaItemView::from)
                    .orElseThrow(() -> ex);
        }
    }

    /** 有封面帧就用封面帧，没有才拿原文件试。都生成不了就返回 null，客户端显示占位图。 */
    private String buildThumbnail(Long ownerId, MultipartFile poster,
                                  StagedContent staged, String storageKey) {
        var source = (poster != null && !poster.isEmpty()) ? poster : mediaStorage.load(storageKey);
        Optional<byte[]> thumbnail = thumbnailGenerator.generate(source);
        if (thumbnail.isEmpty()) {
            return null;
        }
        String thumbnailKey = StorageKeys.thumbnail(ownerId, staged.sha256Hex());
        mediaStorage.store(thumbnailKey, thumbnail.get());
        return thumbnailKey;
    }

    /** 只留文件名本身，去掉任何路径成分，并截到列长度上限。 */
    private String safeFilename(String originalFilename) {
        String filename = StringUtils.getFilename(originalFilename);
        if (!StringUtils.hasText(filename)) {
            return "unnamed";
        }
        return filename.length() > MAX_FILENAME_LENGTH
                ? filename.substring(0, MAX_FILENAME_LENGTH)
                : filename;
    }
}
```

- [ ] **Step 6: 写 MediaController（本 Task 只放上传接口，Task 8/9 会往里加）**

`echoes-web/src/main/java/com/echoes/web/media/MediaController.java`：

```java
package com.echoes.web.media;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.media.dto.MediaUploadResult;
import com.echoes.web.security.CurrentUserId;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;

/** 相册的 JSON 接口。二进制内容读取在 {@link MediaContentController}。 */
@RestController
@RequestMapping("/api/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaUploadService mediaUploadService;

    /**
     * 上传一份照片或视频，原图原样保存。
     *
     * <p><b>幂等</b>：同一用户重复上传同一份内容不会产生第二条记录，返回值的
     * {@code deduplicated} 会是 true。客户端中断后重传整项是完全安全的。
     *
     * @param file        原文件，必填
     * @param poster      封面帧，可选。视频必须提供，HEIC 强烈建议提供，否则不会有缩略图
     * @param capturedAt  客户端读到的拍摄时刻（ISO-8601，如 {@code 2019-05-01T08:30:00Z}），可选但强烈建议
     * @param contentHash 客户端算的 SHA-256，可选；提供后服务端会核对，能挡住传输过程中损坏的文件
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MediaUploadResult> upload(
            @CurrentUserId Long ownerId,
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "poster", required = false) MultipartFile poster,
            @RequestParam(value = "capturedAt", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant capturedAt,
            @RequestParam(value = "contentHash", required = false) String contentHash) {
        return ApiResponse.ok(mediaUploadService.upload(ownerId, file, poster, capturedAt, contentHash));
    }
}
```

- [ ] **Step 7: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaUploadIT -DfailIfNoTests=false`
Expected: `Tests run: 12, Failures: 0, Errors: 0`。

若 `capturedAt` 参数绑定失败（报无法从 String 转 Instant），把 `@DateTimeFormat` 换成接收 `String` 再在 Controller 里 `Instant.parse(...)`——但先确认不是测试传参格式的问题（必须是带 `Z` 或偏移量的完整 ISO-8601）。

- [ ] **Step 8: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增原图上传接口，按内容哈希幂等去重"
```

---

## Task 8: 同步检查接口 POST /api/media/sync/check

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/SyncCheckRequest.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/SyncCheckResponse.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaQueryService.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/media/MediaController.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaSyncCheckIT.java`

**Interfaces:**
- Consumes: Task 6 `MediaItemRepository.findExistingHashes`；Task 2 `MediaConstants`；Task 7 的 `MediaController`
- Produces（Task 9 会往 `MediaQueryService` 里继续加方法）：
  - `record SyncCheckRequest(List<String> hashes)`
  - `record SyncCheckResponse(List<String> missing)`
  - `MediaQueryService.findMissing(Long ownerId, List<String> hashes)` → `SyncCheckResponse`
  - `POST /api/media/sync/check`

**设计说明（实现者必读）**：

这个接口是 spec 4.2 整节的机制底座——"打开即同步""不重复上传""中断后续传剩余项"三条需求在服务端其实是**同一个动作**：App 启动后把本机相册里每一项的 SHA-256 报上来，服务端回答哪些还没有，App 只传这些。中断过、漏传过、重装过、换机了，下次打开重新问一遍即可，不需要服务端保存任何会话状态。

几个刻意的取舍：

- **用 POST 而不是 GET**：一次要提交几百个 64 字符的哈希，URL 装不下。
- **单次上限 500**（`MediaConstants.SYNC_CHECK_MAX_HASHES`）：`IN (...)` 参数过多会让 PostgreSQL 的执行计划变差，也给了客户端一个明确的分批契约。超限由 `@Size` 拦下，返回 `COMMON_0400`。
- **哈希统一按小写比较**：入库时存的是 `HexFormat` 产出的小写；请求里若给了大写，服务端**先转小写再查**，否则会误判成"没备份过"从而重复上传。
- **返回的 `missing` 保持请求里的顺序并去重**，客户端可以直接按这个顺序排上传队列。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaSyncCheckIT.java`：

```java
package com.echoes.web.media;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaSyncCheckIT extends MediaIntegrationTestSupport {

    private static final String UNKNOWN_HASH_A = "1".repeat(64);
    private static final String UNKNOWN_HASH_B = "2".repeat(64);

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private String check(String username, String... hashes) throws Exception {
        String body = """
                {"hashes":[%s]}
                """.formatted(java.util.Arrays.stream(hashes)
                .map(hash -> "\"" + hash + "\"")
                .collect(Collectors.joining(",")));
        return mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(username))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void 全部没备份过时应原样返回所有哈希() throws Exception {
        String body = check(MOM, UNKNOWN_HASH_A, UNKNOWN_HASH_B);

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data.missing"))
                .containsExactly(UNKNOWN_HASH_A, UNKNOWN_HASH_B);
    }

    @Test
    void 已备份过的哈希不应出现在待传列表里() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(200, 200);
        mockMvc.perform(multipart("/api/media")
                        .file(new org.springframework.mock.web.MockMultipartFile(
                                "file", "DONE.jpg", "image/jpeg", content))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk());

        String body = check(MOM, sha256(content), UNKNOWN_HASH_A);

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data.missing"))
                .containsExactly(UNKNOWN_HASH_A);
    }

    @Test
    void 大写哈希也应能匹配上已备份的内容() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(210, 210);
        mockMvc.perform(multipart("/api/media")
                        .file(new org.springframework.mock.web.MockMultipartFile(
                                "file", "UPPER.jpg", "image/jpeg", content))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk());

        String body = check(MOM, sha256(content).toUpperCase());

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data.missing")).isEmpty();
    }

    @Test
    void 别人备份过不算我备份过() throws Exception {
        byte[] content = MediaTestFixtures.jpeg(220, 220);
        mockMvc.perform(multipart("/api/media")
                        .file(new org.springframework.mock.web.MockMultipartFile(
                                "file", "HERS.jpg", "image/jpeg", content))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk());

        String body = check(DAD, sha256(content));

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data.missing"))
                .containsExactly(sha256(content));
    }

    @Test
    void 重复提交同一个哈希应只返回一次() throws Exception {
        String body = check(MOM, UNKNOWN_HASH_A, UNKNOWN_HASH_A);

        assertThat((java.util.List<String>) JsonPath.read(body, "$.data.missing"))
                .containsExactly(UNKNOWN_HASH_A);
    }

    @Test
    void 超过单次上限应被拦下() throws Exception {
        String[] tooMany = IntStream.range(0, MediaConstants.SYNC_CHECK_MAX_HASHES + 1)
                .mapToObj(i -> String.format("%064x", i))
                .toArray(String[]::new);
        String body = """
                {"hashes":[%s]}
                """.formatted(java.util.Arrays.stream(tooMany)
                .map(hash -> "\"" + hash + "\"")
                .collect(Collectors.joining(",")));

        mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 格式不是SHA256的哈希应被拦下() throws Exception {
        mockMvc.perform(post("/api/media/sync/check")
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"hashes":["not-a-hash"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"));
    }

    @Test
    void 未登录查缺应返回401() throws Exception {
        mockMvc.perform(post("/api/media/sync/check")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("""
                                {"hashes":["%s"]}
                                """.formatted(UNKNOWN_HASH_A)))
                .andExpect(status().isUnauthorized());
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaSyncCheckIT -DfailIfNoTests=false`
Expected: 全部 404——`POST /api/media/sync/check` 还不存在。

- [ ] **Step 3: 写两个 DTO**

`echoes-web/src/main/java/com/echoes/web/media/dto/SyncCheckRequest.java`：

```java
package com.echoes.web.media.dto;

import com.echoes.web.media.MediaConstants;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 查缺请求：客户端报上本机相册里每一项的内容哈希。
 *
 * @param hashes SHA-256 的十六进制串，大小写均可。单次上限见
 *               {@link MediaConstants#SYNC_CHECK_MAX_HASHES}，超出请分批提交
 */
public record SyncCheckRequest(

        @NotEmpty(message = "至少要提交一个内容哈希")
        @Size(max = MediaConstants.SYNC_CHECK_MAX_HASHES,
                message = "单次最多提交 " + MediaConstants.SYNC_CHECK_MAX_HASHES + " 个内容哈希")
        List<@Pattern(regexp = MediaConstants.CONTENT_HASH_PATTERN,
                message = "内容哈希必须是 64 位十六进制的 SHA-256") String> hashes) {
}
```

`echoes-web/src/main/java/com/echoes/web/media/dto/SyncCheckResponse.java`：

```java
package com.echoes.web.media.dto;

import java.util.List;

/**
 * 查缺结果。
 *
 * @param missing 还没备份、需要上传的哈希。顺序与请求一致且已去重，客户端可直接当作上传队列
 */
public record SyncCheckResponse(List<String> missing) {
}
```

- [ ] **Step 4: 写 MediaQueryService（本 Task 先只有查缺，Task 9 会加列表）**

`echoes-web/src/main/java/com/echoes/web/media/MediaQueryService.java`：

```java
package com.echoes.web.media;

import com.echoes.web.media.dto.SyncCheckResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 相册的读取侧逻辑。 */
@Service
@RequiredArgsConstructor
public class MediaQueryService {

    private final MediaItemRepository mediaItemRepository;

    /**
     * 从客户端报上来的哈希里挑出还没备份的。
     *
     * <p>这是"打开即同步""不重复上传""中断后续传剩余项"三条需求共同的机制：
     * 服务端不保存任何同步会话，客户端每次打开重新问一遍即可。
     */
    @Transactional(readOnly = true)
    public SyncCheckResponse findMissing(Long ownerId, List<String> hashes) {
        // 入库的哈希一律小写，请求里给了大写就必须先归一，否则会误判成"没备份过"而重复上传
        List<String> normalized = hashes.stream()
                .map(hash -> hash.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();

        Set<String> existing = mediaItemRepository.findExistingHashes(ownerId, normalized);
        return new SyncCheckResponse(normalized.stream()
                .filter(hash -> !existing.contains(hash))
                .toList());
    }
}
```

- [ ] **Step 5: 往 MediaController 加接口**

在 `MediaController` 中注入 `MediaQueryService` 并新增方法（`upload` 方法保持不变）：

```java
    private final MediaQueryService mediaQueryService;

    /**
     * 查缺：客户端报上本机相册每一项的 SHA-256，服务端回答哪些还没备份。
     *
     * <p>App 每次启动调一次即可完成"补传 + 去重 + 续传剩余项"，服务端不保存同步会话状态。
     */
    @PostMapping("/sync/check")
    public ApiResponse<SyncCheckResponse> checkMissing(@CurrentUserId Long ownerId,
                                                       @Valid @RequestBody SyncCheckRequest request) {
        return ApiResponse.ok(mediaQueryService.findMissing(ownerId, request.hashes()));
    }
```

需要补的 import：`jakarta.validation.Valid`、`org.springframework.web.bind.annotation.RequestBody`、`com.echoes.web.media.dto.SyncCheckRequest`、`com.echoes.web.media.dto.SyncCheckResponse`。

- [ ] **Step 6: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaSyncCheckIT -DfailIfNoTests=false`
Expected: `Tests run: 8, Failures: 0, Errors: 0`。

- [ ] **Step 7: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增同步查缺接口，支撑打开即补传与去重"
```

---

## Task 9: 网格列表接口 GET /api/media

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/MediaPage.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/media/MediaQueryService.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/media/MediaController.java`
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaQueryIT.java`

**Interfaces:**
- Consumes: Task 6 `MediaItemRepository.findFirstPage` / `findAfterCursor` / `MediaCursor`；Task 7 `MediaItemView`
- Produces：
  - `record MediaPage(List<MediaItemView> items, String nextCursor, boolean hasMore)`
  - `MediaQueryService.list(Long ownerId, String cursor, Integer size)` → `MediaPage`
  - `GET /api/media?cursor={不透明串}&size={条数}`

**设计说明（实现者必读）**：

**多取一条判断有没有下一页**：向数据库要 `size + 1` 条，拿回来若超出 `size` 就说明还有下一页，然后把多的那条丢掉。这样只用一次查询就同时得到"这一页"和"还有没有"，不需要额外 `count(*)`——而 `count(*)` 在几十万行上恰恰是最慢的那个查询。

**为什么不返回总数**：网格是无限滚动，客户端不需要总页数；返回总数只会白白付一次全表 count 的代价。迭代二的"存储用量"是另一个专门的接口，届时再单独算。

`size` 走 `ApiConstants` 已有的 `DEFAULT_PAGE_SIZE`(20) 与 `MAX_PAGE_SIZE`(100) 收敛：不传或非正数用默认值，超过上限截到上限——**静默截断而不是报错**，因为翻页参数越界不是用户能理解的错误，给它一个合理值继续工作更好。

`nextCursor` 为 null 就是到底了，客户端据此停止加载。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaQueryIT.java`：

```java
package com.echoes.web.media;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaQueryIT extends MediaIntegrationTestSupport {

    private String list(String username, String cursor, Integer size) throws Exception {
        var request = get("/api/media").header("Authorization", "Bearer " + tokenOf(username));
        if (cursor != null) {
            request = request.param("cursor", cursor);
        }
        if (size != null) {
            request = request.param("size", size.toString());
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
        assertThat((Object) JsonPath.read(body, "$.data.nextCursor")).isNull();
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
            cursor = JsonPath.read(body, "$.data.nextCursor");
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
        assertThat((Object) JsonPath.read(body, "$.data.nextCursor")).isNull();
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

    @Test
    void 列表项应带客户端布局所需的尺寸与缩略图标记() throws Exception {
        uploadJpeg(MOM, "SIZED.jpg", 800, 400, "2020-01-01T00:00:00Z");

        mockMvc.perform(get("/api/media").header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].width").value(800))
                .andExpect(jsonPath("$.data.items[0].height").value(400))
                .andExpect(jsonPath("$.data.items[0].thumbnailReady").value(true))
                .andExpect(jsonPath("$.data.items[0].contentHash").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].storageKey").doesNotExist());
    }

    @Test
    void 未登录取列表应返回401() throws Exception {
        mockMvc.perform(get("/api/media"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaQueryIT -DfailIfNoTests=false`
Expected: 全部 404/405——`GET /api/media` 还不存在。

- [ ] **Step 3: 写 MediaPage**

`echoes-web/src/main/java/com/echoes/web/media/dto/MediaPage.java`：

```java
package com.echoes.web.media.dto;

import java.util.List;

/**
 * 网格的一页。
 *
 * <p>刻意不返回总条数：网格是无限滚动，客户端用不上总数，而 {@code count(*)} 在几十万行上
 * 恰恰是最慢的查询。存储用量是迭代二的独立接口。
 *
 * @param nextCursor 取下一页时原样回传；为 null 表示已经到底
 * @param hasMore    等价于 {@code nextCursor != null}，给客户端一个更直白的判断字段
 */
public record MediaPage(List<MediaItemView> items, String nextCursor, boolean hasMore) {
}
```

- [ ] **Step 4: 往 MediaQueryService 加 list 方法**

在 `MediaQueryService` 中新增（`findMissing` 保持不变），并补上 import：`com.echoes.common.constants.ApiConstants`、`com.echoes.web.media.dto.MediaItemView`、`com.echoes.web.media.dto.MediaPage`、`org.springframework.data.domain.Limit`、`org.springframework.util.StringUtils`：

```java
    /**
     * 网格列表：按拍摄时间倒序、游标分页。
     *
     * <p>向数据库多要一条来判断"还有没有下一页"，一次查询同时拿到本页数据与翻页状态，
     * 不需要额外的 count 查询。
     */
    @Transactional(readOnly = true)
    public MediaPage list(Long ownerId, String cursor, Integer size) {
        int pageSize = normalizeSize(size);
        Limit limit = Limit.of(pageSize + 1);

        List<MediaItem> rows;
        if (StringUtils.hasText(cursor)) {
            MediaCursor anchor = MediaCursor.decode(cursor);
            rows = mediaItemRepository.findAfterCursor(ownerId, anchor.capturedAt(), anchor.id(), limit);
        } else {
            rows = mediaItemRepository.findFirstPage(ownerId, limit);
        }

        boolean hasMore = rows.size() > pageSize;
        List<MediaItem> page = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasMore
                ? new MediaCursor(page.getLast().getCapturedAt(), page.getLast().getId()).encode()
                : null;

        return new MediaPage(page.stream().map(MediaItemView::from).toList(), nextCursor, hasMore);
    }

    /** 越界的每页条数静默收敛到合理值——翻页参数越界不是用户能理解的错误，没必要报错打断浏览。 */
    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return ApiConstants.DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, ApiConstants.MAX_PAGE_SIZE);
    }
```

- [ ] **Step 5: 往 MediaController 加接口**

```java
    /**
     * 网格列表：按拍摄时间从新到旧，游标分页。
     *
     * @param cursor 上一页返回的 nextCursor，原样回传即可；首页不传
     * @param size   每页条数，不传或越界会被收敛到 [1, 100]，默认 20
     */
    @GetMapping
    public ApiResponse<MediaPage> list(@CurrentUserId Long ownerId,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(mediaQueryService.list(ownerId, cursor, size));
    }
```

需要补的 import：`org.springframework.web.bind.annotation.GetMapping`、`com.echoes.web.media.dto.MediaPage`。

- [ ] **Step 6: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test=MediaQueryIT -DfailIfNoTests=false`
Expected: `Tests run: 10, Failures: 0, Errors: 0`。

- [ ] **Step 7: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增按拍摄时间倒序的网格游标分页接口"
```

---

## Task 10: 缩略图与原图读取接口（含 Range）与退出登录

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/media/dto/MediaContent.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaContentService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/media/MediaContentController.java`
- Modify: `echoes-web/src/main/java/com/echoes/web/auth/AuthController.java`（新增 logout）
- Test: `echoes-web/src/test/java/com/echoes/web/media/MediaContentIT.java`
- Test: `echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java`（补 logout 用例）

**Interfaces:**
- Consumes: Task 1 `MediaStorage.load`；Task 6 `MediaItemRepository.findByIdAndOwnerId`
- Produces：
  - `record MediaContent(Resource resource, String contentType, String filename, String etag)`
  - `MediaContentService.loadOriginal(Long ownerId, Long mediaId)` → `MediaContent`
  - `MediaContentService.loadThumbnail(Long ownerId, Long mediaId)` → `MediaContent`
  - `GET /api/media/{mediaId}/thumbnail`、`GET /api/media/{mediaId}/original`、`POST /api/auth/logout`

**设计说明（实现者必读）**：

**Range 支持是免费的，但只在返回 `ResponseEntity<Resource>` 时才有**。Spring MVC 的 `HttpEntityMethodProcessor` 在返回值是 `Resource` 时会自动：设置 `Accept-Ranges: bytes`、把请求里的 `Range` 头切成 `ResourceRegion` 并回 `206 Partial Content`。**不要**自己读字节数组返回 `byte[]`——那样视频就只能整段下载完才能播，拖进度条会失效，spec 的"视频可在详情视图播放"体验直接崩掉。同理**不要**手动 `setContentLength`，会和分段响应打架。

**304 也是免费的**：只要在响应上设了 `ETag`，同一个 `HttpEntityMethodProcessor` 会比对请求的 `If-None-Match` 并直接返回 304。ETag 用内容哈希天然合适——内容寻址下，哈希变了内容一定变了，哈希没变内容一定没变。缓存策略给 `private, max-age=1年, immutable`：`private` 防止中间代理缓存别人的私人照片，`immutable` 让客户端连条件请求都不必发。

**Content-Disposition 用 `inline` 而不是 `attachment`**：App 和将来的网页端都是"看"而不是"下载"，`attachment` 会让浏览器端的 `<video>`/`<img>` 无法直接播放/显示。

**越权返回 404 而不是 403**：`findByIdAndOwnerId` 查不到就抛 `MEDIA_NOT_FOUND`。403 等于告诉对方"这个 id 是存在的，只是不属于你"，那是可以用来枚举别人有多少张照片的信息泄漏。

**退出登录是无状态的**：本工程的 JWT 不落库、服务端不保存会话，`POST /api/auth/logout` 除了要求"必须已登录"之外不做任何事——真正的退出是客户端丢弃 token。保留这个接口是为了给客户端一个明确契约，将来若要加 token 吊销名单，客户端不用改。这一点必须写进 README，免得后来者以为它坏了。

- [ ] **Step 1: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/media/MediaContentIT.java`：

```java
package com.echoes.web.media;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MediaContentIT extends MediaIntegrationTestSupport {

    private long uploadAndGetId(String username, String filename, byte[] content) throws Exception {
        String body = mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", filename, "image/jpeg", content))
                        .header("Authorization", "Bearer " + tokenOf(username)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.item.id")).longValue();
    }

    @Test
    void 取原图应拿到与上传时字节完全一致的内容() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(500, 400);
        long id = uploadAndGetId(MOM, "ORIG.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(original);
    }

    @Test
    void 原图应以inline方式返回以便直接播放或显示() throws Exception {
        long id = uploadAndGetId(MOM, "INLINE.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        org.hamcrest.Matchers.startsWith("inline")));
    }

    @Test
    void 带Range头应返回206与对应片段以支持视频拖拽() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(600, 600);
        long id = uploadAndGetId(MOM, "RANGE.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM))
                        .header(HttpHeaders.RANGE, "bytes=0-99"))
                .andExpect(status().isPartialContent())
                .andReturn();

        byte[] partial = result.getResponse().getContentAsByteArray();
        assertThat(partial).hasSize(100);
        assertThat(partial).isEqualTo(java.util.Arrays.copyOfRange(original, 0, 100));
    }

    @Test
    void 缩略图应是JPEG且明显小于原图() throws Exception {
        byte[] original = MediaTestFixtures.jpeg(2000, 1500);
        long id = uploadAndGetId(MOM, "THUMB.jpg", original);

        MvcResult result = mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn();

        assertThat(result.getResponse().getContentAsByteArray()).hasSizeLessThan(original.length);
    }

    @Test
    void 带上ETag再请求应返回304不重复传输() throws Exception {
        long id = uploadAndGetId(MOM, "ETAG.jpg", MediaTestFixtures.jpeg(300, 300));
        String token = tokenOf(MOM);

        String etag = mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + token)
                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isNotModified());
    }

    @Test
    void 缓存策略应是private避免中间代理缓存别人的私人照片() throws Exception {
        long id = uploadAndGetId(MOM, "CACHE.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        org.hamcrest.Matchers.containsString("private")));
    }

    @Test
    void 取别人的内容应返回404而不是403以免泄漏存在性() throws Exception {
        long id = uploadAndGetId(MOM, "HERS.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/original", id)
                        .header("Authorization", "Bearer " + tokenOf(DAD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(DAD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));
    }

    @Test
    void 取不存在的媒体应返回404() throws Exception {
        mockMvc.perform(get("/api/media/{id}/original", 999999)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4005"));
    }

    @Test
    void 没有缩略图的视频取缩略图应返回明确错误码() throws Exception {
        String body = mockMvc.perform(multipart("/api/media")
                        .file(new MockMultipartFile("file", "NOPOSTER.mp4", "video/mp4",
                                MediaTestFixtures.fakeVideo()))
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.data.item.id")).longValue();

        mockMvc.perform(get("/api/media/{id}/thumbnail", id)
                        .header("Authorization", "Bearer " + tokenOf(MOM)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEDIA_4006"));
    }

    @Test
    void 未登录取内容应返回401() throws Exception {
        long id = uploadAndGetId(MOM, "ANON.jpg", MediaTestFixtures.jpeg(100, 100));

        mockMvc.perform(get("/api/media/{id}/original", id))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
}
```

在 `echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java` 末尾追加：

```java
    @Test
    void 已登录时退出应成功() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String token = JsonPath.read(loginResult.getResponse().getContentAsString(), "$.data.accessToken");

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void 未登录时退出应返回401() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test='MediaContentIT,AuthControllerIT' -DfailIfNoTests=false`
Expected: media 内容接口全部 404，logout 用例返回 404/405。

- [ ] **Step 3: 写 MediaContent**

`echoes-web/src/main/java/com/echoes/web/media/dto/MediaContent.java`：

```java
package com.echoes.web.media.dto;

import org.springframework.core.io.Resource;

/**
 * 待回传给客户端的一份二进制内容。
 *
 * @param etag 用内容哈希做 ETag：内容寻址下，哈希变了内容一定变了，反之亦然
 */
public record MediaContent(Resource resource, String contentType, String filename, String etag) {
}
```

- [ ] **Step 4: 写 MediaContentService**

`echoes-web/src/main/java/com/echoes/web/media/MediaContentService.java`：

```java
package com.echoes.web.media;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.media.dto.MediaContent;
import com.echoes.web.storage.MediaStorage;
import com.echoes.web.storage.StorageKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 定位并校验媒体内容的归属，真正的字节传输交给 Spring MVC。 */
@Service
@RequiredArgsConstructor
public class MediaContentService {

    private final MediaItemRepository mediaItemRepository;
    private final MediaStorage mediaStorage;

    @Transactional(readOnly = true)
    public MediaContent loadOriginal(Long ownerId, Long mediaId) {
        MediaItem item = requireOwned(ownerId, mediaId);
        return new MediaContent(
                mediaStorage.load(item.getStorageKey()),
                item.getContentType(),
                item.getOriginalFilename(),
                item.getContentHash());
    }

    @Transactional(readOnly = true)
    public MediaContent loadThumbnail(Long ownerId, Long mediaId) {
        MediaItem item = requireOwned(ownerId, mediaId);
        if (item.getThumbnailKey() == null) {
            throw new BusinessException(MediaErrorCode.THUMBNAIL_NOT_FOUND);
        }
        return new MediaContent(
                mediaStorage.load(item.getThumbnailKey()),
                MediaType.IMAGE_JPEG_VALUE,
                item.getContentHash() + "." + StorageKeys.THUMBNAIL_EXTENSION,
                item.getContentHash() + "-thumb");
    }

    /**
     * 取自己的媒体项。
     *
     * <p>别人的一律按"不存在"处理：返回 403 等于确认"这个 id 存在，只是不属于你"，
     * 那是可以用来枚举别人有多少内容的信息泄漏。
     */
    private MediaItem requireOwned(Long ownerId, Long mediaId) {
        return mediaItemRepository.findByIdAndOwnerId(mediaId, ownerId)
                .orElseThrow(() -> new BusinessException(MediaErrorCode.MEDIA_NOT_FOUND));
    }
}
```

- [ ] **Step 5: 写 MediaContentController**

`echoes-web/src/main/java/com/echoes/web/media/MediaContentController.java`：

```java
package com.echoes.web.media;

import com.echoes.web.media.dto.MediaContent;
import com.echoes.web.security.CurrentUserId;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 媒体二进制内容接口。
 *
 * <p>和 {@link MediaController} 分开，是因为这两个接口的关注点完全不同：那边返回统一的
 * {@code ApiResponse} JSON，这边返回裸字节流并要处理 Range、ETag、缓存头。
 */
@RestController
@RequestMapping("/api/media")
@RequiredArgsConstructor
public class MediaContentController {

    private static final Duration CACHE_TTL = Duration.ofDays(365);

    private final MediaContentService mediaContentService;

    /** 网格用的缩略图。没有缩略图的项返回 {@code MEDIA_4006}，客户端显示占位图。 */
    @GetMapping("/{mediaId}/thumbnail")
    public ResponseEntity<Resource> thumbnail(@CurrentUserId Long ownerId, @PathVariable Long mediaId) {
        return respond(mediaContentService.loadThumbnail(ownerId, mediaId));
    }

    /** 大图 / 视频原文件，与上传时字节完全一致。 */
    @GetMapping("/{mediaId}/original")
    public ResponseEntity<Resource> original(@CurrentUserId Long ownerId, @PathVariable Long mediaId) {
        return respond(mediaContentService.loadOriginal(ownerId, mediaId));
    }

    /**
     * 统一组装二进制响应。
     *
     * <p><b>返回类型必须是 {@code ResponseEntity<Resource>}</b>：Spring MVC 的
     * HttpEntityMethodProcessor 只在这种情况下才会自动处理 {@code Range} 请求
     * （切成 ResourceRegion 并回 206），视频拖拽播放全靠它。改成返回 {@code byte[]}
     * 会让视频必须整段下载完才能播。
     *
     * <p>同理，设了 ETag 之后 304 也是它自动比对 {@code If-None-Match} 完成的。
     * 不要手动 setContentLength，会和分段响应打架。
     */
    private ResponseEntity<Resource> respond(MediaContent content) {
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(content.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .eTag("\"" + content.etag() + "\"")
                // private：私人照片绝不能被中间代理缓存；immutable：内容寻址下内容永不改变
                .cacheControl(CacheControl.maxAge(CACHE_TTL).cachePrivate().immutable())
                .body(content.resource());
    }
}
```

- [ ] **Step 6: 加退出登录接口**

在 `echoes-web/src/main/java/com/echoes/web/auth/AuthController.java` 中新增（需要 import `org.springframework.web.bind.annotation.PostMapping` 已有）：

```java
    /**
     * 退出登录。
     *
     * <p>本工程用无状态 JWT：token 不落库、服务端不保存会话，所以真正的"退出"是
     * <b>客户端丢弃本地 token</b>，服务端这里除了要求"必须已登录"之外不做任何事。
     *
     * <p>保留这个接口是为了给客户端一个明确契约——将来若引入 token 吊销名单，
     * 只需在这里补实现，客户端不用改。
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        return ApiResponse.ok();
    }
```

**不要**把 `/api/auth/logout` 加进 `SecurityConstants.PUBLIC_PATHS`——它必须要求已登录，否则"未登录退出返回 401"的测试会挂，而且未登录能调的退出接口本身也没有意义。

- [ ] **Step 7: 运行测试确认通过**

Run: `.\mvnw.cmd -pl echoes-web verify -Dit.test='MediaContentIT,AuthControllerIT' -DfailIfNoTests=false`
Expected: `MediaContentIT` 10 个用例、`AuthControllerIT` 全部用例通过。

若 `带Range头应返回206` 失败（返回了 200 和完整内容），确认方法返回类型确实是 `ResponseEntity<Resource>` 而不是 `ResponseEntity<byte[]>` 或 `Resource`。

- [ ] **Step 8: 提交**

```powershell
git add echoes-web/src
git commit -m "feat(media): 新增缩略图与原图读取接口（支持 Range 与 ETag），补充退出登录"
```

---

## Task 11: 文档、plan 归档与端到端验证

**Files:**
- Modify: `README.md`
- Create: `plan/2026-08-08-iteration-1-mvp-backend.md`（本文档在项目内的副本）

**Interfaces:**
- Consumes: Task 1-10 的全部产出
- Produces: 与代码一致的 README；一次真机照片走通的端到端验证记录

**设计说明**：README 是这个工程唯一的上手文档，接口表、配置表、写新业务的约定都在里面。它与代码不一致的那一刻就开始误导人，所以文档更新和代码同属一个交付，不是"有空再补"。

- [ ] **Step 1: 更新 README 的接口表**

把 `README.md` 的「已有接口」一节整段替换为：

```markdown
## 接口约定

所有接口统一返回：

```json
{ "success": true, "code": "OK", "message": "success", "data": { } }
```

失败时 `success=false`，`code` 为业务错误码，HTTP 状态码与错误语义一致。参数校验失败时 `data` 为「字段名 → 提示语」的对象。

> 例外：`/api/media/{id}/thumbnail` 与 `/api/media/{id}/original` 直接返回二进制流，不包 `ApiResponse`（它们要支持 Range 与浏览器缓存）。这两个接口失败时仍返回统一 JSON。

已有接口：

| 方法 | 路径 | 权限 | 说明 |
|------|------|------|------|
| POST | `/api/auth/login` | 公开 | 登录，返回 JWT |
| POST | `/api/auth/logout` | 登录 | 退出。无状态 JWT，服务端不保存会话，实际是客户端丢弃 token |
| GET | `/api/users/me` | 登录 | 当前登录用户信息 |
| POST | `/api/users` | ADMIN | 创建家庭成员账号（系统无公开注册） |
| GET | `/api/users` | ADMIN | 账号列表 |
| POST | `/api/media` | 登录 | 上传照片/视频（multipart）。原图原样保存，按内容哈希幂等去重 |
| POST | `/api/media/sync/check` | 登录 | 提交一批 SHA-256，返回其中还没备份的 |
| GET | `/api/media` | 登录 | 网格列表，拍摄时间倒序，游标分页 |
| GET | `/api/media/{id}/thumbnail` | 登录 | 缩略图 JPEG |
| GET | `/api/media/{id}/original` | 登录 | 原文件，支持 Range（视频拖拽播放） |
| GET | `/actuator/health` | 公开 | 健康检查 |

### 客户端同步流程

1. `POST /api/auth/login` 拿 token（有效期 30 天，一次登录长期有效）。
2. 扫描本机相册，对每一项算 SHA-256，分批（每批 ≤ 500）调 `POST /api/media/sync/check`。
3. 对返回的 `missing` 逐项调 `POST /api/media` 上传。字段：
   - `file`（必填）：原文件，**不要在客户端做任何压缩或转码**。
   - `poster`（可选）：封面帧 JPEG。**视频必须提供**，iPhone 的 HEIC **强烈建议提供**——服务端的 Java 解不开这两类文件，没有 poster 就不会有缩略图。
   - `capturedAt`（可选但强烈建议）：ISO-8601 绝对时刻，取自 `PHAsset.creationDate` / `MediaStore.DATE_TAKEN`。不传的话老照片可能排到"今天"。
   - `contentHash`（可选）：客户端算的 SHA-256。传了服务端会核对，能挡住弱网传坏的文件。
4. 中断了、断网了、重装了都不用特殊处理——**下次打开重新走 2、3 步即可**。上传是幂等的，重传同一份内容不会产生第二条记录（响应里 `deduplicated=true`）。
5. 浏览：`GET /api/media?size=60` 拿第一页，把响应里的 `nextCursor` 原样回传取下一页，`nextCursor` 为 null 即到底。
```

- [ ] **Step 2: 更新 README 的配置表与约定**

在「配置」一节的环境变量表中追加一行：

```markdown
| `ECHOES_STORAGE_ROOT` | 媒体文件存放根目录，必须指向容量充足且有备份的磁盘 |
```

在「写新业务时的约定」一节的第 10 条后追加两条：

```markdown
11. **常量放置**：只在一个 feature 内用的常量放该 feature 包（如 `com.echoes.web.media.MediaConstants`）；跨 feature 复用的才放 `com.echoes.common.constants`。
12. **存放媒体文件**：一律通过 `com.echoes.web.storage.MediaStorage` 接口，不要在业务代码里直接碰 `java.nio.file`。换存储实现（迭代四的扩容）只应改动这一个接口的实现类。
```

在「模块」一节的表格下补一段分包说明：

```markdown
`echoes-web` 内部：`config/`、`security/`、`storage/` 是跨 feature 的基础设施；`auth/`、`user/`、`media/` 是业务 feature，一个 feature 的 Controller / Service / Repository / Entity / DTO / ErrorCode 全部放在同一个包里。新增业务就是新增一个 feature 包，不动其他地方。
```

- [ ] **Step 2b: 修正 README 中已被 Task 0 推翻的部分**

Task 0 换掉了测试基建，README 里三处已经过时，必须一并改掉，否则会把人带进坑里。

「技术栈」一行：`PostgreSQL 17` → `PostgreSQL 16`。

「本地启动」整节替换为：

```markdown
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
```

「跑测试」整节替换为：

```markdown
## 跑测试

```bash
./mvnw test      # 单元测试，不依赖外部环境
./mvnw verify    # 额外跑 *IT 集成测试，需要 echoes_of_time_test 库可连
```

**测试分层约定**：不依赖外部环境的用 `*Test` 命名（surefire 执行）；需要数据库的用 `*IT` 命名（failsafe 在 `verify` 阶段执行）。这样 `mvn test` 在任何机器上都能跑通。

集成测试跑在**真实的 PostgreSQL** 上（连接见 `echoes-web/src/test/resources/application.yml`），不用 Testcontainers——真实数据库能避免 H2 的方言差异，而 Testcontainers 需要构建机能直接访问 Docker 守护进程，这一点在 WSL 里跑 Docker 的 Windows 开发机上并不成立。

因为所有 IT 共享同一个测试库：**不要开启并行测试执行**，并且每个 IT 都要在 `@BeforeEach` 里把自己用到的表清空。
```

最后，「Spring Boot 4 注意事项」里关于 Testcontainers 的那一条已经不适用，删掉：

```markdown
- Testcontainers 2.x 的 artifactId 统一加了 `testcontainers-` 前缀（`testcontainers-postgresql`、`testcontainers-junit-jupiter`）。
```

- [ ] **Step 3: 把 plan 归档进项目**

创建 `plan/2026-08-08-iteration-1-mvp-backend.md`，内容为本文档全文，与已有的 `plan/2026-08-06-springboot-project-init.md` 并列。

- [ ] **Step 4: 跑全量构建**

Run: `.\mvnw.cmd clean verify`
Expected: `BUILD SUCCESS`，三个模块的 surefire 与 failsafe 全绿。把实际的测试统计数（`Tests run: N`）记下来，下一步的验证报告要用。

- [ ] **Step 5: 端到端手工验证（用真机照片，覆盖自动化测试覆盖不到的 EXIF 路径）**

先起服务（PostgreSQL 已经在 WSL 里跑着，不需要 `docker compose`）：

```powershell
# 确认数据库在跑
wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker ps --format '{{.Names}} {{.Status}}'"

.\mvnw.cmd install -DskipTests
.\mvnw.cmd -pl echoes-web spring-boot:run
```

另开一个终端，按顺序执行并逐条核对：

```powershell
# 1) 管理员登录
$admin = (curl.exe -s -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{\"username\":\"admin\",\"password\":\"admin123456\"}' | ConvertFrom-Json).data.accessToken

# 2) 建两个家庭成员账号
curl.exe -s -X POST http://localhost:8080/api/users -H "Authorization: Bearer $admin" -H "Content-Type: application/json" -d '{\"username\":\"family_mom\",\"password\":\"secret123\",\"nickname\":\"妈妈\"}'
curl.exe -s -X POST http://localhost:8080/api/users -H "Authorization: Bearer $admin" -H "Content-Type: application/json" -d '{\"username\":\"family_dad\",\"password\":\"secret123\",\"nickname\":\"爸爸\"}'

# 3) 妈妈登录
$mom = (curl.exe -s -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{\"username\":\"family_mom\",\"password\":\"secret123\"}' | ConvertFrom-Json).data.accessToken

# 4) 拿一张真实手机照片（带 EXIF 的 JPEG），先算哈希再查缺
$photo = "D:\photos\IMG_REAL.jpg"
$hash = (Get-FileHash $photo -Algorithm SHA256).Hash.ToLower()
curl.exe -s -X POST http://localhost:8080/api/media/sync/check -H "Authorization: Bearer $mom" -H "Content-Type: application/json" -d "{\"hashes\":[\"$hash\"]}"
#    ✅ 期望：missing 里包含这个哈希

# 5) 上传（故意不传 capturedAt，验证服务端能从 EXIF 读出拍摄时间）
curl.exe -s -X POST http://localhost:8080/api/media -H "Authorization: Bearer $mom" -F "file=@$photo" -F "contentHash=$hash"
#    ✅ 期望：deduplicated=false；capturedAt 是照片真实的拍摄日期而不是今天
#    ✅ 核对来源（captured_at_source 应为 EXIF）：
#       wsl.exe -d Ubuntu-24.04 -u root bash -lc "docker exec postgres psql -U postgres -d echoes_of_time -c 'SELECT original_filename, captured_at, captured_at_source FROM media_item'"

# 6) 再查一次缺
curl.exe -s -X POST http://localhost:8080/api/media/sync/check -H "Authorization: Bearer $mom" -H "Content-Type: application/json" -d "{\"hashes\":[\"$hash\"]}"
#    ✅ 期望：missing 为空数组

# 7) 重复上传同一张
curl.exe -s -X POST http://localhost:8080/api/media -H "Authorization: Bearer $mom" -F "file=@$photo"
#    ✅ 期望：deduplicated=true，且 media_item 仍然只有一条

# 8) 上传一段真实手机视频 + 一张封面帧
curl.exe -s -X POST http://localhost:8080/api/media -H "Authorization: Bearer $mom" -F "file=@D:\photos\VID_REAL.mp4" -F "poster=@D:\photos\VID_POSTER.jpg"
#    ✅ 期望：kind=VIDEO，thumbnailReady=true

# 9) 网格列表
curl.exe -s "http://localhost:8080/api/media?size=20" -H "Authorization: Bearer $mom"
#    ✅ 期望：按 capturedAt 从新到旧；老照片排在它真实的历史位置

# 10) 原图字节一致性 —— 这是"原图保真"的最终验证
$id = ((curl.exe -s "http://localhost:8080/api/media" -H "Authorization: Bearer $mom" | ConvertFrom-Json).data.items | Where-Object { $_.kind -eq "IMAGE" })[0].id
curl.exe -s "http://localhost:8080/api/media/$id/original" -H "Authorization: Bearer $mom" -o downloaded.jpg
(Get-FileHash downloaded.jpg -Algorithm SHA256).Hash.ToLower()
#    ✅ 期望：与第 4 步的 $hash 完全一致（字节级原样，没有被压缩或剥 EXIF）

# 11) Range 请求（视频拖拽播放的基础）
curl.exe -s -i "http://localhost:8080/api/media/$id/original" -H "Authorization: Bearer $mom" -H "Range: bytes=0-99" -o range.txt
Get-Content range.txt -TotalCount 5
#    ✅ 期望：HTTP/1.1 206 Partial Content，Content-Range: bytes 0-99/<总长>

# 12) 缩略图
curl.exe -s "http://localhost:8080/api/media/$id/thumbnail" -H "Authorization: Bearer $mom" -o thumb.jpg
#    ✅ 期望：能打开，是张小图，方向正确（竖拍照片不能躺倒）

# 13) 用户隔离 —— 爸爸不能看妈妈的
$dad = (curl.exe -s -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{\"username\":\"family_dad\",\"password\":\"secret123\"}' | ConvertFrom-Json).data.accessToken
curl.exe -s "http://localhost:8080/api/media" -H "Authorization: Bearer $dad"
#    ✅ 期望：items 为空
curl.exe -s "http://localhost:8080/api/media/$id/original" -H "Authorization: Bearer $dad"
#    ✅ 期望：404，code=MEDIA_4005（不是 403）

# 14) 中断续传语义：随便挑几个哈希（其中一个已备份）再查缺
#    ✅ 期望：只返回没备份的那些，客户端据此续传即可
```

**必须逐条打勾确认**。第 5 步（EXIF 拍摄时间）与第 10 步（字节级一致）是自动化测试覆盖不到的两条关键路径——前者需要真实带 EXIF 的照片，后者需要真实的原始文件。

- [ ] **Step 6: 停服并清理验证产物**

```powershell
# Ctrl+C 停掉 spring-boot:run
# PostgreSQL 是你本机常驻的容器，不要停它
Remove-Item downloaded.jpg, thumb.jpg, range.txt -ErrorAction SilentlyContinue
```

- [ ] **Step 7: 提交**

```powershell
git add README.md plan/
git commit -m "docs: 补齐迭代一后端接口、配置与分包约定，归档 plan"
```

---

## 验收对照（spec 01 后端部分）

实现完成后，逐条核对 spec `01-iteration-1-mvp.md` 第 7 节：

| spec 验收项 | 后端交付 | 验证方式 |
|-------------|----------|----------|
| 管理员能创建至少两个账号；两人各自登录，只看到自己的内容 | `POST /api/users` + 所有查询带 `owner_id` | `UserAdminIT`、`MediaQueryIT.只能看到自己的内容`、端到端第 2/13 步 |
| 手机中已有的历史照片/视频能被补传上来 | `POST /api/media/sync/check` + `POST /api/media` | `MediaSyncCheckIT`、端到端第 4-5 步 |
| 补传的老照片按拍摄时间排在正确的历史位置 | `CapturedAtResolver` + `captured_at` 索引倒序 | `CapturedAtResolverTest`、`MediaQueryIT.后补传的老照片应排进历史位置`、端到端第 5/9 步 |
| 上传的是原图原样 | 流式落盘不转码 + SHA-256 双向校验 | `MediaUploadIT.原文件应字节级原样保存`、端到端第 10 步 |
| 网格能流畅浏览 | 缩略图接口 + `(owner_id, captured_at DESC, id DESC)` 索引 + 游标分页 | `MediaContentIT`、`MediaQueryIT.用游标翻完全部页应不重不漏` |
| 点开大图能左右滑动切换 | `GET /api/media` 有序列表 + `GET /{id}/original` | 列表顺序即滑动顺序；`MediaContentIT` |
| 视频能播放 | `original` 接口支持 Range，返回 206 | `MediaContentIT.带Range头应返回206`、端到端第 11 步 |
| 上传中途切走或断网，重新打开能继续补传，最终传全 | 查缺接口无状态 + 上传幂等 | `MediaUploadIT.重复上传同一份内容应幂等`、端到端第 6-7/14 步 |
| 反复打开 App，同一张照片不会被重复上传 | `(owner_id, content_hash)` 唯一约束 | `MediaItemRepositoryIT`、`MediaUploadIT` |
| iOS 与安卓体验一致 | 同一套 HTTP 接口，无平台分支 | 接口层无任何 User-Agent 判断 |

**明确不在本 plan 范围内**（按用户要求，本次只做后端）：iOS / 安卓客户端的相册扫描、上传队列、网格与大图 UI。上面"客户端同步流程"一节已把后端对客户端的契约写清楚，客户端开发时按它实现即可。

**spec 待明确问题的处理**：

| spec 8 节的问题 | 本 plan 的处理 |
|------------------|----------------|
| 1. 首次全量上传是否要极简提示 | 纯客户端展示问题，后端无需改动。`sync/check` 返回的 `missing` 长度即分母，客户端可直接用 |
| 2. 登录失效策略 | 沿用已有配置：`access-token-ttl: 30d`，失效后重输密码登录。无 refresh token（家庭场景不值这个复杂度） |
| 3. 手机本地删除后云端是否保留 | **云端保留**。后端不提供任何"因本地缺失而删除"的机制，这正是备份的意义。删除功能整体是迭代二的事 |
| 4. 视频体积上限 | 沿用已有的 `spring.servlet.multipart.max-file-size: 2GB`，不额外加业务限制。存储用量可见是迭代二 |

---

## 自查记录

- **spec 覆盖**：01 spec 第 4 节功能清单逐条已在上面的验收对照表中映射到具体 Task 与测试；4.2 的"具备去重能力"落在 Task 7/8，4.3 的三条落在 Task 9/10，4.4 的两条落在 Task 7（幂等）与 Task 8（无状态查缺）。5 节非功能需求中"原图保真"落在 Task 1/7，"性能感受"落在 Task 3（缩略图）+ Task 6（索引与游标），"数据自主"落在 Task 1 的本地存储。6 节 Out of Scope 的功能全部未出现在任何 Task 中。
- **接口一致性**：`MediaItemView` / `MediaPage` / `MediaUploadResult` / `SyncCheckResponse` / `MediaContent` 的字段名在 Task 7-10 之间已核对一致；`MediaStorage` 的六个方法签名在 Task 1 定义、Task 7/10 使用，参数类型一致；`MediaItemRepository` 的五个方法在 Task 6 定义、Task 7/8/9/10 使用，一致。
- **已知的测试覆盖缺口**（已在 Task 3、Task 11 中显式说明，非遗漏）：EXIF 中确实带拍摄时间时的解析路径无法用程序化生成的 JPEG 覆盖，改由 Task 11 Step 5 用真机照片人工验证。
