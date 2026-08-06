# Echoes of Time

自建私人相册系统后端。产品需求见 `spec/`，工程初始化方案见 `plan/`。

## 技术栈

Spring Boot 4.1.0 · Java 21 · Maven 多模块 · Spring Data JPA + Flyway · PostgreSQL 17 · Spring Security 7（JWT）

## 模块

| 模块 | 职责 |
|------|------|
| `echoes-common` | 与业务无关的公共组件：统一响应体、错误码契约、业务异常、全局异常拦截、参数校验基建、JPA 实体基类、常量 |
| `echoes-web` | 应用入口、配置、安全、业务代码（按 feature 分包） |

## 本地启动

> ⚠️ 需要一个 PostgreSQL 17。以下两种方式二选一。

**方式一（推荐，需要 Docker）**：直接运行 `echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication`，会自动拉起临时 PostgreSQL 容器，无需手动准备数据库。

**方式二**：先起数据库，再起应用。

```bash
docker compose up -d

# 多模块项目：首次运行需先把 echoes-common 装进本地仓库
./mvnw install -DskipTests
./mvnw -pl echoes-web spring-boot:run
```

默认端口 `8080`，初始管理员账号 `admin` / `admin123456`（首次启动自动创建，请尽快修改）。

## 跑测试

```bash
./mvnw test      # 单元测试，不依赖外部环境
./mvnw verify    # 额外跑 *IT 集成测试，需要 Docker（Testcontainers）
```

**测试分层约定**：不依赖外部环境的用 `*Test` 命名（surefire 执行）；需要数据库等外部依赖的用 `*IT` 命名（failsafe 在 `verify` 阶段执行）。这样 `mvn test` 在任何机器上都能跑通。

## 接口约定

所有接口统一返回：

```json
{ "success": true, "code": "OK", "message": "success", "data": { } }
```

失败时 `success=false`，`code` 为业务错误码，HTTP 状态码与错误语义一致。参数校验失败时 `data` 为「字段名 → 提示语」的对象。

已有接口：

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/auth/login` | 登录，返回 JWT |
| GET | `/api/users/me` | 当前登录用户信息，需带 `Authorization: Bearer <token>` |
| GET | `/actuator/health` | 健康检查（公开） |

## 写新业务时的约定

1. **新建 feature 包**：`com.echoes.web.<feature>`，Controller / Service / Repository / Entity / DTO / ErrorCode 放在一起。
2. **错误处理**：抛 `BusinessException(YourErrorCode.XXX)`，不要手写 `ResponseEntity` 返回错误，不要在 Controller 里 try-catch。
3. **错误码**：在自己的 feature 里定义枚举实现 `ErrorCode`，编码用 `模块前缀_四位数字`（如 `ALBUM_3001`）。
4. **参数校验**：DTO 上加 Jakarta Validation 注解，Controller 上加 `@Valid`；复杂规则写自定义注解（参考 `@Username`）；新增/修改规则不同时用 `ValidationGroups`。
5. **返回值**：Controller 直接返回 `ApiResponse.ok(data)`，分页返回 `PageResult.of(page)`。
6. **实体**：继承 `BaseEntity`，主键与审计时间自动具备。
7. **改表结构**：新增 `db/migration/V{n}__xxx.sql`，**不要**改已提交的迁移脚本，也不要开 `ddl-auto: update`。
8. **公开接口**：把路径加进 `SecurityConstants.PUBLIC_PATHS`，不要改 `SecurityConfig`。
9. **接口权限**：方法上加 `@PreAuthorize("hasRole('ADMIN')")`（方法级安全已开启）。
10. **常量**：放 `com.echoes.common.constants` 下对应的类，不要在业务代码里写魔法值。

## 配置

生产部署需注入的环境变量：

| 变量 | 说明 |
|------|------|
| `SPRING_PROFILES_ACTIVE` | 设为 `prod` |
| `ECHOES_DB_URL` / `ECHOES_DB_USERNAME` / `ECHOES_DB_PASSWORD` | 数据库连接 |
| `ECHOES_JWT_SECRET` | JWT 签名密钥，**至少 32 字节随机串** |
| `ECHOES_ADMIN_PASSWORD` | 初始管理员密码（仅首次部署需要） |

## Spring Boot 4 注意事项

本工程用的是 Boot 4.1，与网上多数 3.x 教程有出入，改代码时注意：

- JSON mapper 注入的是 `tools.jackson.databind.json.JsonMapper`（Jackson 3），不是 `com.fasterxml.jackson.databind.ObjectMapper`。
- Spring Security 7 只支持 lambda DSL；`DaoAuthenticationProvider` 只有 `DaoAuthenticationProvider(UserDetailsService)` 一个构造器。
- Boot 4 模块化后，`@AutoConfigureMockMvc` / `@WebMvcTest` 在 `org.springframework.boot.webmvc.test.autoconfigure` 包，需要 `spring-boot-starter-webmvc-test` 依赖。
- Testcontainers 2.x 的 artifactId 统一加了 `testcontainers-` 前缀（`testcontainers-postgresql`、`testcontainers-junit-jupiter`）。
