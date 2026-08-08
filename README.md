# Echoes of Time

自建私人相册系统后端。产品需求见 `spec/`，实现方案见 `plan/`。

## 技术栈

Spring Boot 4.1.0 · Java 21 · Maven 多模块 · Spring Data JPA + Flyway · PostgreSQL 16 · Spring Security 7（JWT）

## 模块

| 模块 | 职责 |
|------|------|
| `echoes-common` | 与业务无关的公共组件：统一响应体、错误码契约、业务异常、全局异常拦截、参数校验基建、JPA 实体基类、常量 |
| `echoes-web` | 应用入口、配置、安全、存储基建、业务代码（按 feature 分包） |

`echoes-web` 内部：`config/`、`security/`、`storage/` 是跨 feature 的基础设施；`auth/`、`user/`、`media/` 是业务 feature，一个 feature 的 Controller / Service / Repository / Entity / DTO / ErrorCode 全部放在同一个包里。新增业务就是新增一个 feature 包，不动其他地方。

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

> 例外：`/api/media/{id}/thumbnail` 与 `/api/media/{id}/original` 直接返回二进制流，不包 `ApiResponse`（它们要支持 Range 与浏览器缓存）。这两个接口失败时仍返回统一 JSON。

已有接口：

| 方法 | 路径 | 权限 | 说明 |
|------|------|------|------|
| POST | `/api/auth/login` | 公开 | 登录，返回 JWT（有效期 30 天） |
| POST | `/api/auth/logout` | 登录 | 退出。无状态 JWT，服务端不保存会话，实际是客户端丢弃 token |
| GET | `/api/users/me` | 登录 | 当前登录用户信息 |
| POST | `/api/users` | ADMIN | 创建家庭成员账号（系统无公开注册） |
| GET | `/api/users` | ADMIN | 账号列表 |
| POST | `/api/media` | 登录 | 上传照片/视频（multipart）。原图原样保存，按内容哈希幂等去重 |
| POST | `/api/media/sync/check` | 登录 | 提交一批 SHA-256，返回其中还没备份的 |
| GET | `/api/media` | 登录 | 网格列表，拍摄时间倒序，游标分页 |
| GET | `/api/media/{id}/thumbnail` | 登录 | 缩略图 JPEG，支持 ETag / 304 |
| GET | `/api/media/{id}/original` | 登录 | 原文件，支持 Range（视频拖拽播放） |
| GET | `/actuator/health` | 公开 | 健康检查 |

### 客户端同步流程

1. `POST /api/auth/login` 拿 token（有效期 30 天，一次登录长期有效）。
2. 扫描本机相册，对每一项算 SHA-256，分批（每批 ≤ 500）调 `POST /api/media/sync/check`。
3. 对返回的 `missing` 逐项调 `POST /api/media` 上传。字段：
   - `file`（必填）：原文件，**不要在客户端做任何压缩或转码**。
   - `poster`（可选）：封面帧 JPEG。**视频必须提供**，iPhone 的 HEIC **强烈建议提供**——服务端的 Java 解不开这两类文件，没有 poster 就不会有缩略图（`thumbnailReady` 为 false，客户端显示占位图）。
   - `capturedAt`（可选但强烈建议）：ISO-8601 绝对时刻，取自 `PHAsset.creationDate` / `MediaStore.DATE_TAKEN`。不传的话老照片可能排到"今天"。
   - `contentHash`（可选）：客户端算的 SHA-256。传了服务端会核对，能挡住弱网传坏的文件。
4. 中断了、断网了、重装了都不用特殊处理——**下次打开重新走 2、3 步即可**。上传是幂等的，重传同一份内容不会产生第二条记录（响应里 `deduplicated=true`）。
5. 浏览：`GET /api/media?size=60` 拿第一页，把响应里的 `nextCursor` 原样回传取下一页。`hasMore` 为 false（或 `nextCursor` 字段不出现）即到底。游标对客户端是不透明字符串，不要解析或自行构造。

## 写新业务时的约定

1. **新建 feature 包**：`com.echoes.web.<feature>`，Controller / Service / Repository / Entity / DTO / ErrorCode 放在一起。
2. **错误处理**：抛 `BusinessException(YourErrorCode.XXX)`，不要手写 `ResponseEntity` 返回错误，不要在 Controller 里 try-catch。
3. **错误码**：在自己的 feature 里定义枚举实现 `ErrorCode`，编码用 `模块前缀_四位数字`。已用：`AUTH_1xxx`、`USER_2xxx`、`STORAGE_3xxx`、`MEDIA_4xxx`。
4. **参数校验**：DTO 上加 Jakarta Validation 注解，Controller 上加 `@Valid`；复杂规则写自定义注解（参考 `@Username`）；新增/修改规则不同时用 `ValidationGroups`。
5. **返回值**：Controller 直接返回 `ApiResponse.ok(data)`，分页返回 `PageResult.of(page)`；无限滚动列表参考 `MediaPage` 的游标分页。
6. **实体**：继承 `BaseEntity`，主键与审计时间自动具备。
7. **改表结构**：新增 `db/migration/V{n}__xxx.sql`，**不要**改已提交的迁移脚本，也不要开 `ddl-auto: update`。
8. **公开接口**：把路径加进 `SecurityConstants.PUBLIC_PATHS`，不要改 `SecurityConfig`。
9. **接口权限**：方法上加 `@PreAuthorize("hasRole('ADMIN')")`（方法级安全已开启）。
10. **当前登录用户**：Controller 参数写 `@CurrentUserId Long userId`，值来自 JWT 的 `uid` claim，不查库。**每个按用户隔离的查询都必须带这个条件**；查不到自己的资源统一返回 404 而不是 403，避免泄漏资源存在性。
11. **常量放置**：只在一个 feature 内用的常量放该 feature 包（如 `com.echoes.web.media.MediaConstants`）；跨 feature 复用的才放 `com.echoes.common.constants`。
12. **存放媒体文件**：一律通过 `com.echoes.web.storage.MediaStorage` 接口，不要在业务代码里直接碰 `java.nio.file`。换存储实现（迭代四的扩容）只应改动这一个接口的实现类。

## 配置

生产部署需注入的环境变量：

| 变量 | 说明 |
|------|------|
| `SPRING_PROFILES_ACTIVE` | 设为 `prod` |
| `ECHOES_DB_URL` / `ECHOES_DB_USERNAME` / `ECHOES_DB_PASSWORD` | 数据库连接 |
| `ECHOES_JWT_SECRET` | JWT 签名密钥，**至少 32 字节随机串** |
| `ECHOES_STORAGE_ROOT` | 媒体文件存放根目录，必须指向容量充足且有备份的磁盘 |
| `ECHOES_ADMIN_PASSWORD` | 初始管理员密码（仅首次部署需要） |

## Spring Boot 4 注意事项

本工程用的是 Boot 4.1，与网上多数 3.x 教程有出入，改代码时注意：

- JSON mapper 注入的是 `tools.jackson.databind.json.JsonMapper`（Jackson 3），不是 `com.fasterxml.jackson.databind.ObjectMapper`。
- Spring Security 7 只支持 lambda DSL；`DaoAuthenticationProvider` 只有 `DaoAuthenticationProvider(UserDetailsService)` 一个构造器。
- Boot 4 模块化后，`@AutoConfigureMockMvc` / `@WebMvcTest` 在 `org.springframework.boot.webmvc.test.autoconfigure` 包，需要 `spring-boot-starter-webmvc-test` 依赖。
- `Jwt.getIssuer()` 会强行把 `iss` 转成 `java.net.URL`，而 JWT 规范允许 `iss` 是任意 StringOrURI。本工程的 issuer 是 `echoes-of-time`，读它要用 `getClaimAsString("iss")`。
