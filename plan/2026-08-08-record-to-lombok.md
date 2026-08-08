# 全工程去除 record，统一改用 Lombok Implementation Plan

## Context

工程目前有 **25 个 `record`**，分布在 `echoes-common`（2 个）、`echoes-web` 主源码（21 个）与测试（2 个）。这是工程初始化时定下的风格（旧 plan「优先用 `record` 表达不可变数据」），但它与实体类用 Lombok `@Getter/@Setter` 的写法长期并存，导致**同一个工程里有两套访问器风格**：实体是 `account.getUsername()`，record 是 `user.username()`。

用户要求：**项目中一律不能用 `record`，统一用 Lombok**。

**已确认的选择**（用户拍板）：
1. **访问器统一为标准 JavaBean `getXxx()`** —— 与现有实体一致，全工程一种风格。约 110 处调用点要改。
2. **全部用 `@Data` + `@NoArgsConstructor` + `@AllArgsConstructor`** —— 一套注解走到底，不按「入参/出参/值对象」分类讨论。

> 用户已被告知 `@Data` 会让 `StagedContent`、`MediaCursor`、`MediaMetadata` 这类本该不可变的值对象变成带 setter 的可变对象，并在知情后选择了统一性优先。按此执行。

**目标**：纯写法重构，**零行为变更**。对外 JSON 字段名、HTTP 契约、数据库 schema 全部不变；157 个测试原样全绿。

---

## 统一改写模板

所有 25 个类套同一个模板，无例外：

```java
// 改前
public record StagedContent(String stagingKey, String sha256Hex, long size) {
}

// 改后
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StagedContent {

    private String stagingKey;
    private String sha256Hex;
    private long size;
}
```

要点：
- **`@Data` + 显式 `@NoArgsConstructor`/`@AllArgsConstructor` 是安全组合**：Lombok 在检测到显式构造器注解时不再生成 `@Data` 自带的那个，不会重复定义。全参构造器的**参数顺序与原 record 组件顺序一致**，所有 `new Xxx(a, b, c)` 调用点无需改动。
- **字段一律 `private`**，原 record 组件上的 javadoc（`@param` 形式）改写成字段注释。
- **校验注解从组件位置挪到字段上**，语义不变。`SyncCheckRequest` 的 `List<@Pattern(...) String> hashes` 是类型注解，挪到字段上照常生效。
- **静态工厂与实例方法原样保留**（`ApiResponse.ok/fail`、`PageResult.of`、`MediaCursor.encode/decode`、`MediaMetadata.EMPTY`、`SecurityUser.from`）。

### 访问器改名对照

| 原 | 改后 |
|----|------|
| `staged.sha256Hex()` | `staged.getSha256Hex()` |
| `resolved.kind()` | `resolved.getKind()` |
| `user.username()` | `user.getUsername()` |
| `response.success()` | `response.isSuccess()` ← **boolean 是 `isXxx()`** |
| `page.hasMore()` | `page.isHasMore()` |
| `result.deduplicated()` | `result.isDeduplicated()` |

boolean 字段共 6 个：`ApiResponse.success`、`MediaPage.hasMore`、`MediaUploadResult.deduplicated`、`MediaItemView.thumbnailReady`、`SecurityUser.enabled`、`AdminProperties.initEnabled`。

---

## 三类需要额外处理的类

其余 19 个套模板即可，这 6 个要单独看。

### 1. `SecurityUser`（implements UserDetails）

`@Data` 生成的 `getUsername()`/`getPassword()`/`isEnabled()` 正好实现 `UserDetails` 的三个方法，**原来手写的三个 `@Override` 全部删掉**；`getAuthorities()` 保留手写。

顺手修一个既有缺陷：`password` 字段加 `@ToString.Exclude`。原 record 自动生成的 `toString()` 会把 BCrypt 密码哈希打进日志，`@Data` 同样会——既然要改这个文件，一并堵上。

```java
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SecurityUser implements UserDetails {

    private Long id;
    private String username;
    @ToString.Exclude
    private String password;
    private String nickname;
    private UserRole role;
    private boolean enabled;

    public static SecurityUser from(UserAccount account) { /* 原样 */ }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() { /* 原样 */ }
}
```

### 2. 四个 `@ConfigurationProperties`

`JwtProperties`、`StorageProperties`、`MediaProperties`、`AdminProperties`。

改成 `@Data @NoArgsConstructor @AllArgsConstructor` 后，Boot 因为**存在无参构造器**会从「构造器绑定」切换为「JavaBean（setter）绑定」，setter 由 `@Data` 提供，绑定照常工作；`Duration`/`Path`/`ZoneId` 的类型转换走的是同一套 ConversionService，不受影响。

测试里的 `new StorageProperties(root)`、`new MediaProperties(512, 0.8f, ZoneId.of("Asia/Shanghai"))` 由 `@AllArgsConstructor` 继续支持。

⚠️ 这四个类必须在 `EchoesOfTimeApplicationIT`（会真正启动容器并绑定配置）里验证通过，光编译过不算数。

### 3. 三个嵌套 record

| 位置 | 改法 |
|------|------|
| `CapturedAtResolver.Resolved` | 改为 `public static` 嵌套类，套同一模板 |
| `MediaTypeResolver.ResolvedMediaType` | 同上 |
| `ExifMediaMetadataExtractor.TagRef` | 改为 `private static` 嵌套类 |

`MediaTypeResolver` 里 `BY_EXTENSION` 这张 `Map` 的构建用到 `new ResolvedMediaType(...)`，全参构造器保留后无需改动。

### 4. 两个测试内的 record

`UsernameValidatorTest.Form`、`ValidationExceptionHandlingTest.ProbeForm`。后者会被 Jackson 从 JSON 反序列化，改成 `@Data @NoArgsConstructor` 后走标准 JavaBean 反序列化，无需任何 Jackson 注解。

---

## 防止 record 卷土重来

工程已有 `ArchitectureTest`（ArchUnit）做分层门禁，在其中追加一条规则，让「新写 record」直接构建失败——否则这个约定三个月后必然被破坏：

```java
@Test
@DisplayName("全工程禁止使用 record，统一用 Lombok")
void 禁止使用record() {
    noClasses().that().resideInAPackage("com.echoes..")
            .should().beRecords()
            .because("本工程统一用 Lombok @Data 表达数据类，访问器一律 getXxx()")
            .check(classes);
}
```

⚠️ `beRecords()` 在 ArchUnit 1.4.1 应当可用；若签名不符，退回用 `JavaClass::isRecord` 自定义谓词。**注意现有 `ArchitectureTest` 的 `classes` 只导入了 `com.echoes.web`，这条规则要覆盖 `echoes-common` 需要单独 import 一次 `com.echoes`**——但 `echoes-common` 是另一个 Maven 模块，`echoes-web` 测试的 classpath 上有它的 jar，`ClassFileImporter` 能读到。若读不到，就退而只守 `com.echoes.web`，并在 README 里写明 `echoes-common` 靠约定。

---

## 涉及文件

**主源码 23 个 record**（改写）：
- `echoes-common`：`result/ApiResponse.java`、`result/PageResult.java`
- `application/**/dto/`：`LoginRequest`、`LoginResponse`、`CreateUserRequest`、`UserProfile`、`MediaContent`、`MediaItemView`、`MediaPage`、`MediaUploadResult`、`SyncCheckRequest`、`SyncCheckResponse`
- `application/user/AdminProperties.java`
- `domain/model/media/`：`MediaCursor`、`MediaMetadata`、`StagedContent`
- `domain/model/user/`：`AuthenticatedUser`、`IssuedAccessToken`
- `domain/service/`：`CapturedAtResolver`（嵌套）、`MediaTypeResolver`（嵌套）
- `infrastructure/`：`media/MediaProperties`、`media/ExifMediaMetadataExtractor`（嵌套）、`security/JwtProperties`、`security/SecurityUser`、`storage/StorageProperties`

**调用点**（改访问器，约 110 处）：全部 Service、Controller、以及测试。**不靠手工找——先改完类定义，让编译器把每一处报出来。**

**其它**：
- `echoes-web/src/test/java/com/echoes/web/ArchitectureTest.java`（加规则）
- `common/validation/ValidationGroups.java` 的 javadoc 示例里有 `record AlbumForm(`，改成 Lombok 写法
- `README.md`「写新业务时的约定」加一条：数据类一律 Lombok `@Data`，禁止 `record`，访问器 `getXxx()`
- `plan/2026-08-06-springboot-project-init.md` 里「优先用 record」那句话已过时，但它是**历史归档**，不改动；README 才是活的约定文档

---

## 执行顺序

1. **改 `echoes-common` 的 2 个类** → `mvnw -pl echoes-common test` 绿 → `install`
2. **改 `echoes-web` 主源码 21 个类**（含 3 个嵌套） → `mvnw -pl echoes-web compile`，按编译错误逐轮补全调用点改名
3. **改测试**（2 个测试内 record + 全部访问器调用点） → `mvnw -pl echoes-web test-compile`
4. **`mvnw clean verify` 全绿**
5. **加 ArchUnit 禁令规则** + 故意写一个 record 验证它真会红 + 回滚
6. **README 约定 + javadoc 示例** → 提交

第 2、3 步是一次机械改名，中途编译红是正常的；**只在第 4 步要求全绿**，不强行拆成多个绿色提交（改类定义与改调用点无法分离）。预计 2 次提交：一次改写（1-4 步），一次门禁与文档（5-6 步）。

---

## 验证

1. **测试全绿且数量不减**
   ```powershell
   .\mvnw.cmd clean verify
   ```
   期望 `BUILD SUCCESS`：echoes-common 26 单测、echoes-web 61 单测（加禁令规则后 62）、70 个 IT，失败与错误均为 0。

2. **JSON 契约零漂移 —— 这是本次最大的风险点**
   `record` 的组件名与 Lombok 的 `getXxx()`/`isXxx()` 在 Jackson 眼里应当产出**相同的 JSON 键**，但 boolean 的 `isHasMore()` → `hasMore` 这类推导必须实测而非推理。

   好消息是现有 IT 已经逐个断言了这些键，**它们就是回归网**：
   - `MediaQueryIT` 断言 `$.data.hasMore`、`$.data.items[0].thumbnailReady`、`$.data.nextCursor`
   - `MediaUploadIT` 断言 `$.data.deduplicated`、`$.data.item.*`
   - `AuthControllerIT` 断言 `$.success`、`$.data.accessToken`、`$.data.user.role`
   - `UserAdminIT` 断言 `$.data.username`、`$.data.nickname`、`$.data.role`

   只要这些 IT 通过，JSON 键就没变。**任何一个断言失败都说明契约漂移了，必须改代码而不是改断言。**

3. **配置绑定仍然有效**
   `EchoesOfTimeApplicationIT` 会真正启动应用上下文，四个 `@ConfigurationProperties` 绑定失败会直接让它挂。额外起一次服务确认：
   ```powershell
   .\mvnw.cmd -pl echoes-web spring-boot:run
   ```
   日志里应出现 `媒体存储根目录: ...`（`StorageProperties` 绑定成功）与管理员初始化相关日志（`AdminProperties` 绑定成功）；登录一次确认 `JwtProperties` 的 secret/ttl 生效。

4. **确认 record 已彻底清零**
   ```bash
   grep -rn "record [A-Z]" --include=*.java echoes-common/src echoes-web/src
   ```
   期望：无输出（javadoc 示例也已改写）。

5. **确认禁令门禁真的会拦人**
   临时在 `domain/model/media/` 下加一个 `public record Probe(String x) {}`，跑 `.\mvnw.cmd -pl echoes-web test`，**必须**因新规则失败；确认后删除。

---

## 风险与边界

- **最大风险是 JSON 键漂移**，尤其 6 个 boolean 字段。现有 IT 断言即回归网，见验证第 2 条。
- **`@ConfigurationProperties` 从构造器绑定切到 setter 绑定**是行为上唯一的实质变化，但对外无感知；由 `EchoesOfTimeApplicationIT` 兜底。
- **不可变性丢失**是用户知情后的选择，不在本次讨论范围内；`@Data` 的 setter 会让 `StagedContent` 等值对象可被修改，代码评审需自行约束。
- **本次不做**：不改任何 HTTP 路径 / JSON 字段名 / 错误码取值 / 数据库 schema / 分层结构；不新增 Flyway 脚本；不动 `plan/` 下的历史归档文档。
