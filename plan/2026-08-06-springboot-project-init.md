# Echoes-of-Time 后端工程初始化 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

## Context

`D:\proje\Echoes-of-Time` 目前只有 `spec/`（私人相册系统 PRD，4 个迭代）和 `.claude/`，**没有任何代码，也不是 git 仓库**，本机也**没有安装 JDK / Maven / Gradle**。

本 plan 只做一件事：把这个空目录初始化成一个**可直接上手写业务的 Spring Boot 工程骨架**。它不实现 spec 里的任何相册业务（上传、缩略图、共享相册等一律不做），但要把所有"写业务之前必须先搭好的公共设施"一次性搭完：多模块结构、统一响应体、错误码体系、业务异常、全局异常拦截、参数校验体系、常量目录、JPA 基础设施、Spring Security + JWT 认证闭环、application.yml 配置、测试基建。

完成后的验收标准：**新增一个业务接口时，除了写 Controller/Service/Repository/Entity 之外不需要再动任何基础设施代码。**

**Goal:** 初始化一个 Spring Boot 4.1.0 多模块（common + web）后端工程，具备完整的工程化基础设施，可直接开始写相册业务代码。

**Architecture:** Maven 多模块单体应用。`echoes-common` 放与业务无关的公共组件（统一响应体、错误码契约、业务异常、全局异常处理器、校验基建、JPA 基类、常量）；`echoes-web` 放可运行的应用（启动类、配置、安全、以及按 feature 分包的业务代码）。认证走 Spring Security 7 官方 OAuth2 Resource Server + HMAC 签名 JWT，无第三方 JWT 库、无手写 Filter。持久化用 Spring Data JPA + Flyway 管理表结构，PostgreSQL。

**Tech Stack:** Spring Boot 4.1.0 · Java 21 (LTS) · Maven 多模块 · Spring Data JPA (Hibernate 7.1) · PostgreSQL 17 · Flyway · Spring Security 7 (oauth2-resource-server + jose) · Jakarta Bean Validation (Hibernate Validator) · Lombok · JUnit 5 + Testcontainers

---

## Global Constraints

以下约束适用于**每一个** Task，不再逐条重复：

- **Spring Boot 版本固定为 `4.1.0`**（`spring-boot-starter-parent`），不要用 3.x 的写法。
- **Java 版本固定为 `21`**（`<java.version>21</java.version>`）。
- **groupId `com.echoes`**，根 artifactId `echoes-of-time`，版本 `0.0.1-SNAPSHOT`，模块 artifactId 为 `echoes-common` / `echoes-web`，基础包 `com.echoes.common` / `com.echoes.web`。
- **Jackson 3**：注入的 JSON mapper bean 类型是 `tools.jackson.databind.json.JsonMapper`（**不是** `com.fasterxml.jackson.databind.ObjectMapper`）。`@JsonProperty` 等注解仍在 `com.fasterxml.jackson.annotation` 包。
- **Spring Security 7**：只允许 lambda DSL（`http.csrf(csrf -> csrf.disable())`）；`DaoAuthenticationProvider` 只有 `DaoAuthenticationProvider(UserDetailsService)` 一个构造器，没有 `setUserDetailsService`。
- **所有持久化字段与列名用 snake_case**，表结构由 Flyway 迁移脚本定义，`spring.jpa.hibernate.ddl-auto` 永不设为 `update`/`create`。
- **代码风格**：优先用 `record` 表达不可变数据（DTO、配置属性、响应体）；实体类用 Lombok `@Getter/@Setter`；不写无用抽象、不做"以后可能会用到"的扩展点。每个类只做一件事。
- **注释与用户可见文案统一用中文**，代码标识符用英文。
- **每个 Task 结束时必须 `git commit`**，提交信息用 Conventional Commits（`feat:` / `chore:` / `test:`）。
- 所有 Maven 命令一律用 wrapper `./mvnw`（Windows PowerShell 下用 `.\mvnw.cmd`）。

---

## File Structure

```
D:\proje\Echoes-of-Time\
├── pom.xml                                  # 根 POM（packaging=pom，聚合两个模块）
├── mvnw / mvnw.cmd / .mvn/                  # Maven Wrapper
├── .gitignore
├── README.md                                # 启动方式、目录约定
├── compose.yaml                             # 本地开发用 PostgreSQL
├── plan/2026-08-06-springboot-project-init.md   # 本 plan 的项目内副本
├── spec/                                    # 已存在，不动
│
├── echoes-common/
│   ├── pom.xml
│   └── src/main/java/com/echoes/common/
│       ├── constants/
│       │   ├── ApiConstants.java            # 响应码常量、分页默认值、API 前缀
│       │   └── SecurityConstants.java       # token 前缀、claim 名、白名单路径（Task 7）
│       ├── error/
│       │   ├── ErrorCode.java               # 错误码契约（接口，业务模块可扩展）
│       │   └── CommonErrorCode.java         # 通用错误码枚举
│       ├── exception/
│       │   ├── BusinessException.java       # 唯一的业务异常类型
│       │   └── GlobalExceptionHandler.java  # @RestControllerAdvice，全局兜底
│       ├── result/
│       │   ├── ApiResponse.java             # 统一响应体
│       │   └── PageResult.java              # 统一分页响应体
│       ├── validation/
│       │   ├── ValidationGroups.java        # Create / Update 校验分组
│       │   ├── Username.java                # 自定义校验注解示例
│       │   └── UsernameValidator.java
│       └── jpa/
│           ├── BaseEntity.java              # id + 审计字段（@MappedSuperclass）
│           └── JpaAuditingConfig.java       # @EnableJpaAuditing
│
└── echoes-web/
    ├── pom.xml
    └── src/
        ├── main/java/com/echoes/web/
        │   ├── EchoesOfTimeApplication.java
        │   ├── config/
        │   │   ├── JwtProperties.java       # echoes.security.jwt.*
        │   │   ├── AdminProperties.java     # echoes.admin.*
        │   │   ├── JwtConfig.java           # SecretKey / JwtEncoder / JwtDecoder
        │   │   ├── SecurityConfig.java      # SecurityFilterChain + 密码器 + AuthenticationManager
        │   │   ├── WebConfig.java           # CORS
        │   │   └── AdminAccountInitializer.java  # 首次启动创建管理员账号
        │   ├── security/
        │   │   ├── SecurityUser.java        # UserDetails 实现
        │   │   ├── DbUserDetailsService.java
        │   │   ├── JwtTokenService.java     # 签发 token
        │   │   ├── SecurityUtils.java       # 取当前登录用户名
        │   │   ├── RestAuthenticationEntryPoint.java  # 401 统一 JSON
        │   │   ├── RestAccessDeniedHandler.java       # 403 统一 JSON
        │   │   └── SecurityResponseWriter.java
        │   ├── auth/
        │   │   ├── AuthController.java      # POST /api/auth/login
        │   │   ├── AuthService.java
        │   │   ├── AuthErrorCode.java       # 业务自用错误码示例
        │   │   └── dto/{LoginRequest,LoginResponse}.java
        │   └── user/
        │       ├── UserAccount.java, UserRole.java
        │       ├── UserAccountRepository.java
        │       ├── UserService.java
        │       ├── UserController.java      # GET /api/users/me
        │       ├── UserErrorCode.java
        │       └── dto/UserProfile.java
        ├── main/resources/
        │   ├── application.yml              # 基础配置（mock 值）
        │   ├── application-dev.yml
        │   ├── application-prod.yml
        │   └── db/migration/V1__init_user_account.sql
        └── test/java/com/echoes/web/
            ├── EchoesOfTimeApplicationTests.java
            ├── TestcontainersConfiguration.java
            ├── TestEchoesOfTimeApplication.java
            └── auth/AuthControllerIT.java
```

**分包原则**：`common` 按**技术职责**分包（它本来就是技术设施）；`web` 按**业务 feature** 分包（`auth/`、`user/`，一个 feature 的 Controller/Service/Repository/DTO 放在一起），只有跨 feature 的 `config/`、`security/` 单独成包。以后加相册业务就是新增 `web/media/`、`web/album/` 目录，不动其他地方。

---

## 前置说明：为什么这么选

| 决策 | 理由 |
|------|------|
| Maven 而非 Gradle | 用户已选择；多模块配置更直观，IDE 支持最好 |
| Java 21 | 用户已选择；LTS，工具链完全成熟 |
| PostgreSQL | 用户已选择；自建 VPS 场景最常用 |
| JWT 走 Spring Security 官方 oauth2-resource-server | 用户已选择；**不需要写 JwtUtil，也不需要写 OncePerRequestFilter**，token 解析/校验/异常全部由框架完成，代码量最小 |
| Flyway + `ddl-auto: validate` | 表结构以 SQL 为唯一事实来源，避免 Hibernate 自动改表在生产上出事；`validate` 能在启动时立刻发现实体与表不一致 |
| Testcontainers | 集成测试跑在真实 PostgreSQL 上，避免 H2 方言差异导致"测试过了线上挂" |

**⚠️ Testcontainers 与 compose.yaml 都需要本机安装并启动 Docker Desktop。** Task 0 会检查；若本机没有 Docker，见 Task 0 Step 5 的降级方案（用本地/远程 PostgreSQL 实例代替，只影响测试跑法，不影响主代码）。

---

## Task 0: 环境准备与仓库初始化

**Files:**
- Create: `.gitignore`
- Create: `plan/2026-08-06-springboot-project-init.md`（本文档副本）

**Interfaces:**
- Consumes: 无
- Produces: 可用的 `java` / `mvn` / `git` 命令；已初始化的 git 仓库（默认分支 `main`）

- [ ] **Step 1: 安装 JDK 21**

PowerShell 中执行：

```powershell
winget install --id EclipseAdoptium.Temurin.21.JDK -e --accept-package-agreements --accept-source-agreements
```

若无 winget，从 https://adoptium.net/temurin/releases/?version=21 下载 Windows x64 `.msi` 安装。

安装后**新开一个终端**（PATH 需要重新加载），验证：

```powershell
java -version
```

Expected: 输出包含 `openjdk version "21.0.x"`。

- [ ] **Step 2: 安装 Maven**

```powershell
winget install --id Apache.Maven -e --accept-package-agreements --accept-source-agreements
```

若无 winget，从 https://maven.apache.org/download.cgi 下载 `apache-maven-3.9.x-bin.zip`，解压到 `C:\tools\maven`，把 `C:\tools\maven\bin` 加进系统 PATH。

**新开终端**后验证：

```powershell
mvn -v
```

Expected: 输出 `Apache Maven 3.9.x` 且 `Java version: 21.x`。

- [ ] **Step 3: 设置 JAVA_HOME（若 Step 2 显示 Java version 不是 21）**

```powershell
[Environment]::SetEnvironmentVariable("JAVA_HOME", "C:\Program Files\Eclipse Adoptium\jdk-21.0.x-hotspot", "User")
```

（把路径换成实际安装路径：`Get-ChildItem "C:\Program Files\Eclipse Adoptium"`）新开终端后重新执行 `mvn -v` 确认。

- [ ] **Step 4: 初始化 git 仓库**

```powershell
cd D:\proje\Echoes-of-Time
git init -b main
```

Expected: 输出 `Initialized empty Git repository in D:/proje/Echoes-of-Time/.git/`。

- [ ] **Step 5: 检查 Docker（用于 Testcontainers 与本地 PostgreSQL）**

```powershell
docker version
```

Expected: 输出 Client 与 Server 两段版本信息。

**若 Docker 不可用**（命令不存在或 Server 段报错）：从 https://www.docker.com/products/docker-desktop/ 安装 Docker Desktop 并启动。

**若坚持不装 Docker 的降级方案**：本机或局域网安装一个 PostgreSQL 17，建库 `echoes_of_time`、用户 `echoes`；然后在 Task 6 中**跳过** Testcontainers 相关依赖与 `TestcontainersConfiguration.java`，改为在 `echoes-web/src/test/resources/application.yml` 里写死该实例的连接信息。本 plan 其余内容不受影响。

- [ ] **Step 6: 创建 .gitignore**

`D:\proje\Echoes-of-Time\.gitignore`：

```gitignore
# Maven
target/
!.mvn/wrapper/maven-wrapper.jar
!**/src/main/**/target/
!**/src/test/**/target/

# IDE
.idea/
*.iml
*.ipr
*.iws
.vscode/
.settings/
.project
.classpath
nbproject/private/
build/
!**/src/main/**/build/
!**/src/test/**/build/

# 日志与本地配置
logs/
*.log
.env
application-local.yml

# 系统
.DS_Store
Thumbs.db
HELP.md
```

- [ ] **Step 7: 把本 plan 存一份到项目里**

创建 `plan/2026-08-06-springboot-project-init.md`，内容为本文档全文（供后续实现者随时查阅）。

- [ ] **Step 8: 提交**

```powershell
git add .gitignore plan/
git commit -m "chore: 初始化仓库并加入工程初始化 plan"
```

---

## Task 1: Maven 多模块骨架与可启动的应用

**Files:**
- Create: `pom.xml`
- Create: `echoes-common/pom.xml`
- Create: `echoes-web/pom.xml`
- Create: `echoes-web/src/main/java/com/echoes/web/EchoesOfTimeApplication.java`
- Create: `echoes-web/src/main/resources/application.yml`
- Test: `echoes-web/src/test/java/com/echoes/web/EchoesOfTimeApplicationTests.java`
- Create: `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`（由命令生成）

**Interfaces:**
- Consumes: Task 0 的 JDK/Maven/git
- Produces:
  - Maven 坐标 `com.echoes:echoes-common:0.0.1-SNAPSHOT`、`com.echoes:echoes-web:0.0.1-SNAPSHOT`
  - `com.echoes.web.EchoesOfTimeApplication`（`scanBasePackages = "com.echoes"`，`@ConfigurationPropertiesScan("com.echoes")`）
  - 根 POM 的 `<dependencyManagement>` 已声明 `echoes-common`，子模块引用时不写版本号

- [ ] **Step 1: 创建根 POM**

`D:\proje\Echoes-of-Time\pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>4.1.0</version>
        <relativePath/>
    </parent>

    <groupId>com.echoes</groupId>
    <artifactId>echoes-of-time</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <packaging>pom</packaging>

    <name>echoes-of-time</name>
    <description>Echoes of Time - 自建私人相册系统后端</description>

    <modules>
        <module>echoes-common</module>
        <module>echoes-web</module>
    </modules>

    <properties>
        <java.version>21</java.version>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <project.reporting.outputEncoding>UTF-8</project.reporting.outputEncoding>
    </properties>

    <dependencyManagement>
        <dependencies>
            <!-- 模块间互相引用时不必写版本号 -->
            <dependency>
                <groupId>com.echoes</groupId>
                <artifactId>echoes-common</artifactId>
                <version>${project.version}</version>
            </dependency>
        </dependencies>
    </dependencyManagement>
</project>
```

- [ ] **Step 2: 创建 common 模块 POM**

`echoes-common/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>com.echoes</groupId>
        <artifactId>echoes-of-time</artifactId>
        <version>0.0.1-SNAPSHOT</version>
    </parent>

    <artifactId>echoes-common</artifactId>
    <name>echoes-common</name>
    <description>公共组件：统一响应、错误码、异常、校验、常量、JPA 基类</description>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <!-- 只要 Pageable/Page 类型，不引入 starter-data-jpa，避免此时触发 DataSource 自动配置 -->
        <dependency>
            <groupId>org.springframework.data</groupId>
            <artifactId>spring-data-commons</artifactId>
        </dependency>

        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
    <!-- 注意：common 是库模块，不能声明 spring-boot-maven-plugin，否则会被打成可执行 jar -->
</project>
```

- [ ] **Step 3: 创建 web 模块 POM**

`echoes-web/pom.xml`：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>com.echoes</groupId>
        <artifactId>echoes-of-time</artifactId>
        <version>0.0.1-SNAPSHOT</version>
    </parent>

    <artifactId>echoes-web</artifactId>
    <name>echoes-web</name>
    <description>后端业务模块：应用入口、配置、安全、业务接口</description>

    <dependencies>
        <dependency>
            <groupId>com.echoes</groupId>
            <artifactId>echoes-common</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
        </dependency>

        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 4: 生成 Maven Wrapper**

在项目根目录执行：

```powershell
mvn -N wrapper:wrapper -Dmaven=3.9.9
```

Expected: 根目录出现 `mvnw`、`mvnw.cmd`、`.mvn/wrapper/maven-wrapper.properties`。

- [ ] **Step 5: 写启动类**

`echoes-web/src/main/java/com/echoes/web/EchoesOfTimeApplication.java`：

```java
package com.echoes.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 应用入口。
 *
 * <p>扫描范围放大到 {@code com.echoes}，让 echoes-common 里的 @Configuration、
 * @RestControllerAdvice 等组件同样被纳入容器。
 */
@SpringBootApplication(scanBasePackages = "com.echoes")
@ConfigurationPropertiesScan("com.echoes")
public class EchoesOfTimeApplication {

    public static void main(String[] args) {
        SpringApplication.run(EchoesOfTimeApplication.class, args);
    }
}
```

- [ ] **Step 6: 写最小 application.yml**

`echoes-web/src/main/resources/application.yml`（Task 6/7/9 会继续往里加）：

```yaml
spring:
  application:
    name: echoes-of-time

server:
  port: 8080
  servlet:
    encoding:
      charset: UTF-8
      force: true

logging:
  level:
    com.echoes: DEBUG
```

- [ ] **Step 7: 写冒烟测试**

`echoes-web/src/test/java/com/echoes/web/EchoesOfTimeApplicationTests.java`：

```java
package com.echoes.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class EchoesOfTimeApplicationTests {

    @Test
    void contextLoads() {
        // Spring 容器能正常启动即通过
    }
}
```

- [ ] **Step 8: 运行构建，确认全绿**

```powershell
.\mvnw.cmd clean test
```

Expected: `BUILD SUCCESS`，且 reactor 里出现 `echoes-of-time`、`echoes-common`、`echoes-web` 三行。

- [ ] **Step 9: 启动一次应用确认能跑起来**

```powershell
.\mvnw.cmd -pl echoes-web spring-boot:run
```

Expected: 日志出现 `Tomcat started on port 8080`、`Started EchoesOfTimeApplication in x.xxx seconds`。确认后 `Ctrl+C` 停止。

- [ ] **Step 10: 提交**

```powershell
git add pom.xml echoes-common/pom.xml echoes-web/pom.xml mvnw mvnw.cmd .mvn echoes-web/src
git commit -m "feat: 搭建 Spring Boot 4.1 多模块骨架（common + web）"
```

---

## Task 2: 错误码体系与业务异常

**Files:**
- Create: `echoes-common/src/main/java/com/echoes/common/error/ErrorCode.java`
- Create: `echoes-common/src/main/java/com/echoes/common/error/CommonErrorCode.java`
- Create: `echoes-common/src/main/java/com/echoes/common/exception/BusinessException.java`
- Test: `echoes-common/src/test/java/com/echoes/common/exception/BusinessExceptionTest.java`

**Interfaces:**
- Consumes: Task 1 的 `echoes-common` 模块
- Produces:
  - `ErrorCode` 接口：`String getCode()` / `String getMessage()` / `HttpStatus getHttpStatus()`
  - `CommonErrorCode` 枚举（implements ErrorCode）：`INVALID_PARAM`、`UNAUTHORIZED`、`FORBIDDEN`、`NOT_FOUND`、`METHOD_NOT_ALLOWED`、`CONFLICT`、`INTERNAL_ERROR`
  - `BusinessException(ErrorCode)` / `BusinessException(ErrorCode, String message)` / `BusinessException(ErrorCode, String message, Throwable cause)`，暴露 `getErrorCode()`

**设计说明（实现者必读）**：`ErrorCode` 做成**接口**而不是一个大枚举，是为了让每个业务 feature 自己定义枚举（如 `AuthErrorCode`、`UserErrorCode`），避免所有错误码堆在一个文件里越写越乱；全局异常处理器只依赖 `ErrorCode` 接口，加新错误码不需要改它。

- [ ] **Step 1: 写失败的测试**

`echoes-common/src/test/java/com/echoes/common/exception/BusinessExceptionTest.java`：

```java
package com.echoes.common.exception;

import com.echoes.common.error.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessExceptionTest {

    @Test
    void 只传错误码时应使用错误码的默认提示语() {
        BusinessException exception = new BusinessException(CommonErrorCode.NOT_FOUND);

        assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
        assertThat(exception.getMessage()).isEqualTo("请求的资源不存在");
        assertThat(exception.getErrorCode().getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void 传入自定义提示语时应覆盖默认提示语() {
        BusinessException exception = new BusinessException(CommonErrorCode.NOT_FOUND, "相册不存在");

        assertThat(exception.getMessage()).isEqualTo("相册不存在");
        assertThat(exception.getErrorCode().getCode()).isEqualTo("COMMON_0404");
    }

    @Test
    void 应保留异常原因() {
        Throwable cause = new IllegalStateException("底层错误");
        BusinessException exception =
                new BusinessException(CommonErrorCode.INTERNAL_ERROR, "处理失败", cause);

        assertThat(exception.getCause()).isSameAs(cause);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-common test
```

Expected: 编译失败，提示找不到符号 `BusinessException` / `CommonErrorCode`。

- [ ] **Step 3: 写 ErrorCode 接口**

`echoes-common/src/main/java/com/echoes/common/error/ErrorCode.java`：

```java
package com.echoes.common.error;

import org.springframework.http.HttpStatus;

/**
 * 错误码契约。
 *
 * <p>各业务模块自行定义枚举实现本接口（例如 AuthErrorCode、UserErrorCode），
 * 全局异常处理器只依赖本接口，新增错误码无需改动公共代码。
 *
 * <p>编码约定：{@code 模块前缀_四位数字}，如 {@code COMMON_0404}、{@code AUTH_1001}。
 */
public interface ErrorCode {

    /** 对外暴露的错误码，客户端据此做分支处理，一旦发布不要修改。 */
    String getCode();

    /** 默认的用户可读提示语。 */
    String getMessage();

    /** 该错误对应的 HTTP 状态码。 */
    HttpStatus getHttpStatus();
}
```

- [ ] **Step 4: 写 CommonErrorCode 枚举**

`echoes-common/src/main/java/com/echoes/common/error/CommonErrorCode.java`：

```java
package com.echoes.common.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 与具体业务无关的通用错误码。业务错误码请在各自模块中定义。 */
@Getter
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {

    INVALID_PARAM("COMMON_0400", "请求参数不合法", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED("COMMON_0401", "未登录或登录已失效", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("COMMON_0403", "没有权限执行该操作", HttpStatus.FORBIDDEN),
    NOT_FOUND("COMMON_0404", "请求的资源不存在", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("COMMON_0405", "不支持的请求方法", HttpStatus.METHOD_NOT_ALLOWED),
    CONFLICT("COMMON_0409", "数据冲突，操作未完成", HttpStatus.CONFLICT),
    INTERNAL_ERROR("COMMON_0500", "系统内部错误，请稍后再试", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
```

- [ ] **Step 5: 写 BusinessException**

`echoes-common/src/main/java/com/echoes/common/exception/BusinessException.java`：

```java
package com.echoes.common.exception;

import com.echoes.common.error.ErrorCode;
import lombok.Getter;

/**
 * 业务异常。
 *
 * <p>业务代码遇到预期内的失败时抛出本异常，由 {@link GlobalExceptionHandler}
 * 统一转换为带错误码的 HTTP 响应。**不要**在业务代码里手写 ResponseEntity 返回错误。
 */
@Getter
public class BusinessException extends RuntimeException {

    private final transient ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

```powershell
.\mvnw.cmd -pl echoes-common test
```

Expected: `Tests run: 3, Failures: 0, Errors: 0` / `BUILD SUCCESS`。

- [ ] **Step 7: 提交**

```powershell
git add echoes-common/src
git commit -m "feat(common): 新增错误码契约、通用错误码与业务异常"
```

---

## Task 3: 统一响应体与常量目录

**Files:**
- Create: `echoes-common/src/main/java/com/echoes/common/constants/ApiConstants.java`
- Create: `echoes-common/src/main/java/com/echoes/common/result/ApiResponse.java`
- Create: `echoes-common/src/main/java/com/echoes/common/result/PageResult.java`
- Test: `echoes-common/src/test/java/com/echoes/common/result/ApiResponseTest.java`
- Test: `echoes-common/src/test/java/com/echoes/common/result/PageResultTest.java`

**Interfaces:**
- Consumes: Task 2 的 `ErrorCode`、`CommonErrorCode`
- Produces:
  - `ApiResponse<T>` record，字段 `(boolean success, String code, String message, T data)`
  - 工厂方法：`ApiResponse.ok()`、`ApiResponse.ok(T data)`、`ApiResponse.fail(ErrorCode)`、`ApiResponse.fail(ErrorCode, String message)`、`ApiResponse.fail(ErrorCode, String message, T data)`
  - `PageResult<T>` record，字段 `(List<T> items, long total, int page, int size)`，工厂方法 `PageResult.of(Page<T>)`
  - `ApiConstants`：`SUCCESS_CODE = "OK"`、`SUCCESS_MESSAGE = "success"`、`API_PREFIX = "/api"`、`DEFAULT_PAGE_SIZE = 20`、`MAX_PAGE_SIZE = 100`

- [ ] **Step 1: 写失败的测试**

`echoes-common/src/test/java/com/echoes/common/result/ApiResponseTest.java`：

```java
package com.echoes.common.result;

import com.echoes.common.error.CommonErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void 成功响应应带固定的成功码与数据() {
        ApiResponse<String> response = ApiResponse.ok("hello");

        assertThat(response.success()).isTrue();
        assertThat(response.code()).isEqualTo("OK");
        assertThat(response.message()).isEqualTo("success");
        assertThat(response.data()).isEqualTo("hello");
    }

    @Test
    void 无数据的成功响应data应为null() {
        ApiResponse<Void> response = ApiResponse.ok();

        assertThat(response.success()).isTrue();
        assertThat(response.data()).isNull();
    }

    @Test
    void 失败响应应带错误码与默认提示语() {
        ApiResponse<Void> response = ApiResponse.fail(CommonErrorCode.NOT_FOUND);

        assertThat(response.success()).isFalse();
        assertThat(response.code()).isEqualTo("COMMON_0404");
        assertThat(response.message()).isEqualTo("请求的资源不存在");
    }

    @Test
    void 失败响应可携带自定义提示语与明细数据() {
        ApiResponse<java.util.Map<String, String>> response = ApiResponse.fail(
                CommonErrorCode.INVALID_PARAM, "参数校验未通过", java.util.Map.of("username", "不能为空"));

        assertThat(response.message()).isEqualTo("参数校验未通过");
        assertThat(response.data()).containsEntry("username", "不能为空");
    }
}
```

`echoes-common/src/test/java/com/echoes/common/result/PageResultTest.java`：

```java
package com.echoes.common.result;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResultTest {

    @Test
    void 应从SpringData的Page正确转换() {
        PageResult<String> result = PageResult.of(
                new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 7));

        assertThat(result.items()).containsExactly("a", "b");
        assertThat(result.total()).isEqualTo(7);
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(2);
    }

    @Test
    void 空页应返回空列表而不是null() {
        PageResult<String> result = PageResult.of(
                new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(result.items()).isEmpty();
        assertThat(result.total()).isZero();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-common test
```

Expected: 编译失败，找不到 `ApiResponse` / `PageResult`。

- [ ] **Step 3: 写 ApiConstants**

`echoes-common/src/main/java/com/echoes/common/constants/ApiConstants.java`：

```java
package com.echoes.common.constants;

/** 接口层通用常量。 */
public final class ApiConstants {

    private ApiConstants() {
    }

    /** 成功响应固定使用的业务码。 */
    public static final String SUCCESS_CODE = "OK";

    /** 成功响应固定使用的提示语。 */
    public static final String SUCCESS_MESSAGE = "success";

    /** 所有业务接口的统一前缀。 */
    public static final String API_PREFIX = "/api";

    /** 分页查询默认每页条数。 */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** 分页查询允许的最大每页条数，防止一次性拉爆内存。 */
    public static final int MAX_PAGE_SIZE = 100;
}
```

- [ ] **Step 4: 写 ApiResponse**

`echoes-common/src/main/java/com/echoes/common/result/ApiResponse.java`：

```java
package com.echoes.common.result;

import com.echoes.common.constants.ApiConstants;
import com.echoes.common.error.ErrorCode;

/**
 * 统一响应体。所有接口一律返回本类型。
 *
 * @param success 是否成功，客户端优先判断此字段
 * @param code    业务码，成功固定为 {@code OK}，失败为 {@link ErrorCode#getCode()}
 * @param message 用户可读提示语
 * @param data    业务数据；失败时可放错误明细（如字段校验结果），无数据时为 null
 */
public record ApiResponse<T>(boolean success, String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, ApiConstants.SUCCESS_CODE, ApiConstants.SUCCESS_MESSAGE, data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, ApiConstants.SUCCESS_CODE, ApiConstants.SUCCESS_MESSAGE, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return new ApiResponse<>(false, errorCode.getCode(), errorCode.getMessage(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return new ApiResponse<>(false, errorCode.getCode(), message, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message, T data) {
        return new ApiResponse<>(false, errorCode.getCode(), message, data);
    }
}
```

- [ ] **Step 5: 写 PageResult**

`echoes-common/src/main/java/com/echoes/common/result/PageResult.java`：

```java
package com.echoes.common.result;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 统一分页响应体。
 *
 * <p>不要直接把 Spring Data 的 {@link Page} 序列化给客户端——它的 JSON 结构
 * 会随 Spring Data 版本变化，且包含大量客户端用不到的字段。
 *
 * @param items 当前页数据
 * @param total 总条数
 * @param page  当前页码，从 0 开始
 * @param size  每页条数
 */
public record PageResult<T>(List<T> items, long total, int page, int size) {

    public static <T> PageResult<T> of(Page<T> page) {
        return new PageResult<>(page.getContent(), page.getTotalElements(), page.getNumber(), page.getSize());
    }
}
```

- [ ] **Step 6: 运行测试确认通过**

```powershell
.\mvnw.cmd -pl echoes-common test
```

Expected: `Tests run: 9, Failures: 0, Errors: 0` / `BUILD SUCCESS`。

- [ ] **Step 7: 提交**

```powershell
git add echoes-common/src
git commit -m "feat(common): 新增统一响应体、分页响应体与接口常量"
```

---

## Task 4: 全局异常拦截

**Files:**
- Create: `echoes-common/src/main/java/com/echoes/common/exception/GlobalExceptionHandler.java`
- Test: `echoes-common/src/test/java/com/echoes/common/exception/GlobalExceptionHandlerTest.java`

**Interfaces:**
- Consumes: Task 2 的 `BusinessException` / `ErrorCode` / `CommonErrorCode`，Task 3 的 `ApiResponse`
- Produces: `com.echoes.common.exception.GlobalExceptionHandler`（`@RestControllerAdvice`），保证**任何**从 Controller 抛出的异常都被转换成 `ApiResponse` JSON，HTTP 状态码来自 `ErrorCode.getHttpStatus()`。Task 5 会往里加校验相关处理，Task 7 会往里加安全相关处理。

**设计说明**：处理器按"从具体到兜底"排列。`@ExceptionHandler(Exception.class)` 是最后一道防线，**必须打印完整堆栈**（`log.error`），但**绝不能把堆栈或原始异常信息返回给客户端**——只返回 `INTERNAL_ERROR` 的固定提示语。

- [ ] **Step 1: 写失败的测试**

`echoes-common/src/test/java/com/echoes/common/exception/GlobalExceptionHandlerTest.java`：

```java
package com.echoes.common.exception;

import com.echoes.common.error.CommonErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 业务异常应转换为对应状态码与错误码() throws Exception {
        mockMvc.perform(get("/probe/business"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_0404"))
                .andExpect(jsonPath("$.message").value("相册不存在"));
    }

    @Test
    void 未知异常应转换为500且不泄漏内部信息() throws Exception {
        mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_0500"))
                .andExpect(jsonPath("$.message").value(CommonErrorCode.INTERNAL_ERROR.getMessage()));
    }

    @Test
    void 请求方法不支持应返回405() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/probe/business"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("COMMON_0405"));
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/business")
        String business() {
            throw new BusinessException(CommonErrorCode.NOT_FOUND, "相册不存在");
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("这条信息不应该出现在响应里");
        }
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-common test -Dtest=GlobalExceptionHandlerTest
```

Expected: 编译失败，找不到 `GlobalExceptionHandler`。

- [ ] **Step 3: 写 GlobalExceptionHandler**

`echoes-common/src/main/java/com/echoes/common/exception/GlobalExceptionHandler.java`：

```java
package com.echoes.common.exception;

import com.echoes.common.error.CommonErrorCode;
import com.echoes.common.error.ErrorCode;
import com.echoes.common.result.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常拦截。
 *
 * <p>规则：业务代码只管抛异常，响应格式与状态码一律由这里决定。
 * 新增业务错误码时**不需要**改动本类——只要错误码实现了 {@link ErrorCode} 即可。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 预期内的业务失败。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        log.warn("业务异常 code={} message={}", errorCode.getCode(), ex.getMessage());
        return build(errorCode, ex.getMessage());
    }

    /** 请求体 JSON 格式错误、缺少必填查询参数、路径变量类型不匹配。 */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex) {
        log.warn("请求格式错误: {}", ex.getMessage());
        return build(CommonErrorCode.INVALID_PARAM, CommonErrorCode.INVALID_PARAM.getMessage());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.warn("请求方法不支持: {}", ex.getMessage());
        return build(CommonErrorCode.METHOD_NOT_ALLOWED, CommonErrorCode.METHOD_NOT_ALLOWED.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException ex) {
        log.warn("接口不存在: {}", ex.getResourcePath());
        return build(CommonErrorCode.NOT_FOUND, CommonErrorCode.NOT_FOUND.getMessage());
    }

    /** 唯一约束、外键约束等数据库层冲突。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.warn("数据完整性冲突", ex);
        return build(CommonErrorCode.CONFLICT, CommonErrorCode.CONFLICT.getMessage());
    }

    /** 兜底：任何未被上面覆盖的异常。堆栈只进日志，不返回给客户端。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("未预期的系统异常", ex);
        return build(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.getMessage());
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, String message) {
        return ResponseEntity.status(errorCode.getHttpStatus()).body(ApiResponse.fail(errorCode, message));
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

```powershell
.\mvnw.cmd -pl echoes-common test -Dtest=GlobalExceptionHandlerTest
```

Expected: `Tests run: 3, Failures: 0, Errors: 0`。

- [ ] **Step 5: 跑全量构建确认没破坏别的**

```powershell
.\mvnw.cmd clean test
```

Expected: `BUILD SUCCESS`。

- [ ] **Step 6: 提交**

```powershell
git add echoes-common/src
git commit -m "feat(common): 新增全局异常拦截器"
```

---

## Task 5: 参数校验体系

**Files:**
- Create: `echoes-common/src/main/java/com/echoes/common/validation/ValidationGroups.java`
- Create: `echoes-common/src/main/java/com/echoes/common/validation/Username.java`
- Create: `echoes-common/src/main/java/com/echoes/common/validation/UsernameValidator.java`
- Modify: `echoes-common/src/main/java/com/echoes/common/exception/GlobalExceptionHandler.java`（新增 3 个校验异常处理方法）
- Test: `echoes-common/src/test/java/com/echoes/common/validation/UsernameValidatorTest.java`
- Test: `echoes-common/src/test/java/com/echoes/common/exception/ValidationExceptionHandlingTest.java`

**Interfaces:**
- Consumes: Task 4 的 `GlobalExceptionHandler`，Task 3 的 `ApiResponse`
- Produces:
  - `ValidationGroups.Create` / `ValidationGroups.Update` 校验分组标记接口
  - `@Username` 校验注解（4–20 位字母数字下划线）+ `UsernameValidator`
  - 校验失败的统一响应契约：HTTP 400、`code = COMMON_0400`、`data` 为 `Map<String,String>`（字段名 → 提示语）或 `List<String>`（方法级校验的提示语列表）

**设计说明**：三个来源的校验失败都要覆盖——① `@Valid @RequestBody` 抛 `MethodArgumentNotValidException`（是 `BindException` 子类，一个处理器覆盖两者）；② Controller 类上加 `@Validated` 后校验 `@RequestParam`/`@PathVariable`，Spring 6.1+ 抛 `HandlerMethodValidationException`；③ Service 层 `@Validated` 抛 `ConstraintViolationException`。

- [ ] **Step 1: 写失败的测试（自定义校验器）**

`echoes-common/src/test/java/com/echoes/common/validation/UsernameValidatorTest.java`：

```java
package com.echoes.common.validation;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UsernameValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    record Form(@Username String username) {
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "user_01", "Echoes2026", "abcd", "a_123456789012345678"})
    @NullSource
    void 合法用户名与null应通过(String value) {
        // null 交给 @NotBlank 管，本注解不负责必填校验
        assertThat(validator.validate(new Form(value))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "有中文", "with space", "with-dash", "aaaaaaaaaaaaaaaaaaaaa", ""})
    void 非法用户名应被拒绝(String value) {
        assertThat(validator.validate(new Form(value)))
                .isNotEmpty()
                .allSatisfy(violation ->
                        assertThat(violation.getMessage()).isEqualTo("用户名只能包含字母、数字、下划线，长度 4-20"));
    }
}
```

> `@ValueSource` 只接受编译期常量，所以边界值直接写字面量：`"a_123456789012345678"` 是 20 字符（合法上界），`"aaaaaaaaaaaaaaaaaaaaa"` 是 21 字符（超限）。

- [ ] **Step 2: 写失败的测试（校验异常 → HTTP 响应）**

`echoes-common/src/test/java/com/echoes/common/exception/ValidationExceptionHandlingTest.java`：

```java
package com.echoes.common.exception;

import com.echoes.common.validation.Username;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ValidationExceptionHandlingTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 请求体字段校验失败应返回400并逐字段列出原因() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "ab", "nickname": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_0400"))
                .andExpect(jsonPath("$.data.username").value("用户名只能包含字母、数字、下划线，长度 4-20"))
                .andExpect(jsonPath("$.data.nickname").value("昵称不能为空"));
    }

    @Test
    void 校验通过时应正常返回() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "echoes", "nickname": "小回声"}
                                """))
                .andExpect(status().isOk());
    }

    record ProbeForm(@Username String username, @NotBlank(message = "昵称不能为空") String nickname) {
    }

    @RestController
    static class ProbeController {

        @PostMapping("/probe/validate")
        String validate(@Valid @RequestBody ProbeForm form) {
            return form.nickname();
        }
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-common test -Dtest='UsernameValidatorTest,ValidationExceptionHandlingTest'
```

Expected: 编译失败，找不到 `Username`。

- [ ] **Step 4: 写校验分组**

`echoes-common/src/main/java/com/echoes/common/validation/ValidationGroups.java`：

```java
package com.echoes.common.validation;

/**
 * 校验分组。
 *
 * <p>同一个 DTO 在新增与修改场景下校验规则往往不同（例如新增时 id 必须为空、
 * 修改时 id 必填）。用法：
 * <pre>
 * record AlbumForm(
 *     &#64;Null(groups = Create.class) &#64;NotNull(groups = Update.class) Long id,
 *     &#64;NotBlank String name) {}
 *
 * &#64;PostMapping
 * void create(&#64;Validated(Create.class) &#64;RequestBody AlbumForm form) { ... }
 * </pre>
 *
 * <p>注意：使用分组时 Controller 上要用 {@code @Validated} 而不是 {@code @Valid}。
 */
public final class ValidationGroups {

    private ValidationGroups() {
    }

    /** 新增场景。 */
    public interface Create {
    }

    /** 修改场景。 */
    public interface Update {
    }
}
```

- [ ] **Step 5: 写自定义校验注解与校验器**

`echoes-common/src/main/java/com/echoes/common/validation/Username.java`：

```java
package com.echoes.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 用户名格式校验：4-20 位字母、数字或下划线。
 *
 * <p>按 Bean Validation 惯例，{@code null} 视为通过——必填请另外叠加 {@code @NotBlank}。
 *
 * <p>这个注解同时是"如何新增自定义校验"的范例：新建注解 + 实现 ConstraintValidator，
 * 无需任何注册动作。
 */
@Documented
@Constraint(validatedBy = UsernameValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface Username {

    String message() default "用户名只能包含字母、数字、下划线，长度 4-20";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
```

`echoes-common/src/main/java/com/echoes/common/validation/UsernameValidator.java`：

```java
package com.echoes.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.regex.Pattern;

public class UsernameValidator implements ConstraintValidator<Username, String> {

    private static final Pattern PATTERN = Pattern.compile("^[A-Za-z0-9_]{4,20}$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || PATTERN.matcher(value).matches();
    }
}
```

- [ ] **Step 6: 给 GlobalExceptionHandler 补上校验异常处理**

在 `GlobalExceptionHandler` 中，**紧跟在 `handleBusiness` 之后**插入以下三个方法，并补齐 import：

```java
    /** @Valid/@Validated 校验 @RequestBody 或表单对象失败。 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Map<String, String>>> handleBindException(BindException ex) {
        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        fieldError -> Objects.requireNonNullElse(fieldError.getDefaultMessage(), "参数不合法"),
                        (first, second) -> first,
                        LinkedHashMap::new));
        log.warn("参数校验失败: {}", fieldErrors);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), fieldErrors));
    }

    /** Controller 上标注 @Validated 后，@RequestParam / @PathVariable 校验失败。 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<List<String>>> handleHandlerMethodValidation(
            HandlerMethodValidationException ex) {
        List<String> messages = ex.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(Objects::nonNull)
                .toList();
        log.warn("方法参数校验失败: {}", messages);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), messages));
    }

    /** Service 层 @Validated 校验失败。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<List<String>>> handleConstraintViolation(ConstraintViolationException ex) {
        List<String> messages = ex.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .toList();
        log.warn("约束校验失败: {}", messages);
        return ResponseEntity.status(CommonErrorCode.INVALID_PARAM.getHttpStatus())
                .body(ApiResponse.fail(CommonErrorCode.INVALID_PARAM,
                        CommonErrorCode.INVALID_PARAM.getMessage(), messages));
    }
```

需要新增的 import：

```java
import jakarta.validation.ConstraintViolationException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
```

- [ ] **Step 7: 运行测试确认通过**

```powershell
.\mvnw.cmd -pl echoes-common test
```

Expected: 全部通过，`BUILD SUCCESS`。

- [ ] **Step 8: 提交**

```powershell
git add echoes-common/src
git commit -m "feat(common): 新增参数校验体系（分组、自定义注解、校验异常统一处理）"
```

---

## Task 6: JPA 基础设施、数据库配置与用户表

**Files:**
- Modify: `echoes-common/pom.xml`（把 `spring-data-commons` 换成 `spring-boot-starter-data-jpa`）
- Create: `echoes-common/src/main/java/com/echoes/common/jpa/BaseEntity.java`
- Create: `echoes-common/src/main/java/com/echoes/common/jpa/JpaAuditingConfig.java`
- Modify: `echoes-web/pom.xml`（新增 postgresql、flyway、docker-compose、testcontainers 依赖）
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserRole.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserAccount.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserAccountRepository.java`
- Create: `echoes-web/src/main/resources/db/migration/V1__init_user_account.sql`
- Modify: `echoes-web/src/main/resources/application.yml`
- Create: `compose.yaml`
- Test: `echoes-web/src/test/java/com/echoes/web/TestcontainersConfiguration.java`
- Test: `echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication.java`
- Test: `echoes-web/src/test/java/com/echoes/web/user/UserAccountRepositoryIT.java`
- Modify: `echoes-web/src/test/java/com/echoes/web/EchoesOfTimeApplicationTests.java`

**Interfaces:**
- Consumes: Task 1 的模块结构
- Produces:
  - `com.echoes.common.jpa.BaseEntity`：`Long getId()`、`Instant getCreatedAt()`、`Instant getUpdatedAt()`
  - `com.echoes.web.user.UserRole`：枚举 `ADMIN` / `USER`
  - `com.echoes.web.user.UserAccount`：`getUsername()/setUsername`、`getPassword()/setPassword`、`getNickname()/setNickname`、`getRole()/setRole`、`isEnabled()/setEnabled`
  - `com.echoes.web.user.UserAccountRepository`：`Optional<UserAccount> findByUsername(String)`、`boolean existsByUsername(String)`
  - 表 `user_account`
  - 测试基建：`TestcontainersConfiguration`（PostgreSQL 17 + `@ServiceConnection`）

- [ ] **Step 1: 调整 common 依赖**

`echoes-common/pom.xml` 中，把

```xml
        <dependency>
            <groupId>org.springframework.data</groupId>
            <artifactId>spring-data-commons</artifactId>
        </dependency>
```

替换为

```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
```

- [ ] **Step 2: 调整 web 依赖**

`echoes-web/pom.xml` 的 `<dependencies>` 中追加：

```xml
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-database-postgresql</artifactId>
        </dependency>
        <dependency>
            <groupId>org.postgresql</groupId>
            <artifactId>postgresql</artifactId>
            <scope>runtime</scope>
        </dependency>

        <!-- 本地开发时自动拉起 compose.yaml 里的 PostgreSQL -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-docker-compose</artifactId>
            <scope>runtime</scope>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-testcontainers</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>postgresql</artifactId>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 3: 写失败的测试（Repository 集成测试）**

`echoes-web/src/test/java/com/echoes/web/TestcontainersConfiguration.java`：

```java
package com.echoes.web;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 集成测试用的真实 PostgreSQL 容器。
 *
 * <p>@ServiceConnection 会自动把容器的 url/username/password 注入 Spring 的 DataSource，
 * 不需要写任何 @DynamicPropertySource。
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgresContainer() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:17-alpine"));
    }
}
```

`echoes-web/src/test/java/com/echoes/web/user/UserAccountRepositoryIT.java`：

```java
package com.echoes.web.user;

import com.echoes.web.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UserAccountRepositoryIT {

    @Autowired
    private UserAccountRepository userAccountRepository;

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

同时把 `EchoesOfTimeApplicationTests` 改为：

```java
package com.echoes.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EchoesOfTimeApplicationTests {

    @Test
    void contextLoads() {
        // Spring 容器能连上数据库并正常启动即通过
    }
}
```

- [ ] **Step 4: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-web test -Dtest=UserAccountRepositoryIT
```

Expected: 编译失败，找不到 `UserAccount` / `UserRole` / `UserAccountRepository`。

- [ ] **Step 5: 写 BaseEntity**

`echoes-common/src/main/java/com/echoes/common/jpa/BaseEntity.java`：

```java
package com.echoes.common.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * 所有实体的基类：自增主键 + 创建/更新时间。
 *
 * <p>时间统一用 {@link Instant}（UTC 时刻），对应 PostgreSQL 的 {@code TIMESTAMPTZ}，
 * 避免时区歧义。展示层需要本地时间时再做转换。
 */
@Getter
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * 基于主键判等：未持久化（id 为 null）的实体一律视为互不相等。
     * hashCode 返回类级别的固定值，保证实体在保存前后放进 Set 里不会"丢失"。
     */
    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BaseEntity that)) {
            return false;
        }
        return id != null && id.equals(that.id);
    }

    @Override
    public final int hashCode() {
        return BaseEntity.class.hashCode();
    }
}
```

- [ ] **Step 6: 写 JPA 审计配置**

`echoes-common/src/main/java/com/echoes/common/jpa/JpaAuditingConfig.java`：

```java
package com.echoes.common.jpa;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/** 开启 JPA 审计，使 {@link BaseEntity} 的创建/更新时间自动填充。 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
```

- [ ] **Step 7: 写用户实体与仓储**

`echoes-web/src/main/java/com/echoes/web/user/UserRole.java`：

```java
package com.echoes.web.user;

/** 用户角色。系统只有管理员与普通成员两种角色（见 spec：管理员创建账号，无公开注册）。 */
public enum UserRole {

    /** 系统拥有者，可创建账号、维护系统。 */
    ADMIN,

    /** 家庭成员，只能使用自己的私人空间。 */
    USER
}
```

`echoes-web/src/main/java/com/echoes/web/user/UserAccount.java`：

```java
package com.echoes.web.user;

import com.echoes.common.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** 用户账号。 */
@Getter
@Setter
@Entity
@Table(name = "user_account")
public class UserAccount extends BaseEntity {

    /** 登录名，全局唯一。 */
    @Column(nullable = false, unique = true, length = 64)
    private String username;

    /** BCrypt 加密后的密码，任何情况下都不得明文存储或返回。 */
    @Column(nullable = false, length = 128)
    private String password;

    /** 展示用昵称。 */
    @Column(length = 64)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private UserRole role = UserRole.USER;

    /** 停用后无法登录，但数据保留。 */
    @Column(nullable = false)
    private boolean enabled = true;
}
```

`echoes-web/src/main/java/com/echoes/web/user/UserAccountRepository.java`：

```java
package com.echoes.web.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByUsername(String username);

    boolean existsByUsername(String username);
}
```

- [ ] **Step 8: 写 Flyway 迁移脚本**

`echoes-web/src/main/resources/db/migration/V1__init_user_account.sql`：

```sql
-- 用户账号表
CREATE TABLE user_account
(
    id         BIGSERIAL PRIMARY KEY,
    username   VARCHAR(64)  NOT NULL,
    password   VARCHAR(128) NOT NULL,
    nickname   VARCHAR(64),
    role       VARCHAR(32)  NOT NULL DEFAULT 'USER',
    enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_user_account_username UNIQUE (username)
);

COMMENT ON TABLE user_account IS '用户账号';
COMMENT ON COLUMN user_account.password IS 'BCrypt 加密后的密码';
COMMENT ON COLUMN user_account.role IS 'ADMIN=管理员, USER=家庭成员';
COMMENT ON COLUMN user_account.enabled IS '停用后无法登录';
```

- [ ] **Step 9: 补全 application.yml 的数据库配置**

`echoes-web/src/main/resources/application.yml` 改为：

```yaml
spring:
  application:
    name: echoes-of-time

  datasource:
    url: jdbc:postgresql://localhost:5432/echoes_of_time
    username: echoes
    password: echoes_dev_password
    driver-class-name: org.postgresql.Driver
    hikari:
      maximum-pool-size: 10
      minimum-idle: 2
      connection-timeout: 30000

  jpa:
    # 表结构由 Flyway 管理，Hibernate 只负责校验实体与表是否一致，绝不自动改表
    hibernate:
      ddl-auto: validate
    # 关闭 OSIV，避免在视图层不知不觉触发懒加载查询
    open-in-view: false
    properties:
      hibernate:
        format_sql: true
        jdbc:
          batch_size: 50

  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true

  jackson:
    default-property-inclusion: non_null

  # 相册系统要传原图与视频，放开默认 1MB 的上传限制
  servlet:
    multipart:
      max-file-size: 2GB
      max-request-size: 2GB

server:
  port: 8080
  servlet:
    encoding:
      charset: UTF-8
      force: true

management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      show-details: when-authorized

logging:
  level:
    com.echoes: DEBUG
```

> **排障提示**：若启动时 `ddl-auto: validate` 报时间戳类型不匹配，把它改成 `none`（Flyway 仍是唯一事实来源），并在 README 记一笔。

- [ ] **Step 10: 写 compose.yaml 与本地开发启动类**

`compose.yaml`（项目根目录）：

```yaml
services:
  postgres:
    image: postgres:17-alpine
    container_name: echoes-postgres
    environment:
      POSTGRES_DB: echoes_of_time
      POSTGRES_USER: echoes
      POSTGRES_PASSWORD: echoes_dev_password
    ports:
      - "5432:5432"
    volumes:
      - echoes-postgres-data:/var/lib/postgresql/data

volumes:
  echoes-postgres-data:
```

`echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication.java`：

```java
package com.echoes.web;

import org.springframework.boot.SpringApplication;

/** 本地开发入口：直接跑这个 main，会自动拉起一个临时 PostgreSQL 容器，无需手动准备数据库。 */
public class TestEchoesOfTimeApplication {

    public static void main(String[] args) {
        SpringApplication.from(EchoesOfTimeApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
```

- [ ] **Step 11: 运行测试确认通过**

确保 Docker Desktop 已启动，然后：

```powershell
.\mvnw.cmd clean test
```

Expected: `BUILD SUCCESS`；日志中能看到 Testcontainers 拉起 `postgres:17-alpine`，以及 Flyway `Successfully applied 1 migration`。

- [ ] **Step 12: 提交**

```powershell
git add .
git commit -m "feat: 接入 Spring Data JPA + Flyway + PostgreSQL，新增用户表与实体基类"
```

---

## Task 7: Spring Security 7 + JWT 认证基础设施

**Files:**
- Modify: `echoes-common/pom.xml`（新增 `spring-security-core`）
- Create: `echoes-common/src/main/java/com/echoes/common/constants/SecurityConstants.java`
- Modify: `echoes-common/src/main/java/com/echoes/common/exception/GlobalExceptionHandler.java`（新增认证/授权异常处理）
- Modify: `echoes-web/pom.xml`（新增 security 与 oauth2-resource-server starter、spring-security-test）
- Create: `echoes-web/src/main/java/com/echoes/web/config/JwtProperties.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/JwtConfig.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/SecurityConfig.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/WebConfig.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/SecurityUser.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/DbUserDetailsService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/JwtTokenService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/SecurityUtils.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/SecurityResponseWriter.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/RestAuthenticationEntryPoint.java`
- Create: `echoes-web/src/main/java/com/echoes/web/security/RestAccessDeniedHandler.java`
- Modify: `echoes-web/src/main/resources/application.yml`（新增 `echoes.security.jwt.*`）
- Test: `echoes-web/src/test/java/com/echoes/web/security/JwtTokenServiceIT.java`

**Interfaces:**
- Consumes: Task 6 的 `UserAccount` / `UserAccountRepository`，Task 3 的 `ApiResponse`，Task 2 的 `CommonErrorCode`
- Produces:
  - `SecurityConstants`：`TOKEN_TYPE = "Bearer"`、`ROLE_CLAIM = "roles"`、`ROLE_PREFIX = "ROLE_"`、`LOGIN_PATH = "/api/auth/login"`、`String[] PUBLIC_PATHS`
  - `SecurityUser`（implements `UserDetails`）：`record SecurityUser(Long id, String username, String password, String nickname, UserRole role, boolean enabled)`，静态方法 `SecurityUser.from(UserAccount)`
  - `JwtTokenService.issueToken(UserDetails user)` → `String`
  - `SecurityUtils.currentUsername()` → `Optional<String>`
  - `JwtProperties`：`record JwtProperties(String secret, String issuer, Duration accessTokenTtl)`
  - Bean：`PasswordEncoder`（BCrypt）、`AuthenticationManager`、`JwtEncoder`、`JwtDecoder`、`SecurityFilterChain`

**设计说明**：Token 校验完全交给 Spring Security 的 `oauth2ResourceServer().jwt()`——**不写 JwtUtil，不写 OncePerRequestFilter**。签发用 `JwtEncoder`，校验用 `JwtDecoder`，两者共用一个 HMAC `SecretKey`。

- [ ] **Step 1: 加依赖**

`echoes-common/pom.xml` 追加（供 `GlobalExceptionHandler` 引用安全异常类型）：

```xml
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-core</artifactId>
        </dependency>
```

`echoes-web/pom.xml` 追加：

```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-test</artifactId>
            <scope>test</scope>
        </dependency>
```

- [ ] **Step 2: 写失败的测试**

`echoes-web/src/test/java/com/echoes/web/security/JwtTokenServiceIT.java`：

```java
package com.echoes.web.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.TestcontainersConfiguration;
import com.echoes.web.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JwtTokenServiceIT {

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void 签发的token应能被解码且携带用户名与角色() {
        SecurityUser user = new SecurityUser(1L, "echoes_user", "irrelevant", "小回声", UserRole.ADMIN, true);

        String token = jwtTokenService.issueToken(user);
        Jwt decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("echoes_user");
        assertThat(decoded.getClaimAsString(SecurityConstants.ROLE_CLAIM)).isEqualTo("ROLE_ADMIN");
        assertThat(decoded.getIssuer().toString()).isEqualTo("echoes-of-time");
        assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-web test -Dtest=JwtTokenServiceIT
```

Expected: 编译失败，找不到 `JwtTokenService` / `SecurityUser` / `SecurityConstants`。

- [ ] **Step 4: 写 SecurityConstants**

`echoes-common/src/main/java/com/echoes/common/constants/SecurityConstants.java`：

```java
package com.echoes.common.constants;

/** 认证与授权相关常量。 */
public final class SecurityConstants {

    private SecurityConstants() {
    }

    /** 登录接口路径。 */
    public static final String LOGIN_PATH = "/api/auth/login";

    /** 响应给客户端的 token 类型，客户端需按 {@code Authorization: Bearer <token>} 携带。 */
    public static final String TOKEN_TYPE = "Bearer";

    /** JWT 中存放角色的 claim 名。 */
    public static final String ROLE_CLAIM = "roles";

    /** Spring Security 角色前缀。 */
    public static final String ROLE_PREFIX = "ROLE_";

    /** 无需登录即可访问的路径。新增公开接口时改这里，不要去动 SecurityConfig。 */
    public static final String[] PUBLIC_PATHS = {
            LOGIN_PATH,
            "/actuator/health/**"
    };
}
```

- [ ] **Step 5: 写 JwtProperties 与 JwtConfig**

`echoes-web/src/main/java/com/echoes/web/config/JwtProperties.java`：

```java
package com.echoes.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * JWT 配置。
 *
 * @param secret         HMAC-SHA256 签名密钥，**至少 32 字节**，生产环境务必用环境变量注入
 * @param issuer         签发者标识
 * @param accessTokenTtl token 有效期
 */
@ConfigurationProperties(prefix = "echoes.security.jwt")
public record JwtProperties(String secret, String issuer, Duration accessTokenTtl) {
}
```

`echoes-web/src/main/java/com/echoes/web/config/JwtConfig.java`：

```java
package com.echoes.web.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.util.Assert;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/** JWT 的签发与校验组件。签发和校验共用同一把对称密钥。 */
@Configuration
public class JwtConfig {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;

    @Bean
    SecretKey jwtSecretKey(JwtProperties jwtProperties) {
        byte[] keyBytes = jwtProperties.secret().getBytes(StandardCharsets.UTF_8);
        Assert.isTrue(keyBytes.length >= MIN_SECRET_BYTES,
                "echoes.security.jwt.secret 至少需要 " + MIN_SECRET_BYTES + " 字节（HS256 要求）");
        return new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return NimbusJwtEncoder.withSecretKey(jwtSecretKey).build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
        return NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }
}
```

> 若 `NimbusJwtEncoder.withSecretKey(...).build()` 编译或运行时提示需要显式算法，追加 `.jwsAlgorithm(MacAlgorithm.HS256)`。

- [ ] **Step 6: 写 SecurityUser 与 DbUserDetailsService**

`echoes-web/src/main/java/com/echoes/web/security/SecurityUser.java`：

```java
package com.echoes.web.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.user.UserAccount;
import com.echoes.web.user.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/** Spring Security 用的用户视图。额外带上 id 与 nickname，方便登录后直接组装用户信息。 */
public record SecurityUser(Long id, String username, String password, String nickname, UserRole role, boolean enabled)
        implements UserDetails {

    public static SecurityUser from(UserAccount account) {
        return new SecurityUser(account.getId(), account.getUsername(), account.getPassword(),
                account.getNickname(), account.getRole(), account.isEnabled());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + role.name()));
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
```

`echoes-web/src/main/java/com/echoes/web/security/DbUserDetailsService.java`：

```java
package com.echoes.web.security;

import com.echoes.web.user.UserAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DbUserDetailsService implements UserDetailsService {

    private final UserAccountRepository userAccountRepository;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        return userAccountRepository.findByUsername(username)
                .map(SecurityUser::from)
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在: " + username));
    }
}
```

- [ ] **Step 7: 写 JwtTokenService 与 SecurityUtils**

`echoes-web/src/main/java/com/echoes/web/security/JwtTokenService.java`：

```java
package com.echoes.web.security;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.config.JwtProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.stream.Collectors;

/** 签发访问令牌。校验由 Spring Security 的资源服务器自动完成，这里只管发。 */
@Service
@RequiredArgsConstructor
public class JwtTokenService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;

    public String issueToken(UserDetails user) {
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
                .build();

        return jwtEncoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }
}
```

`echoes-web/src/main/java/com/echoes/web/security/SecurityUtils.java`：

```java
package com.echoes.web.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** 从安全上下文里取当前登录用户。 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<String> currentUsername() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(Authentication::isAuthenticated)
                .map(Authentication::getName);
    }
}
```

- [ ] **Step 8: 写未登录/无权限的统一 JSON 响应**

`echoes-web/src/main/java/com/echoes/web/security/SecurityResponseWriter.java`：

```java
package com.echoes.web.security;

import com.echoes.common.error.ErrorCode;
import com.echoes.common.result.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 在 Spring Security 过滤器链中（还没进 DispatcherServlet）直接写出统一响应体。 */
final class SecurityResponseWriter {

    private SecurityResponseWriter() {
    }

    static void write(HttpServletResponse response, ErrorCode errorCode, JsonMapper jsonMapper) throws IOException {
        response.setStatus(errorCode.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(jsonMapper.writeValueAsString(ApiResponse.fail(errorCode)));
    }
}
```

`echoes-web/src/main/java/com/echoes/web/security/RestAuthenticationEntryPoint.java`：

```java
package com.echoes.web.security;

import com.echoes.common.error.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/** 未携带 token 或 token 无效/过期时返回 401 统一响应体，而不是 Spring 默认的空响应。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final JsonMapper jsonMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        log.debug("未认证访问 {} {}: {}", request.getMethod(), request.getRequestURI(), authException.getMessage());
        SecurityResponseWriter.write(response, CommonErrorCode.UNAUTHORIZED, jsonMapper);
    }
}
```

`echoes-web/src/main/java/com/echoes/web/security/RestAccessDeniedHandler.java`：

```java
package com.echoes.web.security;

import com.echoes.common.error.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/** 已登录但权限不足时返回 403 统一响应体。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        log.debug("越权访问 {} {}: {}", request.getMethod(), request.getRequestURI(),
                accessDeniedException.getMessage());
        SecurityResponseWriter.write(response, CommonErrorCode.FORBIDDEN, jsonMapper);
    }
}
```

- [ ] **Step 9: 写 SecurityConfig 与 WebConfig**

`echoes-web/src/main/java/com/echoes/web/config/SecurityConfig.java`：

```java
package com.echoes.web.config;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.web.security.RestAccessDeniedHandler;
import com.echoes.web.security.RestAuthenticationEntryPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 安全配置。
 *
 * <p>无状态 JWT 方案：不用 session、不用 CSRF、不用表单登录。
 * token 的解析与校验由 oauth2ResourceServer 完成，本工程不存在手写的 JWT 过滤器。
 *
 * <p>新增公开接口请改 {@link SecurityConstants#PUBLIC_PATHS}；
 * 接口级权限请直接在方法上用 {@code @PreAuthorize("hasRole('ADMIN')")}（已开启方法级安全）。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(SecurityConstants.PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    /** 把 JWT 里的 roles claim（形如 "ROLE_ADMIN"）转成 Spring Security 权限，不再加 SCOPE_ 前缀。 */
    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName(SecurityConstants.ROLE_CLAIM);
        authoritiesConverter.setAuthorityPrefix("");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 登录接口用它校验用户名密码。Spring Security 7 只保留了带 UserDetailsService 的构造器。 */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }
}
```

`echoes-web/src/main/java/com/echoes/web/config/WebConfig.java`：

```java
package com.echoes.web.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/** Web 层通用配置。 */
@Configuration
public class WebConfig {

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

- [ ] **Step 10: 给 GlobalExceptionHandler 补安全异常处理**

在 `GlobalExceptionHandler` 的 `handleDataIntegrityViolation` 之后插入：

```java
    /** 方法级安全（@PreAuthorize）拒绝访问。过滤器链上的拒绝由 RestAccessDeniedHandler 处理。 */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("越权访问: {}", ex.getMessage());
        return build(CommonErrorCode.FORBIDDEN, CommonErrorCode.FORBIDDEN.getMessage());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException ex) {
        log.warn("认证失败: {}", ex.getMessage());
        return build(CommonErrorCode.UNAUTHORIZED, CommonErrorCode.UNAUTHORIZED.getMessage());
    }
```

新增 import：

```java
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
```

- [ ] **Step 11: 补 application.yml 的 JWT 配置**

在 `application.yml` 末尾追加（与 `spring:` 同级）：

```yaml
# ===== 本项目自定义配置（以下均为 mock 值，生产环境用环境变量覆盖）=====
echoes:
  security:
    jwt:
      # 至少 32 字节；生产环境务必通过 ECHOES_JWT_SECRET 注入随机密钥
      secret: ${ECHOES_JWT_SECRET:echoes-of-time-mock-jwt-secret-key-change-me}
      issuer: echoes-of-time
      # spec 要求"一次登录长期有效"，默认 30 天
      access-token-ttl: 30d
```

- [ ] **Step 12: 运行测试确认通过**

```powershell
.\mvnw.cmd clean test
```

Expected: `BUILD SUCCESS`，`JwtTokenServiceIT` 通过。

- [ ] **Step 13: 提交**

```powershell
git add .
git commit -m "feat: 接入 Spring Security 7 与 JWT 认证基础设施"
```

---

## Task 8: 登录闭环与当前用户接口

**Files:**
- Create: `echoes-web/src/main/java/com/echoes/web/auth/AuthErrorCode.java`
- Create: `echoes-web/src/main/java/com/echoes/web/auth/dto/LoginRequest.java`
- Create: `echoes-web/src/main/java/com/echoes/web/auth/dto/LoginResponse.java`
- Create: `echoes-web/src/main/java/com/echoes/web/auth/AuthService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/auth/AuthController.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserErrorCode.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/dto/UserProfile.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserService.java`
- Create: `echoes-web/src/main/java/com/echoes/web/user/UserController.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/AdminProperties.java`
- Create: `echoes-web/src/main/java/com/echoes/web/config/AdminAccountInitializer.java`
- Modify: `echoes-web/src/main/resources/application.yml`（新增 `echoes.admin.*`）
- Test: `echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java`

**Interfaces:**
- Consumes: Task 7 的 `AuthenticationManager` / `JwtTokenService` / `SecurityUser` / `PasswordEncoder`，Task 6 的 `UserAccountRepository`，Task 5 的 `@Username`，Task 3 的 `ApiResponse`
- Produces:
  - `POST /api/auth/login` — 请求 `{"username","password"}`，成功返回 `ApiResponse<LoginResponse>`
  - `GET /api/users/me` — 需携带 `Authorization: Bearer <token>`，返回 `ApiResponse<UserProfile>`
  - `UserProfile`：`record UserProfile(Long id, String username, String nickname, String role)`，静态方法 `UserProfile.from(UserAccount)`
  - `AuthErrorCode`：`BAD_CREDENTIALS("AUTH_1001", 401)`、`ACCOUNT_DISABLED("AUTH_1002", 403)`
  - `UserErrorCode`：`USER_NOT_FOUND("USER_2001", 404)`、`USERNAME_ALREADY_EXISTS("USER_2002", 409)`
  - 首次启动自动创建管理员账号

- [ ] **Step 1: 写失败的端到端测试**

`echoes-web/src/test/java/com/echoes/web/auth/AuthControllerIT.java`：

```java
package com.echoes.web.auth;

import com.echoes.web.TestcontainersConfiguration;
import com.echoes.web.user.UserAccount;
import com.echoes.web.user.UserAccountRepository;
import com.echoes.web.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userAccountRepository.deleteAll();
        UserAccount account = new UserAccount();
        account.setUsername("family_mom");
        account.setPassword(passwordEncoder.encode("secret123"));
        account.setNickname("妈妈");
        account.setRole(UserRole.USER);
        userAccountRepository.save(account);
    }

    @Test
    void 用正确的账号密码登录应返回token与用户信息() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.user.username").value("family_mom"))
                .andExpect(jsonPath("$.data.user.nickname").value("妈妈"))
                .andExpect(jsonPath("$.data.user.role").value("USER"));
    }

    @Test
    void 密码错误应返回401与业务错误码() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"wrong_password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AUTH_1001"));
    }

    @Test
    void 用户名格式非法应在进入业务前被校验拦下() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ab","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_0400"))
                .andExpect(jsonPath("$.data.username").isNotEmpty());
    }

    @Test
    void 不带token访问受保护接口应返回401统一响应体() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_0401"));
    }

    @Test
    void 带上登录拿到的token应能访问当前用户接口() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"family_mom","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        String token = com.jayway.jsonpath.JsonPath.read(
                loginResult.getResponse().getContentAsString(), "$.data.accessToken");

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("family_mom"))
                .andExpect(jsonPath("$.data.role").value("USER"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```powershell
.\mvnw.cmd -pl echoes-web test -Dtest=AuthControllerIT
```

Expected: 编译失败，找不到相关类。

- [ ] **Step 3: 写错误码**

`echoes-web/src/main/java/com/echoes/web/auth/AuthErrorCode.java`：

```java
package com.echoes.web.auth;

import com.echoes.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** 认证模块错误码。这是"业务模块自定义错误码"的范例：只需实现 ErrorCode，无需改动公共代码。 */
@Getter
@RequiredArgsConstructor
public enum AuthErrorCode implements ErrorCode {

    BAD_CREDENTIALS("AUTH_1001", "用户名或密码不正确", HttpStatus.UNAUTHORIZED),
    ACCOUNT_DISABLED("AUTH_1002", "账号已被停用，请联系管理员", HttpStatus.FORBIDDEN);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;
}
```

`echoes-web/src/main/java/com/echoes/web/user/UserErrorCode.java`：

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

- [ ] **Step 4: 写 DTO**

`echoes-web/src/main/java/com/echoes/web/user/dto/UserProfile.java`：

```java
package com.echoes.web.user.dto;

import com.echoes.web.user.UserAccount;

/** 对外暴露的用户信息，绝不包含密码。 */
public record UserProfile(Long id, String username, String nickname, String role) {

    public static UserProfile from(UserAccount account) {
        return new UserProfile(account.getId(), account.getUsername(), account.getNickname(),
                account.getRole().name());
    }
}
```

`echoes-web/src/main/java/com/echoes/web/auth/dto/LoginRequest.java`：

```java
package com.echoes.web.auth.dto;

import com.echoes.common.validation.Username;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(

        @NotBlank(message = "用户名不能为空")
        @Username
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需在 6-64 位之间")
        String password) {
}
```

`echoes-web/src/main/java/com/echoes/web/auth/dto/LoginResponse.java`：

```java
package com.echoes.web.auth.dto;

import com.echoes.web.user.dto.UserProfile;

/**
 * @param accessToken 访问令牌
 * @param tokenType   固定为 Bearer，客户端按 {@code Authorization: Bearer <token>} 携带
 * @param expiresIn   有效期（秒）
 * @param user        当前用户信息，省去客户端登录后再查一次
 */
public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserProfile user) {
}
```

- [ ] **Step 5: 写 AuthService 与 AuthController**

`echoes-web/src/main/java/com/echoes/web/auth/AuthService.java`：

```java
package com.echoes.web.auth;

import com.echoes.common.constants.SecurityConstants;
import com.echoes.common.exception.BusinessException;
import com.echoes.web.auth.dto.LoginRequest;
import com.echoes.web.auth.dto.LoginResponse;
import com.echoes.web.config.JwtProperties;
import com.echoes.web.security.JwtTokenService;
import com.echoes.web.security.SecurityUser;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;
    private final JwtProperties jwtProperties;

    public LoginResponse login(LoginRequest request) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (DisabledException ex) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_DISABLED);
        } catch (AuthenticationException ex) {
            // 统一返回"用户名或密码不正确"，不区分用户不存在与密码错误，避免账号枚举
            throw new BusinessException(AuthErrorCode.BAD_CREDENTIALS);
        }

        SecurityUser user = (SecurityUser) authentication.getPrincipal();
        return new LoginResponse(
                jwtTokenService.issueToken(user),
                SecurityConstants.TOKEN_TYPE,
                jwtProperties.accessTokenTtl().toSeconds(),
                new UserProfile(user.id(), user.username(), user.nickname(), user.role().name()));
    }
}
```

`echoes-web/src/main/java/com/echoes/web/auth/AuthController.java`：

```java
package com.echoes.web.auth;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.auth.dto.LoginRequest;
import com.echoes.web.auth.dto.LoginResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }
}
```

- [ ] **Step 6: 写 UserService 与 UserController**

`echoes-web/src/main/java/com/echoes/web/user/UserService.java`：

```java
package com.echoes.web.user;

import com.echoes.common.exception.BusinessException;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserAccountRepository userAccountRepository;

    @Transactional(readOnly = true)
    public UserProfile getProfileByUsername(String username) {
        return userAccountRepository.findByUsername(username)
                .map(UserProfile::from)
                .orElseThrow(() -> new BusinessException(UserErrorCode.USER_NOT_FOUND));
    }
}
```

`echoes-web/src/main/java/com/echoes/web/user/UserController.java`：

```java
package com.echoes.web.user;

import com.echoes.common.result.ApiResponse;
import com.echoes.web.user.dto.UserProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /** 当前登录用户信息。资源服务器模式下 principal 是解码后的 Jwt，subject 即用户名。 */
    @GetMapping("/me")
    public ApiResponse<UserProfile> currentUser(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(userService.getProfileByUsername(jwt.getSubject()));
    }
}
```

- [ ] **Step 7: 写管理员账号初始化**

`echoes-web/src/main/java/com/echoes/web/config/AdminProperties.java`：

```java
package com.echoes.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 初始管理员账号配置。
 *
 * <p>spec 规定"管理员创建账号、无公开注册"，所以系统里必须先有一个管理员。
 *
 * @param initEnabled 是否在启动时确保管理员存在
 * @param username    管理员用户名
 * @param password    管理员初始密码，首次登录后请尽快修改
 */
@ConfigurationProperties(prefix = "echoes.admin")
public record AdminProperties(boolean initEnabled, String username, String password) {
}
```

`echoes-web/src/main/java/com/echoes/web/config/AdminAccountInitializer.java`：

```java
package com.echoes.web.config;

import com.echoes.web.user.UserAccount;
import com.echoes.web.user.UserAccountRepository;
import com.echoes.web.user.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 启动时确保存在一个管理员账号，避免全新部署后无人能登录。已存在则跳过。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "echoes.admin", name = "init-enabled", havingValue = "true")
public class AdminAccountInitializer implements ApplicationRunner {

    private final AdminProperties adminProperties;
    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userAccountRepository.existsByUsername(adminProperties.username())) {
            log.info("管理员账号 [{}] 已存在，跳过初始化", adminProperties.username());
            return;
        }

        UserAccount admin = new UserAccount();
        admin.setUsername(adminProperties.username());
        admin.setPassword(passwordEncoder.encode(adminProperties.password()));
        admin.setNickname("管理员");
        admin.setRole(UserRole.ADMIN);
        userAccountRepository.save(admin);

        log.warn("已创建初始管理员账号 [{}]，请尽快修改初始密码", adminProperties.username());
    }
}
```

在 `application.yml` 的 `echoes:` 下追加：

```yaml
  admin:
    init-enabled: true
    username: admin
    password: ${ECHOES_ADMIN_PASSWORD:admin123456}
```

- [ ] **Step 8: 运行测试确认通过**

```powershell
.\mvnw.cmd clean test
```

Expected: `BUILD SUCCESS`，`AuthControllerIT` 5 个用例全绿。

> 若 `AuthControllerIT` 的 `userAccountRepository.deleteAll()` 与 `AdminAccountInitializer` 冲突，在测试类上加 `@TestPropertySource(properties = "echoes.admin.init-enabled=false")`。

- [ ] **Step 9: 提交**

```powershell
git add .
git commit -m "feat: 打通登录闭环（登录签发 token、当前用户接口、管理员初始化）"
```

---

## Task 9: 多环境配置、README 与端到端验收

**Files:**
- Create: `echoes-web/src/main/resources/application-dev.yml`
- Create: `echoes-web/src/main/resources/application-prod.yml`
- Modify: `echoes-web/src/main/resources/application.yml`（指定默认 profile）
- Create: `README.md`

**Interfaces:**
- Consumes: 前面所有 Task
- Produces: 可交付的工程骨架

- [ ] **Step 1: 在 application.yml 中指定默认 profile**

在 `spring:` 下追加：

```yaml
  profiles:
    active: ${SPRING_PROFILES_ACTIVE:dev}
```

- [ ] **Step 2: 写 dev 配置**

`echoes-web/src/main/resources/application-dev.yml`：

```yaml
# 本地开发环境。数据库连接沿用 application.yml 中指向 compose.yaml 的 mock 值。
spring:
  jpa:
    show-sql: true

logging:
  level:
    com.echoes: DEBUG
    org.hibernate.SQL: DEBUG
    org.springframework.security: DEBUG
```

- [ ] **Step 3: 写 prod 配置**

`echoes-web/src/main/resources/application-prod.yml`：

```yaml
# 生产环境。所有敏感值必须由环境变量注入，配置文件中不留任何真实凭据。
spring:
  datasource:
    url: ${ECHOES_DB_URL}
    username: ${ECHOES_DB_USERNAME}
    password: ${ECHOES_DB_PASSWORD}
  jpa:
    show-sql: false
  docker:
    compose:
      enabled: false

echoes:
  admin:
    # 生产环境首次部署时临时置为 true 创建管理员，创建完请改回 false
    init-enabled: false

logging:
  level:
    root: INFO
    com.echoes: INFO
  file:
    name: logs/echoes-of-time.log
```

- [ ] **Step 4: 写 README**

`README.md`：

````markdown
# Echoes of Time

自建私人相册系统后端。产品需求见 `spec/`。

## 技术栈

Spring Boot 4.1.0 · Java 21 · Maven 多模块 · Spring Data JPA + Flyway · PostgreSQL 17 · Spring Security 7（JWT）

## 模块

| 模块 | 职责 |
|------|------|
| `echoes-common` | 与业务无关的公共组件：统一响应体、错误码契约、业务异常、全局异常拦截、参数校验基建、JPA 实体基类、常量 |
| `echoes-web` | 应用入口、配置、安全、业务代码（按 feature 分包） |

## 本地启动

**方式一（推荐，需要 Docker）**：直接运行 `echoes-web/src/test/java/com/echoes/web/TestEchoesOfTimeApplication`，会自动拉起临时 PostgreSQL。

**方式二**：先起数据库，再起应用。

```bash
docker compose up -d
./mvnw -pl echoes-web spring-boot:run
```

默认端口 `8080`，初始管理员账号 `admin` / `admin123456`（首次启动自动创建，请尽快修改）。

## 跑测试

```bash
./mvnw clean test
```

集成测试（`*IT`）使用 Testcontainers，需要本机 Docker 可用。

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

## 写新业务时的约定

1. **新建 feature 包**：`com.echoes.web.<feature>`，Controller / Service / Repository / Entity / DTO / ErrorCode 放在一起。
2. **错误处理**：抛 `BusinessException(YourErrorCode.XXX)`，不要手写 `ResponseEntity` 返回错误，不要在 Controller 里 try-catch。
3. **错误码**：在自己的 feature 里定义枚举实现 `ErrorCode`，编码用 `模块前缀_四位数字`。
4. **参数校验**：DTO 上加 Jakarta Validation 注解，Controller 上加 `@Valid`；复杂规则写自定义注解（参考 `@Username`）；新增/修改规则不同时用 `ValidationGroups`。
5. **返回值**：Controller 直接返回 `ApiResponse.ok(data)`，分页返回 `PageResult.of(page)`。
6. **实体**：继承 `BaseEntity`，主键与审计时间自动具备。
7. **改表结构**：新增 `db/migration/V{n}__xxx.sql`，**不要**改已提交的迁移脚本，也不要开 `ddl-auto: update`。
8. **公开接口**：把路径加进 `SecurityConstants.PUBLIC_PATHS`，不要改 `SecurityConfig`。
9. **接口权限**：方法上加 `@PreAuthorize("hasRole('ADMIN')")`。
10. **常量**：放 `com.echoes.common.constants` 下对应的类，不要在业务代码里写魔法值。

## 配置

生产部署需注入的环境变量：

| 变量 | 说明 |
|------|------|
| `SPRING_PROFILES_ACTIVE` | 设为 `prod` |
| `ECHOES_DB_URL` / `ECHOES_DB_USERNAME` / `ECHOES_DB_PASSWORD` | 数据库连接 |
| `ECHOES_JWT_SECRET` | JWT 签名密钥，**至少 32 字节随机串** |
| `ECHOES_ADMIN_PASSWORD` | 初始管理员密码（仅首次部署需要） |
````

- [ ] **Step 5: 全量构建**

```powershell
.\mvnw.cmd clean verify
```

Expected: `BUILD SUCCESS`，三个模块全部通过。

- [ ] **Step 6: 端到端手工验收**

启动数据库与应用：

```powershell
docker compose up -d
.\mvnw.cmd -pl echoes-web spring-boot:run
```

另开一个终端依次验证：

```powershell
# 1. 健康检查（公开）
curl.exe http://localhost:8080/actuator/health

# 2. 未登录访问受保护接口 → 401 + 统一响应体
curl.exe -i http://localhost:8080/api/users/me

# 3. 参数校验 → 400 + 字段级错误
curl.exe -i -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d "{\"username\":\"ab\",\"password\":\"123\"}"

# 4. 密码错误 → 401 + AUTH_1001
curl.exe -i -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d "{\"username\":\"admin\",\"password\":\"wrongpass\"}"

# 5. 正确登录 → 拿到 token
curl.exe -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d "{\"username\":\"admin\",\"password\":\"admin123456\"}"

# 6. 带 token 访问 → 200 + 用户信息（把 <TOKEN> 换成上一步返回的 accessToken）
curl.exe -i http://localhost:8080/api/users/me -H "Authorization: Bearer <TOKEN>"

# 7. 不存在的接口 → 404 + COMMON_0404
curl.exe -i http://localhost:8080/api/not-exists -H "Authorization: Bearer <TOKEN>"

# 8. 方法不支持 → 405 + COMMON_0405
curl.exe -i -X DELETE http://localhost:8080/api/users/me -H "Authorization: Bearer <TOKEN>"
```

逐条核对：每一条返回体都是 `{success, code, message, data}` 结构，且 HTTP 状态码与 `code` 语义一致。

- [ ] **Step 7: 提交**

```powershell
git add .
git commit -m "chore: 补齐多环境配置与 README，完成工程初始化"
```

---

## 完工验收清单

对照用户 12 条要求逐项核对：

| # | 要求 | 落点 |
|---|------|------|
| 1 | 只指导搭初始化工程 | 全部 9 个 Task 都不含相册业务；user/auth 是安全基础设施的必要最小闭环 |
| 2 | 最新版 Spring Boot | `spring-boot-starter-parent:4.1.0`（Task 1） |
| 3 | common + web 两个 module | Task 1 |
| 4 | 工程化的业务 exception 和 error | `ErrorCode` 接口 + `CommonErrorCode` + `BusinessException`（Task 2）；`AuthErrorCode` / `UserErrorCode` 演示业务模块自定义（Task 8） |
| 5 | constants 目录 | `common/constants/ApiConstants`（Task 3）、`SecurityConstants`（Task 7） |
| 6 | 工程化的全局 exception 拦截 | `GlobalExceptionHandler`（Task 4/5/7 三次增量）+ 过滤器链层的 `RestAuthenticationEntryPoint` / `RestAccessDeniedHandler`（Task 7） |
| 7 | 工程化的 validate 校验 | Task 5：校验分组、自定义注解范例、三类校验异常统一转字段级错误响应 |
| 8 | Spring Data JPA | Task 6：`BaseEntity` + 审计 + Flyway + Repository |
| 9 | Spring Security 身份认证 | Task 7/8：Security 7 + 官方 JWT 资源服务器，无手写 Filter |
| 10 | 配好 application.yml（mock 值） | Task 6/7/8/9：数据源、JPA、Flyway、上传大小、JWT、管理员、dev/prod 三份配置 |
| 11 | 工程化、简洁易懂、不复杂 | 每个类单一职责；record 表达不可变数据；无自造框架、无手写 JWT 工具类、无反射魔法 |
| 12 | 除业务代码外一切就绪 | README「写新业务时的约定」10 条即上手清单 |

## 已知风险与排障

| 现象 | 原因与处理 |
|------|-----------|
| `mvn -v` 显示的 Java 不是 21 | 设置 `JAVA_HOME`（Task 0 Step 3），新开终端 |
| 启动报 `Schema-validation: wrong column type` | `ddl-auto: validate` 与 Flyway 定义的时间戳类型不匹配，改为 `none` |
| 测试报 `Could not find a valid Docker environment` | 启动 Docker Desktop；或按 Task 0 Step 5 的降级方案改用本地 PostgreSQL |
| `NimbusJwtEncoder.withSecretKey(...).build()` 报缺少算法 | 追加 `.jwsAlgorithm(MacAlgorithm.HS256)` |
| 注入 `ObjectMapper` 拿到的不是自动配置的那个 | Spring Boot 4 自动配置的是 `tools.jackson.databind.json.JsonMapper`，改注入它 |
| `AuthControllerIT` 因管理员初始化数据干扰失败 | 测试类加 `@TestPropertySource(properties = "echoes.admin.init-enabled=false")` |
