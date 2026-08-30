# Echoes of Time · 安卓端迭代一 MVP 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标：** 用 Kotlin + Compose 交付安卓端私人相册闭环——登录 → 打开 App 自动补传照片/视频 → 网格浏览 → 大图左右滑动查看。

**架构：** 单 Gradle 模块，包结构镜像后端的 DDD 四层（`ui → application → domain ← infrastructure`），外加一个不套四层的横切基础包 `common`（对应后端 `echoes-common`）。依赖方向由 Konsist 架构测试守着，对应后端的 `ArchitectureTest`。所有对外部世界的访问（相册、磁盘、网络、存储）一律经由 `domain/port` 下的端口接口。

**技术栈：** Kotlin 2.0 · Jetpack Compose (Material 3) · Hilt · Retrofit + OkHttp + kotlinx.serialization · Room · WorkManager · Coil 3 · Media3 ExoPlayer · DataStore · Konsist（架构测试）· MockK + Turbine + MockWebServer + Robolectric（测试）

---

## Context

后端（`Echoes-of-Time`，Spring Boot 4.1）的迭代一 MVP 已完成，接口契约固定在仓库 `README.md` 的「接口约定」一节。现在缺的是客户端：没有 App，用户就无法完成 spec 里那条闭环，后端等于零价值。

本计划只覆盖 `spec/01-iteration-1-mvp.md` 的 In Scope 部分。spec 第 6 节「明确不做」的每一项（删除、多选、上传进度详情页、去重可见提示、照片信息、存储用量、共享相册、网页端）在本计划里**一个任务都没有**，实现时也不要顺手加。

产出物：一个装上就能用的安卓 App，能跑通 spec 第 7 节的全部 8 条验收标准。

---

## Global Constraints

以下约束来自 spec 与后端契约，**每个任务的要求都隐含包含本节**：

- **原图保真**：客户端**绝不**对原文件做任何压缩、转码、缩放、重新编码。上传的必须是 `MediaStore` 里的原始字节。
- **不用 multipart**：对象端点 `PUT /media/o/**` 只收裸字节。发 multipart 会被 `ObjectEndpointMultipartRejectionFilter` 直接拒掉。
- **签名 URL 不带 JWT**：`upload.url` / `originalUrl` / `thumbnailUrl` 自带鉴权，请求它们时**不要**附加 `Authorization` 头。
- **单次查缺哈希上限 500**（后端 `MediaConstants.SYNC_CHECK_MAX_HASHES`），超出必须分批。
- **响应体 `non_null`**：值为 null 的字段整个不出现（如 `thumbnailUrl`、`nextCursor`）。所有解析必须容忍字段缺失。
- **下载 URL 有效期 6 小时**（`echoes.storage.download-url-ttl`）：媒体列表**不落盘缓存**，进程重启后重新拉第一页。
- **上传 URL 有效期 15 分钟**（`upload-url-ttl`）：拿到票据后立刻传，不要排队攒着。
- **服务端缩略图只对 `jpg/jpeg/png/gif/bmp/webp` 生效**（`LocalMediaStorage.TRANSFORMABLE_EXTENSIONS`）。其余扩展名（含所有视频、HEIC/HEIF、DNG）必须由客户端提供封面帧，否则该项永远没有缩略图。
- **文件扩展名白名单**（后端 `MediaTypeResolver`，不在名单内的一律 415）：
  图片 `jpg jpeg png gif webp bmp heic heif dng`；视频 `mp4 mov m4v 3gp avi mkv`。
- **用户名规则**：`^[A-Za-z0-9_]{4,20}$`；**密码长度** 6–64。与后端 `UsernameValidator` 和 DTO 校验完全一致。
- **角色枚举**：`ADMIN` / `USER`（注意不是 `MEMBER`）。
- **minSdk 29 · targetSdk 35 · compileSdk 35 · JDK 17**。
- **命名规范**：包名全小写，类名 `PascalCase`，函数与属性 `camelCase`，常量 `UPPER_SNAKE_CASE`。文件名与其中的公开类同名。禁止 `Manager` / `Util` / `Helper` 这类无信息量的后缀——`Sha256ContentHasher` 而不是 `HashUtil`。
- **数据类一律 Kotlin `data class`**，字段全 `val`，不写手动 getter/setter（对应后端「一律 Lombok、禁止 record」那条约定的 Kotlin 等价物）。
- **错误处理**：底层抛 `AppException(ErrorCode)`，UI 层只负责把 `ErrorCode.message` 显示出来。禁止在仓储或用例里 try-catch 后返回 null 掩盖失败。

---

## 后端接口速查（实现时照这个写，不要臆测）

| 方法 | 路径 | 请求 | 响应 `data` |
|------|------|------|------|
| POST | `/api/auth/login` | `{username, password}` | `{accessToken, tokenType, expiresIn, user:{id,username,nickname,role}}` |
| POST | `/api/auth/logout` | — | `null` |
| GET | `/api/users/me` | — | `{id,username,nickname,role}` |
| POST | `/api/users` (ADMIN) | `{username, password, nickname?}` | `{id,username,nickname,role}` |
| GET | `/api/users` (ADMIN) | — | `[{id,username,nickname,role}]` |
| POST | `/api/media/sync/check` | `{hashes:[...≤500]}` | `{missing:[...]}` |
| POST | `/api/media/uploads` | `{contentHash, filename, fileSize, needPoster}` | `{alreadyExists, item?, upload?, posterUpload?}` |
| PUT | `upload.url`（绝对 URL） | 原文件裸字节 + `upload.headers` | `{success:true,...}` |
| POST | `/api/media` | `{objectKey, contentHash, filename, capturedAt?, posterObjectKey?}` | `{item, deduplicated}` |
| GET | `/api/media?cursor=&size=` | — | `{items:[...], nextCursor?, hasMore}` |

`upload` / `posterUpload` 的形状：`{url, method:"PUT", headers:{...}, objectKey, expiresAt}`
`item`（`MediaItemView`）的形状：`{id, kind, originalFilename, contentType, fileSize, width?, height?, capturedAt, contentHash, originalUrl, thumbnailUrl?}`

统一信封：`{success, code, message, data}`。失败时 `success=false`，`code` 见后端错误码表（`AUTH_1001`、`USER_2002`、`MEDIA_4001`、`STORAGE_3005`、`COMMON_0401` 等）。

---

## File Structure

```
android/                                  ← 新建，与 echoes-web 平级
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/libs.versions.toml             版本目录，所有依赖版本集中一处
├── README.md                             （Task 15 写）
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/AndroidManifest.xml
        ├── main/java/com/echoes/album/
        │   ├── EchoesApplication.kt
        │   ├── MainActivity.kt
        │   │
        │   ├── common/                   ← 横切基础包，不套四层（对应 echoes-common）
        │   │   ├── constants/            ApiConstants, MediaConstants
        │   │   ├── error/                ErrorCode, CommonErrorCode, AuthErrorCode,
        │   │   │                         UserErrorCode, MediaErrorCode, StorageErrorCode
        │   │   ├── exception/            AppException, ErrorCodeRegistry
        │   │   ├── result/               ApiResponse（信封）
        │   │   ├── room/                 BaseEntity（id + createdAt/updatedAt）
        │   │   └── validation/           UsernameValidator, PasswordValidator
        │   │
        │   ├── domain/                   ← 圆心，谁都能依赖它，它谁都不依赖
        │   │   ├── model/auth/           Account, UserRole, Session, Credentials
        │   │   ├── model/album/          MediaItem, MediaKind, AlbumPage
        │   │   ├── model/backup/         LocalAsset, BackupEntry, BackupState,
        │   │   │                         HashResult, UploadTicket, UploadTarget,
        │   │   │                         CommitCommand, BackupProgress
        │   │   ├── repository/           AuthRepository, AccountRepository,
        │   │   │                         MediaRepository, BackupLedger
        │   │   ├── service/              MediaTypeResolver, PosterPolicy
        │   │   └── port/                 LocalMediaScanner, ContentHasher,
        │   │                             PosterExtractor, ByteUploader, SessionStore
        │   │
        │   ├── application/              ← 用例编排
        │   │   ├── auth/                 LoginUseCase, LogoutUseCase, ObserveSessionUseCase
        │   │   ├── album/                LoadAlbumPageUseCase
        │   │   ├── account/              CreateAccountUseCase, ListAccountsUseCase
        │   │   └── backup/               BackupRunner
        │   │
        │   ├── infrastructure/
        │   │   ├── remote/               ApiEnvelope, AuthApi, UserApi, MediaApi,
        │   │   │                         远端 DTO, *RepositoryImpl,
        │   │   │                         AuthInterceptor, ErrorMappingInterceptor,
        │   │   │                         DynamicHostInterceptor, OkHttpByteUploader
        │   │   ├── persistence/          EchoesDatabase, BackupEntryEntity,
        │   │   │                         BackupEntryDao, RoomBackupLedger
        │   │   ├── media/                MediaStoreScanner, Sha256ContentHasher,
        │   │   │                         AndroidPosterExtractor
        │   │   ├── session/              DataStoreSessionStore
        │   │   ├── work/                 BackupWorker, BackupScheduler
        │   │   └── di/                   NetworkModule, DatabaseModule, PortModule,
        │   │                             RepositoryModule
        │   │
        │   └── ui/
        │       ├── theme/                Color, Type, Shape, EchoesTheme
        │       ├── navigation/           EchoesNavHost, Route
        │       ├── login/                LoginScreen, LoginViewModel, LoginUiState
        │       ├── album/                AlbumScreen, AlbumViewModel, AlbumUiState,
        │       │                         MediaCell, BackupBanner
        │       ├── viewer/               ViewerScreen, ZoomableImage, VideoPlayer
        │       └── account/              AccountScreen, AccountViewModel
        │
        └── test/java/com/echoes/album/    单元测试，镜像主源码分层
            └── ArchitectureTest.kt        Konsist，守依赖方向
```

**分层依赖方向：`ui → application → domain ← infrastructure`。**
`common` 是横切工具包：四层都能依赖它，**它不能依赖任何一层**。

**有意保留的例外**（在 `ArchitectureTest` 里精确开口，不笼统放行）：
`domain` 允许 import `java.time.*` 与 `kotlinx.coroutines.flow.Flow`——端口签名要表达「持续变化的值」，自造一套流抽象只增加转换代码。除此之外 `domain` 不许出现 `android.*`、`androidx.*`、`retrofit2.*`、`javax.inject` 之外的框架符号。

---

## Task 1: 工程骨架 + 版本目录 + Hilt

**Files:**
- Create: `android/settings.gradle.kts`
- Create: `android/build.gradle.kts`
- Create: `android/gradle/libs.versions.toml`
- Create: `android/app/build.gradle.kts`
- Create: `android/app/src/main/AndroidManifest.xml`
- Create: `android/app/src/main/java/com/echoes/album/EchoesApplication.kt`
- Create: `android/app/src/main/java/com/echoes/album/MainActivity.kt`
- Create: `android/.gitignore`

**Interfaces:**
- Consumes: 无
- Produces: 可编译的空 App；application id `com.echoes.album`；Hilt 已就位（`@HiltAndroidApp`、`@AndroidEntryPoint`）

- [ ] **Step 1: 建 Gradle wrapper 与 settings**

在 `D:\proje\Echoes-of-Time` 下建 `android/` 目录，然后：

```bash
cd android
gradle wrapper --gradle-version 8.11.1
```

（本机没有全局 `gradle` 时，用 Android Studio 新建一个空 Compose 工程再把 wrapper 拷过来即可。）

`android/settings.gradle.kts`：

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "echoes-album"
include(":app")
```

- [ ] **Step 2: 写版本目录**

`android/gradle/libs.versions.toml`：

```toml
[versions]
agp = "8.7.3"
kotlin = "2.0.21"
ksp = "2.0.21-1.0.28"
hilt = "2.52"
composeBom = "2024.12.01"
lifecycle = "2.8.7"
navigation = "2.8.5"
room = "2.6.1"
work = "2.10.0"
hiltWork = "1.2.0"
datastore = "1.1.1"
retrofit = "2.11.0"
okhttp = "4.12.0"
serialization = "1.7.3"
retrofitSerialization = "1.0.0"
coil = "3.0.4"
media3 = "1.5.1"
accompanistPermissions = "0.36.0"
konsist = "0.17.3"
junit = "4.13.2"
mockk = "1.13.13"
turbine = "1.2.0"
coroutinesTest = "1.9.0"
robolectric = "4.14.1"
androidxTestCore = "1.6.1"

[libraries]
androidx-core-ktx = { module = "androidx.core:core-ktx", version = "1.15.0" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version = "1.9.3" }
androidx-lifecycle-runtime-ktx = { module = "androidx.lifecycle:lifecycle-runtime-ktx", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-runtime-compose = { module = "androidx.lifecycle:lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-navigation-compose = { module = "androidx.navigation:navigation-compose", version.ref = "navigation" }

compose-bom = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
compose-ui = { module = "androidx.compose.ui:ui" }
compose-ui-graphics = { module = "androidx.compose.ui:ui-graphics" }
compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
compose-material3 = { module = "androidx.compose.material3:material3" }
compose-material-icons = { module = "androidx.compose.material:material-icons-extended" }
compose-foundation = { module = "androidx.compose.foundation:foundation" }

hilt-android = { module = "com.google.dagger:hilt-android", version.ref = "hilt" }
hilt-compiler = { module = "com.google.dagger:hilt-android-compiler", version.ref = "hilt" }
hilt-navigation-compose = { module = "androidx.hilt:hilt-navigation-compose", version.ref = "hiltWork" }
hilt-work = { module = "androidx.hilt:hilt-work", version.ref = "hiltWork" }
hilt-work-compiler = { module = "androidx.hilt:hilt-compiler", version.ref = "hiltWork" }

room-runtime = { module = "androidx.room:room-runtime", version.ref = "room" }
room-ktx = { module = "androidx.room:room-ktx", version.ref = "room" }
room-compiler = { module = "androidx.room:room-compiler", version.ref = "room" }
room-testing = { module = "androidx.room:room-testing", version.ref = "room" }

work-runtime-ktx = { module = "androidx.work:work-runtime-ktx", version.ref = "work" }
datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore" }

retrofit = { module = "com.squareup.retrofit2:retrofit", version.ref = "retrofit" }
retrofit-serialization = { module = "com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter", version.ref = "retrofitSerialization" }
okhttp = { module = "com.squareup.okhttp3:okhttp", version.ref = "okhttp" }
okhttp-logging = { module = "com.squareup.okhttp3:logging-interceptor", version.ref = "okhttp" }
okhttp-mockwebserver = { module = "com.squareup.okhttp3:mockwebserver", version.ref = "okhttp" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }

coil-compose = { module = "io.coil-kt.coil3:coil-compose", version.ref = "coil" }
coil-network-okhttp = { module = "io.coil-kt.coil3:coil-network-okhttp", version.ref = "coil" }

media3-exoplayer = { module = "androidx.media3:media3-exoplayer", version.ref = "media3" }
media3-ui = { module = "androidx.media3:media3-ui", version.ref = "media3" }

accompanist-permissions = { module = "com.google.accompanist:accompanist-permissions", version.ref = "accompanistPermissions" }

konsist = { module = "com.lemonappdev:konsist", version.ref = "konsist" }
junit = { module = "junit:junit", version.ref = "junit" }
mockk = { module = "io.mockk:mockk", version.ref = "mockk" }
turbine = { module = "app.cash.turbine:turbine", version.ref = "turbine" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutinesTest" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }
androidx-test-core = { module = "androidx.test:core-ktx", version.ref = "androidxTestCore" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
hilt = { id = "com.google.dagger.hilt.android", version.ref = "hilt" }
```

- [ ] **Step 3: 写根与模块构建脚本**

`android/build.gradle.kts`：

```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}
```

`android/app/build.gradle.kts`：

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.echoes.album"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.echoes.album"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.foundation)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.work.runtime.ktx)
    implementation(libs.datastore.preferences)

    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    implementation(libs.accompanist.permissions)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.konsist)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)
}
```

- [ ] **Step 4: 写清单文件与权限**

`android/app/src/main/AndroidManifest.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <!-- 读相册。33 以下用旧权限，33 起用分类权限 -->
    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE"
        android:maxSdkVersion="32" />
    <uses-permission android:name="android.permission.READ_MEDIA_IMAGES" />
    <uses-permission android:name="android.permission.READ_MEDIA_VIDEO" />

    <!--
        原图保真的关键：没有它，contentResolver 返回的是被系统抹去定位信息的副本，
        字节与原文件不一致，用户删掉手机原件后拿回来的就不是原图了。
        配合 MediaStore.setRequireOriginal(uri) 使用。
    -->
    <uses-permission android:name="android.permission.ACCESS_MEDIA_LOCATION" />

    <application
        android:name=".EchoesApplication"
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.Echoes">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:windowSoftInputMode="adjustResize"
            android:theme="@style/Theme.Echoes">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <!-- Hilt 接管 Worker 的构造，去掉 WorkManager 的默认初始化 -->
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="${applicationId}.androidx-startup"
            android:exported="false"
            tools:node="merge"
            xmlns:tools="http://schemas.android.com/tools">
            <meta-data
                android:name="androidx.work.WorkManagerInitializer"
                android:value="androidx.startup"
                tools:node="remove" />
        </provider>
    </application>
</manifest>
```

`android/app/src/main/res/values/strings.xml`：

```xml
<resources>
    <string name="app_name">时光</string>
</resources>
```

`android/app/src/main/res/values/themes.xml`（纯黑启动主题，避免冷启动闪白）：

```xml
<resources>
    <style name="Theme.Echoes" parent="android:Theme.Material.NoActionBar">
        <item name="android:windowBackground">@android:color/black</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

- [ ] **Step 5: 写 Application 与 Activity**

`EchoesApplication.kt`：

```kotlin
package com.echoes.album

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class EchoesApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
```

`MainActivity.kt`（导航在 Task 6 接进来，这里先放占位内容）：

```kotlin
package com.echoes.album

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { }
    }
}
```

- [ ] **Step 6: 验证构建通过**

Run: `cd android && ./gradlew :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 7: 提交**

```bash
git add android/
git commit -m "chore(android): 初始化 Compose + Hilt 工程骨架"
```

---

## Task 2: 公共基础包 common（对应 echoes-common）

**Files:**
- Create: `app/src/main/java/com/echoes/album/common/constants/ApiConstants.kt`
- Create: `app/src/main/java/com/echoes/album/common/constants/MediaConstants.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/ErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/CommonErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/AuthErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/UserErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/MediaErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/error/StorageErrorCode.kt`
- Create: `app/src/main/java/com/echoes/album/common/exception/AppException.kt`
- Create: `app/src/main/java/com/echoes/album/common/exception/ErrorCodeRegistry.kt`
- Create: `app/src/main/java/com/echoes/album/common/result/ApiResponse.kt`
- Create: `app/src/main/java/com/echoes/album/common/validation/UsernameValidator.kt`
- Create: `app/src/main/java/com/echoes/album/common/validation/PasswordValidator.kt`
- Test: `app/src/test/java/com/echoes/album/common/exception/ErrorCodeRegistryTest.kt`
- Test: `app/src/test/java/com/echoes/album/common/validation/UsernameValidatorTest.kt`
- Test: `app/src/test/java/com/echoes/album/ArchitectureTest.kt`

**Interfaces:**
- Consumes: Task 1 的工程骨架
- Produces:
  - `interface ErrorCode { val code: String; val message: String }`
  - `class AppException(val errorCode: ErrorCode, override val message: String, cause: Throwable?) : RuntimeException`
  - `object ErrorCodeRegistry { fun resolve(code: String): ErrorCode }`
  - `@Serializable data class ApiResponse<T>(success: Boolean, code: String, message: String, data: T?)`
  - `object UsernameValidator { fun isValid(value: String): Boolean }`
  - `object PasswordValidator { fun isValid(value: String): Boolean }`
  - `object ApiConstants { DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE, SUCCESS_CODE, TOKEN_TYPE, AUTH_HEADER }`
  - `object MediaConstants { SYNC_CHECK_MAX_HASHES, SUPPORTED_IMAGE_EXTENSIONS, SUPPORTED_VIDEO_EXTENSIONS, SERVER_THUMBNAILABLE_EXTENSIONS }`

- [ ] **Step 1: 写错误码契约与常量**

`common/error/ErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

/**
 * 错误码契约，与后端 `com.echoes.common.error.ErrorCode` 一一对应。
 *
 * 客户端不自己发明错误码：`code` 必须与后端发布的字符串完全一致，
 * 这样服务端换了提示语，客户端不改代码也能跟着变（用响应里的 message）。
 */
interface ErrorCode {
    val code: String
    val message: String
}
```

`common/error/CommonErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

enum class CommonErrorCode(override val code: String, override val message: String) : ErrorCode {
    INVALID_PARAM("COMMON_0400", "请求参数不合法"),
    UNAUTHORIZED("COMMON_0401", "未登录或登录已失效"),
    FORBIDDEN("COMMON_0403", "没有权限执行该操作"),
    NOT_FOUND("COMMON_0404", "请求的资源不存在"),
    METHOD_NOT_ALLOWED("COMMON_0405", "不支持的请求方法"),
    CONFLICT("COMMON_0409", "数据冲突，操作未完成"),
    INTERNAL_ERROR("COMMON_0500", "系统内部错误，请稍后再试"),

    /** 客户端独有：网络不通、超时、DNS 失败。后端没有对应码，故用 CLIENT_ 前缀。 */
    NETWORK_UNAVAILABLE("CLIENT_0600", "网络连接不可用，请稍后重试"),

    /** 客户端独有：读本机相册文件失败（被删、权限撤销、SD 卡拔出）。 */
    LOCAL_MEDIA_UNREADABLE("CLIENT_0601", "本机文件读取失败"),

    /** 客户端独有：响应体形状与契约不符。 */
    MALFORMED_RESPONSE("CLIENT_0602", "服务端返回了无法解析的内容");
}
```

`common/error/AuthErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

enum class AuthErrorCode(override val code: String, override val message: String) : ErrorCode {
    BAD_CREDENTIALS("AUTH_1001", "用户名或密码不正确"),
    ACCOUNT_DISABLED("AUTH_1002", "账号已被停用，请联系管理员");
}
```

`common/error/UserErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

enum class UserErrorCode(override val code: String, override val message: String) : ErrorCode {
    USER_NOT_FOUND("USER_2001", "用户不存在"),
    USERNAME_ALREADY_EXISTS("USER_2002", "用户名已被占用");
}
```

`common/error/MediaErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

enum class MediaErrorCode(override val code: String, override val message: String) : ErrorCode {
    UNSUPPORTED_MEDIA_KIND("MEDIA_4001", "不支持的文件类型"),
    CONTENT_HASH_MISMATCH("MEDIA_4003", "文件内容与校验值不一致，请重新上传"),
    INVALID_CURSOR("MEDIA_4004", "分页游标不合法"),
    MEDIA_NOT_FOUND("MEDIA_4005", "媒体不存在"),
    OBJECT_KEY_MISMATCH("MEDIA_4007", "对象键与当前用户不匹配");
}
```

`common/error/StorageErrorCode.kt`：

```kotlin
package com.echoes.album.common.error

enum class StorageErrorCode(override val code: String, override val message: String) : ErrorCode {
    STORAGE_FAILURE("STORAGE_3001", "文件存储失败，请稍后重试"),
    CONTENT_MISSING("STORAGE_3002", "文件内容已丢失"),
    SIGNATURE_INVALID("STORAGE_3003", "访问凭证无效"),
    SIGNATURE_EXPIRED("STORAGE_3004", "访问凭证已过期，请重新获取"),
    OBJECT_NOT_UPLOADED("STORAGE_3005", "文件尚未上传完成"),
    UNKNOWN_PROVIDER("STORAGE_3006", "存储配置有误，请联系管理员");
}
```

`common/constants/ApiConstants.kt`：

```kotlin
package com.echoes.album.common.constants

/** 接口层通用常量，取值与后端 `com.echoes.common.constants.ApiConstants` 保持一致。 */
object ApiConstants {
    const val SUCCESS_CODE = "OK"
    const val API_PREFIX = "/api"
    const val DEFAULT_PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 100
    const val TOKEN_TYPE = "Bearer"
    const val AUTH_HEADER = "Authorization"

    /** 网格一次拉多少条。60 是三列 20 行，一屏之外还剩几屏缓冲。 */
    const val ALBUM_PAGE_SIZE = 60
}
```

`common/constants/MediaConstants.kt`：

```kotlin
package com.echoes.album.common.constants

/** 相册模块常量，取值与后端 `MediaConstants` / `MediaTypeResolver` / `LocalMediaStorage` 对齐。 */
object MediaConstants {

    /** 一次查缺最多提交多少个哈希，超出必须分批。对应后端 `MediaConstants.SYNC_CHECK_MAX_HASHES`。 */
    const val SYNC_CHECK_MAX_HASHES = 500

    /** 后端 `MediaTypeResolver` 的图片白名单。名单外的扩展名会被 415 拒收，客户端提前跳过。 */
    val SUPPORTED_IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "dng",
    )

    /** 后端 `MediaTypeResolver` 的视频白名单。 */
    val SUPPORTED_VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "3gp", "avi", "mkv")

    /**
     * 服务端自己能生成缩略图的扩展名，对应 `LocalMediaStorage.TRANSFORMABLE_EXTENSIONS`。
     *
     * 不在这个集合里的（所有视频、HEIC/HEIF、DNG）**必须**由客户端上传封面帧，
     * 否则该项在网格里永远只有占位图。这是 `PosterPolicy` 判断的唯一依据。
     */
    val SERVER_THUMBNAILABLE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp")

    /** 封面帧的长边像素。比服务端缩略图的 512 大一档，留出高清屏放大的余量。 */
    const val POSTER_MAX_EDGE = 1080

    /** 封面帧的 JPEG 质量。它只是缩略图来源，不参与原图保真。 */
    const val POSTER_JPEG_QUALITY = 85
}
```

- [ ] **Step 2: 写失败的错误码解析测试**

`app/src/test/java/com/echoes/album/common/exception/ErrorCodeRegistryTest.kt`：

```kotlin
package com.echoes.album.common.exception

import com.echoes.album.common.error.AuthErrorCode
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.error.MediaErrorCode
import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorCodeRegistryTest {

    @Test
    fun `解析已知的后端错误码`() {
        assertEquals(AuthErrorCode.BAD_CREDENTIALS, ErrorCodeRegistry.resolve("AUTH_1001"))
        assertEquals(MediaErrorCode.UNSUPPORTED_MEDIA_KIND, ErrorCodeRegistry.resolve("MEDIA_4001"))
        assertEquals(CommonErrorCode.UNAUTHORIZED, ErrorCodeRegistry.resolve("COMMON_0401"))
    }

    @Test
    fun `未知错误码回退成内部错误而不是抛异常`() {
        assertEquals(CommonErrorCode.INTERNAL_ERROR, ErrorCodeRegistry.resolve("FUTURE_9999"))
    }
}
```

`app/src/test/java/com/echoes/album/common/validation/UsernameValidatorTest.kt`：

```kotlin
package com.echoes.album.common.validation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameValidatorTest {

    @Test
    fun `合法用户名`() {
        assertTrue(UsernameValidator.isValid("mama"))
        assertTrue(UsernameValidator.isValid("Dad_2019"))
        assertTrue(UsernameValidator.isValid("a".repeat(20)))
    }

    @Test
    fun `太短太长或含非法字符一律拒绝`() {
        assertFalse(UsernameValidator.isValid("abc"))
        assertFalse(UsernameValidator.isValid("a".repeat(21)))
        assertFalse(UsernameValidator.isValid("张三"))
        assertFalse(UsernameValidator.isValid("has space"))
        assertFalse(UsernameValidator.isValid(""))
    }

    @Test
    fun `密码长度边界`() {
        assertFalse(PasswordValidator.isValid("12345"))
        assertTrue(PasswordValidator.isValid("123456"))
        assertTrue(PasswordValidator.isValid("x".repeat(64)))
        assertFalse(PasswordValidator.isValid("x".repeat(65)))
    }
}
```

- [ ] **Step 3: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "com.echoes.album.common.*"`
Expected: FAIL，`Unresolved reference: ErrorCodeRegistry` / `UsernameValidator`

- [ ] **Step 4: 写实现**

`common/exception/ErrorCodeRegistry.kt`：

```kotlin
package com.echoes.album.common.exception

import com.echoes.album.common.error.AuthErrorCode
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.error.ErrorCode
import com.echoes.album.common.error.MediaErrorCode
import com.echoes.album.common.error.StorageErrorCode
import com.echoes.album.common.error.UserErrorCode

/**
 * 把响应里的 `code` 字符串还原成本地枚举。
 *
 * 认不出来就回退成 `INTERNAL_ERROR`，绝不抛异常——后端将来加新错误码时，
 * 老版本客户端应该照常显示服务端给的 message，而不是当场崩溃。
 */
object ErrorCodeRegistry {

    private val byCode: Map<String, ErrorCode> = buildMap {
        listOf(
            CommonErrorCode.entries,
            AuthErrorCode.entries,
            UserErrorCode.entries,
            MediaErrorCode.entries,
            StorageErrorCode.entries,
        ).flatten().forEach { put(it.code, it) }
    }

    fun resolve(code: String): ErrorCode = byCode[code] ?: CommonErrorCode.INTERNAL_ERROR
}
```

`common/exception/AppException.kt`：

```kotlin
package com.echoes.album.common.exception

import com.echoes.album.common.error.ErrorCode

/**
 * 全应用唯一的业务异常，对应后端的 `BusinessException`。
 *
 * 约定：底层（仓储、端口实现）只管抛它；UI 层只管把 [message] 显示出来。
 * 不要在中间层 catch 之后返回 null 把失败吞掉——用户会看到一个什么都不发生的按钮。
 */
class AppException(
    val errorCode: ErrorCode,
    override val message: String = errorCode.message,
    override val cause: Throwable? = null,
) : RuntimeException(message, cause)
```

`common/result/ApiResponse.kt`：

```kotlin
package com.echoes.album.common.result

import com.echoes.album.common.constants.ApiConstants
import kotlinx.serialization.Serializable

/**
 * 后端的统一响应信封。所有 `/api/**` 接口都套这一层。
 *
 * 字段全部给默认值：后端配了 `default-property-inclusion: non_null`，
 * 值为 null 的字段整个不出现，缺字段必须能正常解析。
 */
@Serializable
data class ApiResponse<T>(
    val success: Boolean = false,
    val code: String = "",
    val message: String = "",
    val data: T? = null,
) {
    val isSuccess: Boolean get() = success && code == ApiConstants.SUCCESS_CODE
}
```

`common/validation/UsernameValidator.kt`：

```kotlin
package com.echoes.album.common.validation

/** 与后端 `UsernameValidator` 同一条正则。客户端先拦一道，省掉一次必然失败的往返。 */
object UsernameValidator {

    private val PATTERN = Regex("^[A-Za-z0-9_]{4,20}$")

    fun isValid(value: String): Boolean = PATTERN.matches(value)
}
```

`common/validation/PasswordValidator.kt`：

```kotlin
package com.echoes.album.common.validation

/** 与后端 DTO 上的 `@Size(min = 6, max = 64)` 一致。 */
object PasswordValidator {

    private const val MIN_LENGTH = 6
    private const val MAX_LENGTH = 64

    fun isValid(value: String): Boolean = value.length in MIN_LENGTH..MAX_LENGTH
}
```

`common/room/BaseEntity.kt`（Room 实体基类，对应后端 `common/jpa/BaseEntity`）：

```kotlin
package com.echoes.album.common.room

import androidx.room.ColumnInfo

/**
 * Room 实体的公共审计字段，对应后端的 `BaseEntity`。
 *
 * Room 不支持 `@MappedSuperclass`，所以用「实体内嵌一个 [AuditFields]」的方式复用，
 * 而不是继承。新增表时把这个字段加上，别各自散写两个 Long。
 */
data class AuditFields(
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
)
```

- [ ] **Step 5: 写架构测试**

`app/src/test/java/com/echoes/album/ArchitectureTest.kt`：

```kotlin
package com.echoes.album

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

/**
 * 守分层依赖方向：`ui → application → domain ← infrastructure`，`common` 谁都不依赖。
 *
 * 对应后端的 `ArchitectureTest`（ArchUnit）。违规在 `./gradlew test` 阶段就把构建打红，
 * 不靠自觉。
 */
class ArchitectureTest {

    private val basePackage = "com.echoes.album"

    private fun scope(layer: String) =
        Konsist.scopeFromProject().files.filter { it.packagee?.name?.startsWith("$basePackage.$layer") == true }

    @Test
    fun `domain 不依赖任何其它层`() {
        val forbidden = listOf(
            "$basePackage.ui",
            "$basePackage.application",
            "$basePackage.infrastructure",
        )
        scope("domain").assertTrue { file ->
            file.imports.none { import -> forbidden.any { import.name.startsWith(it) } }
        }
    }

    @Test
    fun `domain 不依赖 Android 与网络框架`() {
        val forbidden = listOf("android.", "androidx.", "retrofit2.", "okhttp3.", "com.squareup.")
        scope("domain").assertTrue { file ->
            file.imports.none { import -> forbidden.any { import.name.startsWith(it) } }
        }
    }

    @Test
    fun `application 不依赖 ui 与 infrastructure`() {
        val forbidden = listOf("$basePackage.ui", "$basePackage.infrastructure")
        scope("application").assertTrue { file ->
            file.imports.none { import -> forbidden.any { import.name.startsWith(it) } }
        }
    }

    @Test
    fun `ui 不直接依赖 infrastructure`() {
        scope("ui").assertTrue { file ->
            file.imports.none { it.name.startsWith("$basePackage.infrastructure") }
        }
    }

    @Test
    fun `common 是横切工具包，不依赖任何业务层`() {
        val forbidden = listOf(
            "$basePackage.ui",
            "$basePackage.application",
            "$basePackage.domain",
            "$basePackage.infrastructure",
        )
        scope("common").assertTrue { file ->
            file.imports.none { import -> forbidden.any { import.name.startsWith(it) } }
        }
    }

    @Test
    fun `仓储与端口的实现都带技术前缀，且只出现在 infrastructure`() {
        Konsist.scopeFromProject().classes()
            .filter { it.name.endsWith("RepositoryImpl") || it.name.endsWith("Dao") }
            .assertTrue { it.resideInPackage("$basePackage.infrastructure..") }
    }

    @Test
    fun `ViewModel 只出现在 ui 层`() {
        Konsist.scopeFromProject().classes()
            .filter { it.name.endsWith("ViewModel") }
            .assertTrue { it.resideInPackage("$basePackage.ui..") }
    }
}
```

- [ ] **Step 6: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS（`ErrorCodeRegistryTest` 2 项、`UsernameValidatorTest` 3 项、`ArchitectureTest` 7 项）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/common android/app/src/test
git commit -m "feat(android): 公共基础包 common 与 Konsist 架构测试"
```

---

## Task 3: 抖音风格设计系统

**Files:**
- Create: `app/src/main/java/com/echoes/album/ui/theme/Color.kt`
- Create: `app/src/main/java/com/echoes/album/ui/theme/Type.kt`
- Create: `app/src/main/java/com/echoes/album/ui/theme/Theme.kt`

**Interfaces:**
- Consumes: Task 1 的 Compose 依赖
- Produces: `@Composable fun EchoesTheme(content: @Composable () -> Unit)`；`object EchoesColors`（`Background`、`Surface`、`Accent`、`AccentCyan`、`TextPrimary`、`TextSecondary`、`Divider`）

**设计基调（参考抖音）：**
- **纯黑打底**：内容区背景 `#000000`，卡片/输入框 `#161823`。照片在纯黑上最出色，也是抖音的底色。
- **高饱和双色点缀**：主色红 `#FE2C55`（按钮、进度、强调），辅色青 `#25F4EE`（次级强调）。**只在极小面积上用**，大面积仍是黑白灰。
- **内容占满，chrome 让路**：网格无外边距、格子间距 2dp；大图页全屏沉浸、隐藏系统栏；顶部标题栏透明、无阴影、无分隔线。
- **字重对比强**：标题 `Bold`，正文 `Normal`，次要信息用 `TextSecondary` 灰而不是缩小字号。
- **圆角克制**：按钮 4dp 胶囊感，卡片 8dp，图片格子直角（0dp）——直角才能拼成无缝网格。

- [ ] **Step 1: 写颜色**

`ui/theme/Color.kt`：

```kotlin
package com.echoes.album.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 抖音风格色板：纯黑打底 + 红青双色点缀。
 *
 * 只有一套深色，不做浅色主题——相册的内容是照片，纯黑背景既是抖音的辨识度，
 * 也让照片本身的色彩不被界面抢走。
 */
object EchoesColors {

    /** 内容区背景。照片与视频铺在纯黑上。 */
    val Background = Color(0xFF000000)

    /** 输入框、弹窗、次级容器。比背景略亮一档，靠明度而不是描边区分层次。 */
    val Surface = Color(0xFF161823)

    /** 主强调色。按钮、备份进度、选中态。 */
    val Accent = Color(0xFFFE2C55)

    /** 辅强调色。极少量使用，如进度条的第二段。 */
    val AccentCyan = Color(0xFF25F4EE)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0x99FFFFFF)
    val TextDisabled = Color(0x4DFFFFFF)

    /** 分隔线。几乎看不见是故意的——抖音靠留白分区，不靠线。 */
    val Divider = Color(0x1FFFFFFF)

    /** 缩略图缺失时的占位底色。 */
    val Placeholder = Color(0xFF1F2029)

    /** 半透明遮罩，用于大图页顶部的返回区与网格顶部的备份提示条。 */
    val Scrim = Color(0x99000000)
}
```

- [ ] **Step 2: 写字体与主题**

`ui/theme/Type.kt`：

```kotlin
package com.echoes.album.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 字重对比强、字号克制：标题 Bold，正文 Normal，次要信息靠颜色而不是缩字号。 */
val EchoesTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
)
```

`ui/theme/Theme.kt`：

```kotlin
package com.echoes.album.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val EchoesColorScheme = darkColorScheme(
    primary = EchoesColors.Accent,
    onPrimary = EchoesColors.TextPrimary,
    secondary = EchoesColors.AccentCyan,
    background = EchoesColors.Background,
    onBackground = EchoesColors.TextPrimary,
    surface = EchoesColors.Surface,
    onSurface = EchoesColors.TextPrimary,
    surfaceVariant = EchoesColors.Placeholder,
    outline = EchoesColors.Divider,
)

private val EchoesShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
)

/** 只有深色一套，不跟随系统——见 [EchoesColors] 的说明。 */
@Composable
fun EchoesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EchoesColorScheme,
        typography = EchoesTypography,
        shapes = EchoesShapes,
        content = content,
    )
}
```

- [ ] **Step 3: 编译验证**

Run: `./gradlew :app:compileDebugKotlin`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/ui/theme
git commit -m "feat(android): 抖音风格深色设计系统"
```

---

## Task 4: 领域层 —— 模型、端口、仓储接口、领域服务

**Files:**
- Create: `app/src/main/java/com/echoes/album/domain/model/auth/Account.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/auth/Session.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/album/MediaItem.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/album/AlbumPage.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/backup/LocalAsset.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/backup/BackupEntry.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/backup/UploadTicket.kt`
- Create: `app/src/main/java/com/echoes/album/domain/model/backup/BackupProgress.kt`
- Create: `app/src/main/java/com/echoes/album/domain/service/MediaTypeResolver.kt`
- Create: `app/src/main/java/com/echoes/album/domain/service/PosterPolicy.kt`
- Create: `app/src/main/java/com/echoes/album/domain/port/LocalMediaScanner.kt`
- Create: `app/src/main/java/com/echoes/album/domain/port/ContentHasher.kt`
- Create: `app/src/main/java/com/echoes/album/domain/port/PosterExtractor.kt`
- Create: `app/src/main/java/com/echoes/album/domain/port/ByteUploader.kt`
- Create: `app/src/main/java/com/echoes/album/domain/port/SessionStore.kt`
- Create: `app/src/main/java/com/echoes/album/domain/repository/AuthRepository.kt`
- Create: `app/src/main/java/com/echoes/album/domain/repository/AccountRepository.kt`
- Create: `app/src/main/java/com/echoes/album/domain/repository/MediaRepository.kt`
- Create: `app/src/main/java/com/echoes/album/domain/repository/BackupLedger.kt`
- Test: `app/src/test/java/com/echoes/album/domain/service/MediaTypeResolverTest.kt`
- Test: `app/src/test/java/com/echoes/album/domain/service/PosterPolicyTest.kt`

**Interfaces:**
- Consumes: `com.echoes.album.common.constants.MediaConstants`、`common.error.MediaErrorCode`、`common.exception.AppException`
- Produces（**后续任务全部按这些签名写，不要改名**）：
  - `enum class MediaKind { IMAGE, VIDEO }`
  - `enum class UserRole { ADMIN, USER }`
  - `data class Account(id: Long, username: String, nickname: String?, role: UserRole)`
  - `data class Session(accessToken: String, account: Account)`
  - `data class Credentials(username: String, password: String)`
  - `data class MediaItem(id, kind, originalFilename, contentType, fileSize, width, height, capturedAt, contentHash, originalUrl, thumbnailUrl)`
  - `data class AlbumPage(items: List<MediaItem>, nextCursor: String?, hasMore: Boolean)`
  - `data class LocalAsset(mediaStoreId, uri, filename, kind, declaredSize, dateModified, capturedAt)`
  - `data class BackupEntry(mediaStoreId, ownerId, dateModified, contentHash, byteSize, state, attemptCount)`
  - `enum class BackupState { PENDING, UPLOADED, UNSUPPORTED, FAILED }`
  - `data class HashResult(hex: String, byteSize: Long)`
  - `data class UploadTarget(url, method, headers, objectKey)`
  - `data class UploadTicket(alreadyExists, upload, posterUpload)`
  - `data class CommitCommand(objectKey, contentHash, filename, capturedAt, posterObjectKey)`
  - `data class BackupProgress(done: Int, total: Int, running: Boolean)`
  - `object MediaTypeResolver { fun resolve(filename: String): ResolvedMediaType?; data class ResolvedMediaType(kind, extension) }`
  - `object PosterPolicy { fun needsPoster(filename: String): Boolean }`
  - 端口：`LocalMediaScanner.scan()`、`ContentHasher.hash(uri)`、`PosterExtractor.extract(asset)`、`ByteUploader.put(target, source)`、`SessionStore`
  - 仓储：`AuthRepository`、`AccountRepository`、`MediaRepository`、`BackupLedger`

- [ ] **Step 1: 写领域模型**

`domain/model/auth/Account.kt`：

```kotlin
package com.echoes.album.domain.model.auth

/** 用户角色，取值与后端 `UserRole` 完全一致——注意普通成员是 `USER` 而不是 `MEMBER`。 */
enum class UserRole { ADMIN, USER }

data class Account(
    val id: Long,
    val username: String,
    val nickname: String?,
    val role: UserRole,
) {
    /** 昵称留空时回退成用户名，与后端 `CreateUserRequest` 的约定一致。 */
    val displayName: String get() = nickname?.takeIf { it.isNotBlank() } ?: username

    val isAdmin: Boolean get() = role == UserRole.ADMIN
}
```

`domain/model/auth/Session.kt`：

```kotlin
package com.echoes.album.domain.model.auth

/**
 * 已登录会话。
 *
 * 不存过期时刻：后端签的是 30 天无状态 JWT，服务端不保存会话，
 * 客户端也没必要自己算过期——真过期了下一个请求会回 401，那时清会话即可。
 * 自己算反而会因手机时钟不准而提前踢人。
 */
data class Session(
    val accessToken: String,
    val account: Account,
)

data class Credentials(
    val username: String,
    val password: String,
)
```

`domain/model/album/MediaItem.kt`：

```kotlin
package com.echoes.album.domain.model.album

import java.time.Instant

enum class MediaKind { IMAGE, VIDEO }

/**
 * 网格与大图页展示的一项，对应后端的 `MediaItemView`。
 *
 * [originalUrl] 与 [thumbnailUrl] 是**有效期 6 小时的签名 URL**，
 * 因此本模型只活在内存里，绝不落盘缓存——存下来第二天打开全是 403。
 */
data class MediaItem(
    val id: Long,
    val kind: MediaKind,
    val originalFilename: String,
    val contentType: String,
    val fileSize: Long,
    val width: Int?,
    val height: Int?,
    val capturedAt: Instant,
    val contentHash: String,
    val originalUrl: String,
    /** 视频与 HEIC 没传封面帧时为 null，界面显示占位图。 */
    val thumbnailUrl: String?,
) {
    val isVideo: Boolean get() = kind == MediaKind.VIDEO

    /** 网格格子按 1:1 裁切，这里只给大图页做初始缩放用。取不到时按 1:1。 */
    val aspectRatio: Float
        get() {
            val w = width ?: return 1f
            val h = height ?: return 1f
            return if (h == 0) 1f else w.toFloat() / h.toFloat()
        }
}
```

`domain/model/album/AlbumPage.kt`：

```kotlin
package com.echoes.album.domain.model.album

/**
 * 网格的一页。
 *
 * [nextCursor] 对客户端是**不透明字符串**：原样回传取下一页，不要解析也不要自己构造。
 */
data class AlbumPage(
    val items: List<MediaItem>,
    val nextCursor: String?,
    val hasMore: Boolean,
)
```

`domain/model/backup/LocalAsset.kt`：

```kotlin
package com.echoes.album.domain.model.backup

import com.echoes.album.domain.model.album.MediaKind
import java.time.Instant

/**
 * 本机相册里的一项，由 `LocalMediaScanner` 从 MediaStore 读出。
 *
 * [uri] 是 `content://` 字符串而不是 `android.net.Uri`：领域层不认识 Android 类型，
 * 由 infrastructure 的实现负责解析回 Uri。
 */
data class LocalAsset(
    val mediaStoreId: Long,
    val uri: String,
    val filename: String,
    val kind: MediaKind,
    /** MediaStore 报的大小，仅用于排序与预估；**真正上传时用的是哈希那一遍实测的字节数**。 */
    val declaredSize: Long,
    /** MediaStore 的 DATE_MODIFIED（秒）。文件被编辑过它会变，据此判断要不要重新算哈希。 */
    val dateModified: Long,
    /** DATE_TAKEN；取不到时由扫描实现回退成 DATE_ADDED。 */
    val capturedAt: Instant?,
)
```

`domain/model/backup/BackupEntry.kt`：

```kotlin
package com.echoes.album.domain.model.backup

/**
 * 本机某一项的备份状态。
 *
 * 这张台账是「反复打开 App 不重复上传」与「中断后续传」的落点：
 * 算过的哈希缓存下来，下次打开只需要给新增和改动过的项算哈希，
 * 而不是把整个相册几十 GB 重新读一遍。
 */
enum class BackupState {
    /** 已知哈希，尚未确认备份完成。 */
    PENDING,

    /** 服务端已确认有这份内容（查缺没报缺，或本次提交成功）。 */
    UPLOADED,

    /** 扩展名不在后端白名单里，传了也是 415。不再重试。 */
    UNSUPPORTED,

    /** 上次尝试失败（断网、服务端 5xx）。下次打开重试。 */
    FAILED,
}

data class BackupEntry(
    val mediaStoreId: Long,
    /** 台账按用户隔离：同一台手机换人登录，不能把上一个人的「已备份」当成自己的。 */
    val ownerId: Long,
    val dateModified: Long,
    val contentHash: String,
    /** 算哈希那一遍实测的字节数。申请票据的 fileSize 与 PUT 的 Content-Length 都用它。 */
    val byteSize: Long,
    val state: BackupState,
    val attemptCount: Int = 0,
)

/** 流式哈希的结果：一遍读完同时拿到哈希与准确字节数。 */
data class HashResult(
    val hex: String,
    val byteSize: Long,
)
```

`domain/model/backup/UploadTicket.kt`：

```kotlin
package com.echoes.album.domain.model.backup

import java.time.Instant

/**
 * 一次直传的目标，对应后端的 `UploadTarget`。
 *
 * [url] 是**绝对 URL 且自带签名**：请求它时不要附加 `Authorization` 头，
 * [headers] 必须原样带上（里面是 `Content-Type`），body 是原文件裸字节，**不能用 multipart**。
 */
data class UploadTarget(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val objectKey: String,
    val expiresAt: Instant?,
)

/**
 * 申请上传的结果。
 *
 * [alreadyExists] 为 true 时 [upload] 与 [posterUpload] 都是 null，客户端直接跳到下一项。
 */
data class UploadTicket(
    val alreadyExists: Boolean,
    val upload: UploadTarget?,
    val posterUpload: UploadTarget?,
)

/** 提交入库的命令，对应后端的 `MediaCommitRequest`。 */
data class CommitCommand(
    val objectKey: String,
    val contentHash: String,
    val filename: String,
    val capturedAt: Instant?,
    /** 只有真的把封面帧字节传上去了才填。抽帧失败时必须是 null，否则服务端回 STORAGE_3005。 */
    val posterObjectKey: String?,
)

/** 一次直传的字节来源。 */
sealed interface UploadSource {
    /** 本机文件，由实现按 uri 打开流式读取，绝不整个读进内存。 */
    data class Local(val uri: String, val byteSize: Long) : UploadSource

    /** 内存里的字节，只用于客户端生成的封面帧（几百 KB）。 */
    data class Bytes(val value: ByteArray) : UploadSource {
        override fun equals(other: Any?) = this === other ||
            (other is Bytes && value.contentEquals(other.value))

        override fun hashCode() = value.contentHashCode()
    }
}
```

`domain/model/backup/BackupProgress.kt`：

```kotlin
package com.echoes.album.domain.model.backup

/**
 * 备份进度，只服务于网格顶部那一条极简提示。
 *
 * spec 第 6 节明确把「上传进度详情界面、失败列表、手动重试入口」放到迭代二，
 * 所以这里只有三个字段，不要加失败项列表、速度、剩余时间。
 */
data class BackupProgress(
    val done: Int,
    val total: Int,
    val running: Boolean,
) {
    val isIdle: Boolean get() = !running || total == 0

    companion object {
        val Idle = BackupProgress(done = 0, total = 0, running = false)
    }
}
```

- [ ] **Step 2: 写领域服务的失败测试**

`app/src/test/java/com/echoes/album/domain/service/MediaTypeResolverTest.kt`：

```kotlin
package com.echoes.album.domain.service

import com.echoes.album.domain.model.album.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTypeResolverTest {

    @Test
    fun `识别图片与视频扩展名`() {
        assertEquals(MediaKind.IMAGE, MediaTypeResolver.resolve("IMG_0001.JPG")?.kind)
        assertEquals(MediaKind.IMAGE, MediaTypeResolver.resolve("photo.heic")?.kind)
        assertEquals(MediaKind.VIDEO, MediaTypeResolver.resolve("VID_20190501.mp4")?.kind)
        assertEquals(MediaKind.VIDEO, MediaTypeResolver.resolve("clip.MOV")?.kind)
    }

    @Test
    fun `扩展名统一转小写`() {
        assertEquals("jpg", MediaTypeResolver.resolve("A.JPG")?.extension)
    }

    @Test
    fun `白名单外与无扩展名返回 null 而不是抛异常`() {
        assertNull(MediaTypeResolver.resolve("note.txt"))
        assertNull(MediaTypeResolver.resolve("archive.zip"))
        assertNull(MediaTypeResolver.resolve("noextension"))
        assertNull(MediaTypeResolver.resolve(""))
    }
}
```

`app/src/test/java/com/echoes/album/domain/service/PosterPolicyTest.kt`：

```kotlin
package com.echoes.album.domain.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterPolicyTest {

    @Test
    fun `服务端能自己生成缩略图的格式不需要封面帧`() {
        assertFalse(PosterPolicy.needsPoster("a.jpg"))
        assertFalse(PosterPolicy.needsPoster("a.JPEG"))
        assertFalse(PosterPolicy.needsPoster("a.png"))
        assertFalse(PosterPolicy.needsPoster("a.webp"))
        assertFalse(PosterPolicy.needsPoster("a.gif"))
        assertFalse(PosterPolicy.needsPoster("a.bmp"))
    }

    @Test
    fun `视频一律需要封面帧`() {
        assertTrue(PosterPolicy.needsPoster("v.mp4"))
        assertTrue(PosterPolicy.needsPoster("v.mov"))
        assertTrue(PosterPolicy.needsPoster("v.mkv"))
    }

    @Test
    fun `服务端解不开的图片格式也需要封面帧`() {
        assertTrue(PosterPolicy.needsPoster("p.heic"))
        assertTrue(PosterPolicy.needsPoster("p.heif"))
        assertTrue(PosterPolicy.needsPoster("p.dng"))
    }
}
```

- [ ] **Step 3: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "com.echoes.album.domain.*"`
Expected: FAIL，`Unresolved reference: MediaTypeResolver`

- [ ] **Step 4: 写领域服务**

`domain/service/MediaTypeResolver.kt`：

```kotlin
package com.echoes.album.domain.service

import com.echoes.album.common.constants.MediaConstants
import com.echoes.album.domain.model.album.MediaKind

/**
 * 按扩展名识别媒体类型，白名单与后端 `MediaTypeResolver` 逐项对齐。
 *
 * 与后端不同的是：名单外返回 **null 而不是抛异常**。客户端拿到的是用户相册里的全部文件，
 * 里面本来就有截图工具产生的奇怪格式；那不是错误，是「这一项跳过」。
 */
object MediaTypeResolver {

    fun resolve(filename: String): ResolvedMediaType? {
        val extension = filename.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (extension.isEmpty() || extension == filename.lowercase()) return null
        return when (extension) {
            in MediaConstants.SUPPORTED_IMAGE_EXTENSIONS ->
                ResolvedMediaType(MediaKind.IMAGE, extension)

            in MediaConstants.SUPPORTED_VIDEO_EXTENSIONS ->
                ResolvedMediaType(MediaKind.VIDEO, extension)

            else -> null
        }
    }

    data class ResolvedMediaType(
        val kind: MediaKind,
        val extension: String,
    )
}
```

`domain/service/PosterPolicy.kt`：

```kotlin
package com.echoes.album.domain.service

import com.echoes.album.common.constants.MediaConstants

/**
 * 判断某一项要不要客户端提供封面帧。
 *
 * 判据只有一条：**服务端自己解不开的，就得客户端给**。
 * 后端的 `LocalMediaStorage.TRANSFORMABLE_EXTENSIONS` 只有 jpg/jpeg/png/gif/bmp/webp，
 * 其余（所有视频 + HEIC/HEIF/DNG）不给封面帧就永远没有缩略图。
 *
 * 不要写成「视频 or heic」——那样会漏掉 DNG，将来后端加了新格式也对不上。
 */
object PosterPolicy {

    fun needsPoster(filename: String): Boolean {
        val extension = filename.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return extension !in MediaConstants.SERVER_THUMBNAILABLE_EXTENSIONS
    }
}
```

- [ ] **Step 5: 写端口与仓储接口**

`domain/port/LocalMediaScanner.kt`：

```kotlin
package com.echoes.album.domain.port

import com.echoes.album.domain.model.backup.LocalAsset

/** 读本机相册。实现在 infrastructure/media 里查 MediaStore。 */
interface LocalMediaScanner {

    /** 按拍摄时间从新到旧返回本机全部图片与视频。新照片先备份，用户感知最快。 */
    suspend fun scan(): List<LocalAsset>
}
```

`domain/port/ContentHasher.kt`：

```kotlin
package com.echoes.album.domain.port

import com.echoes.album.domain.model.backup.HashResult

/** 算内容哈希。 */
interface ContentHasher {

    /**
     * 流式读完 [uri] 指向的文件，一遍同时算出 SHA-256 与准确字节数。
     *
     * 实现必须**流式**：相册里有几 GB 的视频，整个读进内存会当场 OOM。
     *
     * @throws com.echoes.album.common.exception.AppException 文件读不到时抛 `LOCAL_MEDIA_UNREADABLE`
     */
    suspend fun hash(uri: String): HashResult
}
```

`domain/port/PosterExtractor.kt`：

```kotlin
package com.echoes.album.domain.port

import com.echoes.album.domain.model.backup.LocalAsset

/** 生成封面帧。 */
interface PosterExtractor {

    /**
     * 抽一帧并编码成 JPEG 字节。
     *
     * **抽不出来返回 null，不要抛异常**：封面帧只影响缩略图好不好看，
     * 让它把整项上传搞失败是本末倒置——原图必须先传上去。
     */
    suspend fun extract(asset: LocalAsset): ByteArray?
}
```

`domain/port/ByteUploader.kt`：

```kotlin
package com.echoes.album.domain.port

import com.echoes.album.domain.model.backup.UploadSource
import com.echoes.album.domain.model.backup.UploadTarget

/** 把字节直传到签名 URL。字节不经过业务后端。 */
interface ByteUploader {

    /**
     * 按 [target] 的 method / headers 请求 [target] 的 url，body 是 [source] 的裸字节。
     *
     * 实现约定（违反任何一条都会失败或损坏数据）：
     * - **不能**附加 `Authorization` 头，鉴权全靠 URL 上的签名
     * - **不能**用 multipart，对象端点只收裸字节
     * - **不能**做任何压缩、转码、缩放
     * - 必须流式发送并给出准确的 Content-Length
     */
    suspend fun put(target: UploadTarget, source: UploadSource)
}
```

`domain/port/SessionStore.kt`：

```kotlin
package com.echoes.album.domain.port

import com.echoes.album.domain.model.auth.Session
import kotlinx.coroutines.flow.Flow

/**
 * 会话与服务器地址的持久化。
 *
 * 服务器地址放这里而不是编译期常量：自建系统每家部署地址不同，
 * 登录页要能填，装一个包就能给全家用。
 */
interface SessionStore {

    val session: Flow<Session?>

    val serverUrl: Flow<String?>

    /** 同步取当前 token，供 OkHttp 拦截器使用（拦截器是阻塞回调，进不去挂起函数）。 */
    fun currentAccessToken(): String?

    fun currentServerUrl(): String?

    suspend fun save(session: Session)

    suspend fun saveServerUrl(url: String)

    /** 退出登录：丢弃 token 与账号信息。**服务器地址保留**，下次登录不用重填。 */
    suspend fun clearSession()
}
```

`domain/repository/AuthRepository.kt`：

```kotlin
package com.echoes.album.domain.repository

import com.echoes.album.domain.model.auth.Credentials
import com.echoes.album.domain.model.auth.Session

interface AuthRepository {

    /** @throws com.echoes.album.common.exception.AppException 凭据错误时错误码为 `AUTH_1001` */
    suspend fun login(credentials: Credentials): Session

    /** 通知服务端（无状态 JWT 下服务端不做事），失败也不该阻止本地清会话。 */
    suspend fun logout()
}
```

`domain/repository/AccountRepository.kt`：

```kotlin
package com.echoes.album.domain.repository

import com.echoes.album.domain.model.auth.Account

/** 管理员建号。仅 ADMIN 可调，普通用户调会拿到 `COMMON_0403`。 */
interface AccountRepository {

    suspend fun list(): List<Account>

    suspend fun create(username: String, password: String, nickname: String?): Account
}
```

`domain/repository/MediaRepository.kt`：

```kotlin
package com.echoes.album.domain.repository

import com.echoes.album.domain.model.album.AlbumPage
import com.echoes.album.domain.model.backup.CommitCommand
import com.echoes.album.domain.model.backup.UploadTicket

interface MediaRepository {

    /** @param cursor 上一页的 nextCursor，首页传 null */
    suspend fun listPage(cursor: String?, size: Int): AlbumPage

    /**
     * 查缺。
     *
     * @param hashes 一批哈希，**调用方负责保证不超过 [com.echoes.album.common.constants.MediaConstants.SYNC_CHECK_MAX_HASHES]**
     * @return 其中还没备份的那些
     */
    suspend fun findMissing(hashes: List<String>): List<String>

    suspend fun requestUpload(
        contentHash: String,
        filename: String,
        fileSize: Long,
        needPoster: Boolean,
    ): UploadTicket

    /** @return true 表示服务端本来就有这份内容（deduplicated） */
    suspend fun commit(command: CommitCommand): Boolean
}
```

`domain/repository/BackupLedger.kt`：

```kotlin
package com.echoes.album.domain.repository

import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState

/** 本机备份台账。它是「不重复上传」与「续传」的记忆。 */
interface BackupLedger {

    /** 取某用户已记录的全部条目，键是 mediaStoreId。 */
    suspend fun findAll(ownerId: Long): Map<Long, BackupEntry>

    suspend fun upsert(entry: BackupEntry)

    suspend fun updateState(ownerId: Long, mediaStoreId: Long, state: BackupState)

    /** 按哈希批量标记为已备份——查缺回来「不缺」的那些一次性落库。 */
    suspend fun markUploadedByHashes(ownerId: Long, hashes: Collection<String>)
}
```

- [ ] **Step 6: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS（新增 `MediaTypeResolverTest` 3 项、`PosterPolicyTest` 3 项；`ArchitectureTest` 仍全绿）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/domain android/app/src/test/java/com/echoes/album/domain
git commit -m "feat(android): 领域层模型、端口与仓储契约"
```

---

## Task 5: 网络基础设施 —— 信封解包、错误映射、动态地址

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/dto/AuthDto.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/dto/MediaDto.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/api/AuthApi.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/api/UserApi.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/api/MediaApi.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/ApiCall.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/DynamicHostInterceptor.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/AuthInterceptor.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/di/NetworkModule.kt`
- Test: `app/src/test/java/com/echoes/album/infrastructure/remote/ApiCallTest.kt`

**Interfaces:**
- Consumes: `common.result.ApiResponse`、`common.exception.AppException`、`common.exception.ErrorCodeRegistry`、`domain.port.SessionStore`
- Produces:
  - `suspend fun <T> apiCall(block: suspend () -> ApiResponse<T>): T` —— 解信封、失败转 `AppException`、`data` 为 null 时抛 `MALFORMED_RESPONSE`
  - `suspend fun apiCallNoData(block: suspend () -> ApiResponse<Unit>)` —— 不需要 data 的接口
  - Retrofit 接口 `AuthApi` / `UserApi` / `MediaApi`（方法签名见下）
  - Hilt 限定符 `@ApiClient` / `@ObjectClient` 两个 OkHttpClient

- [ ] **Step 1: 写远端 DTO**

`infrastructure/remote/dto/AuthDto.kt`：

```kotlin
package com.echoes.album.infrastructure.remote.dto

import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.model.auth.UserRole
import kotlinx.serialization.Serializable

@Serializable
data class LoginRequestDto(
    val username: String,
    val password: String,
)

@Serializable
data class LoginResponseDto(
    val accessToken: String = "",
    val tokenType: String = "Bearer",
    val expiresIn: Long = 0,
    val user: UserProfileDto? = null,
)

@Serializable
data class UserProfileDto(
    val id: Long = 0,
    val username: String = "",
    val nickname: String? = null,
    val role: String = "USER",
)

@Serializable
data class CreateUserRequestDto(
    val username: String,
    val password: String,
    val nickname: String? = null,
)

fun UserProfileDto.toDomain(): Account = Account(
    id = id,
    username = username,
    nickname = nickname,
    // 认不出的角色一律按最小权限处理，绝不猜成 ADMIN
    role = runCatching { UserRole.valueOf(role) }.getOrDefault(UserRole.USER),
)

fun LoginResponseDto.toDomain(): Session? =
    user?.let { Session(accessToken = accessToken, account = it.toDomain()) }
```

`infrastructure/remote/dto/MediaDto.kt`：

```kotlin
package com.echoes.album.infrastructure.remote.dto

import com.echoes.album.domain.model.album.AlbumPage
import com.echoes.album.domain.model.album.MediaItem
import com.echoes.album.domain.model.album.MediaKind
import com.echoes.album.domain.model.backup.UploadTarget
import com.echoes.album.domain.model.backup.UploadTicket
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
data class SyncCheckRequestDto(val hashes: List<String>)

@Serializable
data class SyncCheckResponseDto(val missing: List<String> = emptyList())

@Serializable
data class UploadTicketRequestDto(
    val contentHash: String,
    val filename: String,
    val fileSize: Long,
    val needPoster: Boolean,
)

@Serializable
data class UploadTargetDto(
    val url: String = "",
    val method: String = "PUT",
    val headers: Map<String, String> = emptyMap(),
    val objectKey: String = "",
    val expiresAt: String? = null,
)

@Serializable
data class UploadTicketResponseDto(
    val alreadyExists: Boolean = false,
    val item: MediaItemDto? = null,
    val upload: UploadTargetDto? = null,
    val posterUpload: UploadTargetDto? = null,
)

@Serializable
data class MediaCommitRequestDto(
    val objectKey: String,
    val contentHash: String,
    val filename: String,
    /** ISO-8601 绝对时刻，如 `2019-05-01T08:30:00Z`。取不到拍摄时间时整个字段不发。 */
    val capturedAt: String? = null,
    val posterObjectKey: String? = null,
)

@Serializable
data class MediaUploadResultDto(
    val item: MediaItemDto? = null,
    val deduplicated: Boolean = false,
)

@Serializable
data class MediaItemDto(
    val id: Long = 0,
    val kind: String = "IMAGE",
    val originalFilename: String = "",
    val contentType: String = "",
    val fileSize: Long = 0,
    val width: Int? = null,
    val height: Int? = null,
    val capturedAt: String = "",
    val contentHash: String = "",
    val originalUrl: String = "",
    val thumbnailUrl: String? = null,
)

@Serializable
data class MediaPageDto(
    val items: List<MediaItemDto> = emptyList(),
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
)

fun MediaItemDto.toDomain(): MediaItem = MediaItem(
    id = id,
    kind = runCatching { MediaKind.valueOf(kind) }.getOrDefault(MediaKind.IMAGE),
    originalFilename = originalFilename,
    contentType = contentType,
    fileSize = fileSize,
    width = width,
    height = height,
    capturedAt = runCatching { Instant.parse(capturedAt) }.getOrDefault(Instant.EPOCH),
    contentHash = contentHash,
    originalUrl = originalUrl,
    thumbnailUrl = thumbnailUrl,
)

fun MediaPageDto.toDomain(): AlbumPage = AlbumPage(
    items = items.map { it.toDomain() },
    nextCursor = nextCursor,
    hasMore = hasMore,
)

fun UploadTargetDto.toDomain(): UploadTarget = UploadTarget(
    url = url,
    method = method,
    headers = headers,
    objectKey = objectKey,
    expiresAt = expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
)

fun UploadTicketResponseDto.toDomain(): UploadTicket = UploadTicket(
    alreadyExists = alreadyExists,
    upload = upload?.toDomain(),
    posterUpload = posterUpload?.toDomain(),
)
```

- [ ] **Step 2: 写 Retrofit 接口**

`infrastructure/remote/api/AuthApi.kt`：

```kotlin
package com.echoes.album.infrastructure.remote.api

import com.echoes.album.common.result.ApiResponse
import com.echoes.album.infrastructure.remote.dto.LoginRequestDto
import com.echoes.album.infrastructure.remote.dto.LoginResponseDto
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequestDto): ApiResponse<LoginResponseDto>

    @POST("api/auth/logout")
    suspend fun logout(): ApiResponse<Unit>
}
```

`infrastructure/remote/api/UserApi.kt`：

```kotlin
package com.echoes.album.infrastructure.remote.api

import com.echoes.album.common.result.ApiResponse
import com.echoes.album.infrastructure.remote.dto.CreateUserRequestDto
import com.echoes.album.infrastructure.remote.dto.UserProfileDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

interface UserApi {

    @GET("api/users/me")
    suspend fun currentUser(): ApiResponse<UserProfileDto>

    @POST("api/users")
    suspend fun createAccount(@Body request: CreateUserRequestDto): ApiResponse<UserProfileDto>

    @GET("api/users")
    suspend fun listAccounts(): ApiResponse<List<UserProfileDto>>
}
```

`infrastructure/remote/api/MediaApi.kt`：

```kotlin
package com.echoes.album.infrastructure.remote.api

import com.echoes.album.common.result.ApiResponse
import com.echoes.album.infrastructure.remote.dto.MediaCommitRequestDto
import com.echoes.album.infrastructure.remote.dto.MediaPageDto
import com.echoes.album.infrastructure.remote.dto.MediaUploadResultDto
import com.echoes.album.infrastructure.remote.dto.SyncCheckRequestDto
import com.echoes.album.infrastructure.remote.dto.SyncCheckResponseDto
import com.echoes.album.infrastructure.remote.dto.UploadTicketRequestDto
import com.echoes.album.infrastructure.remote.dto.UploadTicketResponseDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

interface MediaApi {

    @GET("api/media")
    suspend fun list(
        @Query("cursor") cursor: String?,
        @Query("size") size: Int,
    ): ApiResponse<MediaPageDto>

    @POST("api/media/sync/check")
    suspend fun checkMissing(@Body request: SyncCheckRequestDto): ApiResponse<SyncCheckResponseDto>

    @POST("api/media/uploads")
    suspend fun issueUploadTicket(
        @Body request: UploadTicketRequestDto,
    ): ApiResponse<UploadTicketResponseDto>

    @POST("api/media")
    suspend fun commit(@Body request: MediaCommitRequestDto): ApiResponse<MediaUploadResultDto>
}
```

- [ ] **Step 3: 写信封解包的失败测试**

`app/src/test/java/com/echoes/album/infrastructure/remote/ApiCallTest.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.error.AuthErrorCode
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.common.result.ApiResponse
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ApiCallTest {

    @Test
    fun `成功时返回 data`() = runTest {
        val result = apiCall { ApiResponse(success = true, code = "OK", message = "success", data = 42) }
        assertEquals(42, result)
    }

    @Test
    fun `业务失败时按 code 抛对应的 AppException`() = runTest {
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                apiCall {
                    ApiResponse<Int>(success = false, code = "AUTH_1001", message = "用户名或密码不正确")
                }
            }
        }
        assertEquals(AuthErrorCode.BAD_CREDENTIALS, ex.errorCode)
        assertEquals("用户名或密码不正确", ex.message)
    }

    @Test
    fun `成功但 data 缺失时抛 MALFORMED_RESPONSE`() = runTest {
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                apiCall { ApiResponse<Int>(success = true, code = "OK", message = "success", data = null) }
            }
        }
        assertEquals(CommonErrorCode.MALFORMED_RESPONSE, ex.errorCode)
    }

    @Test
    fun `网络异常转成 NETWORK_UNAVAILABLE`() = runTest {
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                apiCall<Int> { throw IOException("connection refused") }
            }
        }
        assertEquals(CommonErrorCode.NETWORK_UNAVAILABLE, ex.errorCode)
    }

    @Test
    fun `HTTP 错误体里的业务码也要解出来`() = runTest {
        val body = """{"success":false,"code":"MEDIA_4001","message":"不支持的文件类型"}"""
            .toResponseBody("application/json".toMediaType())
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                apiCall<Int> { throw HttpException(Response.error<Int>(415, body)) }
            }
        }
        assertEquals("MEDIA_4001", ex.errorCode.code)
    }

    @Test
    fun `HTTP 错误体解不开时按状态码兜底`() = runTest {
        val body = "<html>502 Bad Gateway</html>".toResponseBody("text/html".toMediaType())
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                apiCall<Int> { throw HttpException(Response.error<Int>(502, body)) }
            }
        }
        assertEquals(CommonErrorCode.INTERNAL_ERROR, ex.errorCode)
    }
}
```

- [ ] **Step 4: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*ApiCallTest"`
Expected: FAIL，`Unresolved reference: apiCall`

- [ ] **Step 5: 写实现**

`infrastructure/remote/ApiCall.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.common.exception.ErrorCodeRegistry
import com.echoes.album.common.result.ApiResponse
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

/**
 * 统一信封解包。**所有仓储实现调接口都要经过它**，不要各自 if (success)。
 *
 * 三件事：
 * 1. 成功且 data 有值 → 返回 data
 * 2. 业务失败 → 抛 [AppException]，错误码取响应里的 `code`，提示语取响应里的 `message`
 *    （用服务端的 message 而不是本地枚举的：服务端改了提示语，老客户端也能跟着变）
 * 3. 网络异常 / HTTP 非 2xx → 同样转成 [AppException]，上层只需要 catch 一种异常
 */
private val errorBodyJson = Json { ignoreUnknownKeys = true }

suspend fun <T> apiCall(block: suspend () -> ApiResponse<T>): T {
    val response = runCatching { block() }.getOrElse { throw it.toAppException() }
    if (!response.isSuccess) {
        throw AppException(
            errorCode = ErrorCodeRegistry.resolve(response.code),
            message = response.message.ifBlank { ErrorCodeRegistry.resolve(response.code).message },
        )
    }
    return response.data ?: throw AppException(CommonErrorCode.MALFORMED_RESPONSE)
}

/** 给没有 data 的接口用（如 logout）。 */
suspend fun apiCallNoData(block: suspend () -> ApiResponse<Unit>) {
    val response = runCatching { block() }.getOrElse { throw it.toAppException() }
    if (!response.isSuccess) {
        throw AppException(
            errorCode = ErrorCodeRegistry.resolve(response.code),
            message = response.message.ifBlank { ErrorCodeRegistry.resolve(response.code).message },
        )
    }
}

private fun Throwable.toAppException(): AppException = when (this) {
    is AppException -> this
    is IOException -> AppException(CommonErrorCode.NETWORK_UNAVAILABLE, cause = this)
    is HttpException -> toAppException()
    else -> AppException(CommonErrorCode.INTERNAL_ERROR, cause = this)
}

/**
 * HTTP 非 2xx。后端**失败时也返回统一信封**，所以先试着从错误体里读业务码；
 * 读不出来（网关吐的 HTML、连接被中间设备劫持）才按状态码兜底。
 */
private fun HttpException.toAppException(): AppException {
    val raw = runCatching { response()?.errorBody()?.string() }.getOrNull()
    val envelope = raw
        ?.let { runCatching { errorBodyJson.decodeFromString<ApiResponse<Unit>>(it) }.getOrNull() }
    if (envelope != null && envelope.code.isNotBlank()) {
        val errorCode = ErrorCodeRegistry.resolve(envelope.code)
        return AppException(errorCode, envelope.message.ifBlank { errorCode.message })
    }
    val fallback = when (code()) {
        400 -> CommonErrorCode.INVALID_PARAM
        401 -> CommonErrorCode.UNAUTHORIZED
        403 -> CommonErrorCode.FORBIDDEN
        404 -> CommonErrorCode.NOT_FOUND
        409 -> CommonErrorCode.CONFLICT
        else -> CommonErrorCode.INTERNAL_ERROR
    }
    return AppException(fallback, cause = this)
}
```

`infrastructure/remote/DynamicHostInterceptor.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.port.SessionStore
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把请求打到用户在登录页填的服务器地址上。
 *
 * Retrofit 的 baseUrl 必须在构造时给死，而我们的地址是运行期才知道的，
 * 所以 baseUrl 填一个占位值，真实 host / port / scheme 在这里换掉。
 */
@Singleton
class DynamicHostInterceptor @Inject constructor(
    private val sessionStore: SessionStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val configured = sessionStore.currentServerUrl()
            ?: throw AppException(CommonErrorCode.NETWORK_UNAVAILABLE, "尚未设置服务器地址")
        val base = configured.toHttpUrlOrNull()
            ?: throw AppException(CommonErrorCode.NETWORK_UNAVAILABLE, "服务器地址格式不正确")

        val request = chain.request()
        val rebuilt = request.url.newBuilder()
            .scheme(base.scheme)
            .host(base.host)
            .port(base.port)
            .build()
        return chain.proceed(request.newBuilder().url(rebuilt).build())
    }
}
```

`infrastructure/remote/AuthInterceptor.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.constants.ApiConstants
import com.echoes.album.domain.port.SessionStore
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 给 `/api/**` 带上 `Authorization: Bearer <token>`。
 *
 * **只装在 API 客户端上，不装在对象客户端上**：签名 URL 的鉴权是 URL 上的 sig，
 * 那条链路（换成 OSS 之后）根本没有本服务的过滤器，带 token 毫无意义。
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val sessionStore: SessionStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val token = sessionStore.currentAccessToken()
        val request = if (token.isNullOrBlank()) {
            chain.request()
        } else {
            chain.request().newBuilder()
                .header(ApiConstants.AUTH_HEADER, "${ApiConstants.TOKEN_TYPE} $token")
                .build()
        }
        return chain.proceed(request)
    }
}
```

`infrastructure/di/NetworkModule.kt`：

```kotlin
package com.echoes.album.infrastructure.di

import com.echoes.album.common.result.ApiResponse
import com.echoes.album.infrastructure.remote.AuthInterceptor
import com.echoes.album.infrastructure.remote.DynamicHostInterceptor
import com.echoes.album.infrastructure.remote.api.AuthApi
import com.echoes.album.infrastructure.remote.api.MediaApi
import com.echoes.album.infrastructure.remote.api.UserApi
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/** 带 JWT 的客户端，只用于 `/api/**`。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApiClient

/** 不带 JWT 的客户端，用于签名 URL 的直传与直读。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ObjectClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /** 占位 baseUrl，真实地址由 DynamicHostInterceptor 换掉。 */
    private const val PLACEHOLDER_BASE_URL = "http://localhost/"

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        // 后端配了 non_null，null 字段整个不出现，必须容忍缺失
        explicitNulls = false
        encodeDefaults = false
    }

    @Provides
    @Singleton
    @ApiClient
    fun provideApiClient(
        dynamicHostInterceptor: DynamicHostInterceptor,
        authInterceptor: AuthInterceptor,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(dynamicHostInterceptor)
        .addInterceptor(authInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 直传/直读用的客户端。
     *
     * 超时给得很长：几 GB 的视频在弱网下传十几分钟很正常，
     * 用 API 客户端那套 30 秒读超时会把大视频全部拖死。
     */
    @Provides
    @Singleton
    @ObjectClient
    fun provideObjectClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.MINUTES)
        .readTimeout(5, TimeUnit.MINUTES)
        .retryOnConnectionFailure(true)
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(@ApiClient client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(PLACEHOLDER_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideAuthApi(retrofit: Retrofit): AuthApi = retrofit.create(AuthApi::class.java)

    @Provides
    @Singleton
    fun provideUserApi(retrofit: Retrofit): UserApi = retrofit.create(UserApi::class.java)

    @Provides
    @Singleton
    fun provideMediaApi(retrofit: Retrofit): MediaApi = retrofit.create(MediaApi::class.java)
}
```

> 注：`ApiResponse<T>` 是泛型 `@Serializable` 类，kotlinx.serialization 能直接处理 Retrofit 的泛型返回类型，无需自定义 CallAdapter。

- [ ] **Step 6: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*ApiCallTest"`
Expected: PASS（6 项）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/infrastructure android/app/src/test/java/com/echoes/album/infrastructure
git commit -m "feat(android): 网络基础设施与统一错误映射"
```

---

## Task 6: 会话存储与认证仓储

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/session/DataStoreSessionStore.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/AuthRepositoryImpl.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/AccountRepositoryImpl.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/di/RepositoryModule.kt`
- Create: `app/src/main/java/com/echoes/album/application/auth/LoginUseCase.kt`
- Create: `app/src/main/java/com/echoes/album/application/auth/LogoutUseCase.kt`
- Create: `app/src/main/java/com/echoes/album/application/auth/ObserveSessionUseCase.kt`
- Test: `app/src/test/java/com/echoes/album/application/auth/LoginUseCaseTest.kt`

**Interfaces:**
- Consumes: `SessionStore`、`AuthRepository`、`apiCall`、`UsernameValidator`、`PasswordValidator`
- Produces:
  - `class LoginUseCase { suspend operator fun invoke(serverUrl: String, username: String, password: String): Session }`
  - `class LogoutUseCase { suspend operator fun invoke() }`
  - `class ObserveSessionUseCase { operator fun invoke(): Flow<Session?> }`
  - Hilt 绑定：`SessionStore`→`DataStoreSessionStore`，`AuthRepository`→`AuthRepositoryImpl`，`AccountRepository`→`AccountRepositoryImpl`

- [ ] **Step 1: 写 LoginUseCase 的失败测试**

`app/src/test/java/com/echoes/album/application/auth/LoginUseCaseTest.kt`：

```kotlin
package com.echoes.album.application.auth

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.Credentials
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.model.auth.UserRole
import com.echoes.album.domain.port.SessionStore
import com.echoes.album.domain.repository.AuthRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LoginUseCaseTest {

    private val authRepository = mockk<AuthRepository>(relaxed = true)
    private val sessionStore = mockk<SessionStore>(relaxed = true)
    private val useCase = LoginUseCase(authRepository, sessionStore)

    private val session = Session(
        accessToken = "token-abc",
        account = Account(id = 7, username = "mama", nickname = "妈妈", role = UserRole.USER),
    )

    @Test
    fun `登录成功后先存地址再存会话`() = runTest {
        coEvery { authRepository.login(any()) } returns session

        val result = useCase("http://192.168.1.9:8080", "mama", "secret123")

        assertEquals(session, result)
        // 顺序不能反：地址没落库时 DynamicHostInterceptor 拿不到 host，请求发不出去
        coVerifyOrder {
            sessionStore.saveServerUrl("http://192.168.1.9:8080")
            authRepository.login(Credentials("mama", "secret123"))
            sessionStore.save(session)
        }
    }

    @Test
    fun `地址末尾斜杠被归一掉`() = runTest {
        coEvery { authRepository.login(any()) } returns session

        useCase("http://192.168.1.9:8080/", "mama", "secret123")

        coVerify { sessionStore.saveServerUrl("http://192.168.1.9:8080") }
    }

    @Test
    fun `没写协议时补上 http`() = runTest {
        coEvery { authRepository.login(any()) } returns session

        useCase("192.168.1.9:8080", "mama", "secret123")

        coVerify { sessionStore.saveServerUrl("http://192.168.1.9:8080") }
    }

    @Test
    fun `用户名不合规时本地就拒绝，不发请求`() = runTest {
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { useCase("http://h:8080", "ab", "secret123") }
        }
        assertEquals(CommonErrorCode.INVALID_PARAM, ex.errorCode)
        coVerify(exactly = 0) { authRepository.login(any()) }
    }

    @Test
    fun `密码太短时本地就拒绝`() = runTest {
        assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { useCase("http://h:8080", "mama", "123") }
        }
        coVerify(exactly = 0) { authRepository.login(any()) }
    }

    @Test
    fun `服务器地址为空时拒绝`() = runTest {
        assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { useCase("  ", "mama", "secret123") }
        }
        coVerify(exactly = 0) { authRepository.login(any()) }
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*LoginUseCaseTest"`
Expected: FAIL，`Unresolved reference: LoginUseCase`

- [ ] **Step 3: 写用例**

`application/auth/LoginUseCase.kt`：

```kotlin
package com.echoes.album.application.auth

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.common.validation.PasswordValidator
import com.echoes.album.common.validation.UsernameValidator
import com.echoes.album.domain.model.auth.Credentials
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.port.SessionStore
import com.echoes.album.domain.repository.AuthRepository
import javax.inject.Inject

/**
 * 登录：归一化服务器地址 → 本地校验 → 请求 → 存会话。
 *
 * 存地址必须在请求之前：`DynamicHostInterceptor` 从 `SessionStore` 读 host，
 * 顺序反了第一次登录必然发不出去。
 */
class LoginUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val sessionStore: SessionStore,
) {

    suspend operator fun invoke(serverUrl: String, username: String, password: String): Session {
        val normalizedUrl = normalizeServerUrl(serverUrl)
        if (!UsernameValidator.isValid(username)) {
            throw AppException(CommonErrorCode.INVALID_PARAM, "用户名为 4-20 位字母、数字或下划线")
        }
        if (!PasswordValidator.isValid(password)) {
            throw AppException(CommonErrorCode.INVALID_PARAM, "密码长度需在 6-64 位之间")
        }

        sessionStore.saveServerUrl(normalizedUrl)
        val session = authRepository.login(Credentials(username, password))
        sessionStore.save(session)
        return session
    }

    /** 用户手输的地址：可能少协议、可能多个尾斜杠，统一成 `scheme://host[:port]`。 */
    private fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            throw AppException(CommonErrorCode.INVALID_PARAM, "请填写服务器地址")
        }
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }
}
```

`application/auth/LogoutUseCase.kt`：

```kotlin
package com.echoes.album.application.auth

import com.echoes.album.domain.port.SessionStore
import com.echoes.album.domain.repository.AuthRepository
import javax.inject.Inject

/**
 * 退出登录。
 *
 * 通知服务端失败也照样清本地：无状态 JWT 下真正的退出就是客户端丢弃 token，
 * 断网时点了退出却退不掉，用户只会觉得 App 坏了。
 */
class LogoutUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val sessionStore: SessionStore,
) {

    suspend operator fun invoke() {
        runCatching { authRepository.logout() }
        sessionStore.clearSession()
    }
}
```

`application/auth/ObserveSessionUseCase.kt`：

```kotlin
package com.echoes.album.application.auth

import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.port.SessionStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** 观察登录态。会话被清（主动退出或 401）时下游自动跳回登录页。 */
class ObserveSessionUseCase @Inject constructor(
    private val sessionStore: SessionStore,
) {
    operator fun invoke(): Flow<Session?> = sessionStore.session
}
```

- [ ] **Step 4: 写会话存储与仓储实现**

`infrastructure/session/DataStoreSessionStore.kt`：

```kotlin
package com.echoes.album.infrastructure.session

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.model.auth.UserRole
import com.echoes.album.domain.port.SessionStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val Context.sessionDataStore by preferencesDataStore(name = "echoes_session")

/**
 * 会话落 DataStore。
 *
 * `currentAccessToken` / `currentServerUrl` 是阻塞读：OkHttp 拦截器是同步回调，
 * 进不去挂起函数。DataStore 的读走内存缓存，这里的阻塞在实践中是纳秒级。
 */
@Singleton
class DataStoreSessionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : SessionStore {

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val SERVER_URL = stringPreferencesKey("server_url")
        val USER_ID = longPreferencesKey("user_id")
        val USERNAME = stringPreferencesKey("username")
        val NICKNAME = stringPreferencesKey("nickname")
        val ROLE = stringPreferencesKey("role")
    }

    override val session: Flow<Session?> =
        context.sessionDataStore.data.map { it.toSession() }

    override val serverUrl: Flow<String?> =
        context.sessionDataStore.data.map { it[Keys.SERVER_URL] }

    override fun currentAccessToken(): String? =
        runBlocking { context.sessionDataStore.data.first()[Keys.ACCESS_TOKEN] }

    override fun currentServerUrl(): String? =
        runBlocking { context.sessionDataStore.data.first()[Keys.SERVER_URL] }

    override suspend fun save(session: Session) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = session.accessToken
            prefs[Keys.USER_ID] = session.account.id
            prefs[Keys.USERNAME] = session.account.username
            prefs[Keys.ROLE] = session.account.role.name
            session.account.nickname?.let { prefs[Keys.NICKNAME] = it }
                ?: prefs.remove(Keys.NICKNAME)
        }
    }

    override suspend fun saveServerUrl(url: String) {
        context.sessionDataStore.edit { it[Keys.SERVER_URL] = url }
    }

    /** 只清会话，**保留服务器地址**——下次登录不用让用户再敲一遍 IP。 */
    override suspend fun clearSession() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.USER_ID)
            prefs.remove(Keys.USERNAME)
            prefs.remove(Keys.NICKNAME)
            prefs.remove(Keys.ROLE)
        }
    }

    private fun Preferences.toSession(): Session? {
        val token = this[Keys.ACCESS_TOKEN] ?: return null
        val id = this[Keys.USER_ID] ?: return null
        val username = this[Keys.USERNAME] ?: return null
        val role = runCatching { UserRole.valueOf(this[Keys.ROLE] ?: "") }
            .getOrDefault(UserRole.USER)
        return Session(token, Account(id, username, this[Keys.NICKNAME], role))
    }
}
```

`infrastructure/remote/AuthRepositoryImpl.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.auth.Credentials
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.repository.AuthRepository
import com.echoes.album.infrastructure.remote.api.AuthApi
import com.echoes.album.infrastructure.remote.dto.LoginRequestDto
import com.echoes.album.infrastructure.remote.dto.toDomain
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val authApi: AuthApi,
) : AuthRepository {

    override suspend fun login(credentials: Credentials): Session {
        val dto = apiCall { authApi.login(LoginRequestDto(credentials.username, credentials.password)) }
        return dto.toDomain() ?: throw AppException(CommonErrorCode.MALFORMED_RESPONSE)
    }

    override suspend fun logout() {
        apiCallNoData { authApi.logout() }
    }
}
```

`infrastructure/remote/AccountRepositoryImpl.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.repository.AccountRepository
import com.echoes.album.infrastructure.remote.api.UserApi
import com.echoes.album.infrastructure.remote.dto.CreateUserRequestDto
import com.echoes.album.infrastructure.remote.dto.toDomain
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountRepositoryImpl @Inject constructor(
    private val userApi: UserApi,
) : AccountRepository {

    override suspend fun list(): List<Account> =
        apiCall { userApi.listAccounts() }.map { it.toDomain() }

    override suspend fun create(username: String, password: String, nickname: String?): Account =
        apiCall {
            userApi.createAccount(
                CreateUserRequestDto(username, password, nickname?.takeIf { it.isNotBlank() }),
            )
        }.toDomain()
}
```

`infrastructure/di/RepositoryModule.kt`：

```kotlin
package com.echoes.album.infrastructure.di

import com.echoes.album.domain.port.SessionStore
import com.echoes.album.domain.repository.AccountRepository
import com.echoes.album.domain.repository.AuthRepository
import com.echoes.album.infrastructure.remote.AccountRepositoryImpl
import com.echoes.album.infrastructure.remote.AuthRepositoryImpl
import com.echoes.album.infrastructure.session.DataStoreSessionStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindSessionStore(impl: DataStoreSessionStore): SessionStore

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindAccountRepository(impl: AccountRepositoryImpl): AccountRepository
}
```

- [ ] **Step 5: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*LoginUseCaseTest"`
Expected: PASS（6 项）

- [ ] **Step 6: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/{application,infrastructure} android/app/src/test/java/com/echoes/album/application
git commit -m "feat(android): 会话存储与登录/退出用例"
```

---

## Task 7: 登录页与导航骨架

**Files:**
- Create: `app/src/main/java/com/echoes/album/ui/login/LoginViewModel.kt`
- Create: `app/src/main/java/com/echoes/album/ui/login/LoginScreen.kt`
- Create: `app/src/main/java/com/echoes/album/ui/navigation/Route.kt`
- Create: `app/src/main/java/com/echoes/album/ui/navigation/EchoesNavHost.kt`
- Modify: `app/src/main/java/com/echoes/album/MainActivity.kt`
- Test: `app/src/test/java/com/echoes/album/ui/login/LoginViewModelTest.kt`

**Interfaces:**
- Consumes: `LoginUseCase`、`ObserveSessionUseCase`、`SessionStore.serverUrl`、`EchoesTheme`
- Produces:
  - `data class LoginUiState(serverUrl, username, password, submitting, errorMessage)`
  - `class LoginViewModel { val uiState: StateFlow<LoginUiState>; fun onServerUrlChange/onUsernameChange/onPasswordChange/submit(onSuccess) }`
  - `object Route { const val LOGIN; const val ALBUM; const val ACCOUNTS; fun viewer(index: Int): String; const val VIEWER_PATTERN; const val VIEWER_ARG_INDEX }`
  - `@Composable fun EchoesNavHost()`

- [ ] **Step 1: 写 ViewModel 的失败测试**

`app/src/test/java/com/echoes/album/ui/login/LoginViewModelTest.kt`：

```kotlin
package com.echoes.album.ui.login

import app.cash.turbine.test
import com.echoes.album.application.auth.LoginUseCase
import com.echoes.album.common.error.AuthErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.model.auth.UserRole
import com.echoes.album.domain.port.SessionStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoginViewModelTest {

    private val loginUseCase = mockk<LoginUseCase>()
    private val sessionStore = mockk<SessionStore>()
    private val dispatcher = StandardTestDispatcher()

    private val session = Session(
        "t", Account(1, "mama", null, UserRole.USER),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { sessionStore.serverUrl } returns flowOf("http://192.168.1.9:8080")
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `进入页面时回填上次用过的服务器地址`() = runTest {
        val viewModel = LoginViewModel(loginUseCase, sessionStore)
        viewModel.uiState.test {
            skipItems(1)
            assertEquals("http://192.168.1.9:8080", awaitItem().serverUrl)
        }
    }

    @Test
    fun `登录成功回调 onSuccess`() = runTest {
        coEvery { loginUseCase(any(), any(), any()) } returns session
        val viewModel = LoginViewModel(loginUseCase, sessionStore)
        var succeeded = false

        viewModel.onUsernameChange("mama")
        viewModel.onPasswordChange("secret123")
        viewModel.submit { succeeded = true }
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(succeeded)
        assertFalse(viewModel.uiState.value.submitting)
    }

    @Test
    fun `登录失败时把服务端提示语放进 state 且不回调`() = runTest {
        coEvery { loginUseCase(any(), any(), any()) } throws
            AppException(AuthErrorCode.BAD_CREDENTIALS)
        val viewModel = LoginViewModel(loginUseCase, sessionStore)
        var succeeded = false

        viewModel.onUsernameChange("mama")
        viewModel.onPasswordChange("wrongpass")
        viewModel.submit { succeeded = true }
        dispatcher.scheduler.advanceUntilIdle()

        assertFalse(succeeded)
        assertEquals("用户名或密码不正确", viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.submitting)
    }

    @Test
    fun `再次输入时清掉上一次的错误提示`() = runTest {
        coEvery { loginUseCase(any(), any(), any()) } throws
            AppException(AuthErrorCode.BAD_CREDENTIALS)
        val viewModel = LoginViewModel(loginUseCase, sessionStore)
        viewModel.onUsernameChange("mama")
        viewModel.onPasswordChange("wrongpass")
        viewModel.submit { }
        dispatcher.scheduler.advanceUntilIdle()

        viewModel.onPasswordChange("secret123")

        assertEquals(null, viewModel.uiState.value.errorMessage)
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*LoginViewModelTest"`
Expected: FAIL，`Unresolved reference: LoginViewModel`

- [ ] **Step 3: 写 ViewModel**

`ui/login/LoginViewModel.kt`：

```kotlin
package com.echoes.album.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echoes.album.application.auth.LoginUseCase
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.port.SessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val submitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val canSubmit: Boolean
        get() = !submitting && serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val loginUseCase: LoginUseCase,
    private val sessionStore: SessionStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        // 回填上次用过的地址：家里只有一台服务器，不该让用户每次重装都背 IP
        viewModelScope.launch {
            sessionStore.serverUrl.first()?.let { url ->
                _uiState.update { it.copy(serverUrl = url) }
            }
        }
    }

    fun onServerUrlChange(value: String) =
        _uiState.update { it.copy(serverUrl = value, errorMessage = null) }

    fun onUsernameChange(value: String) =
        _uiState.update { it.copy(username = value, errorMessage = null) }

    fun onPasswordChange(value: String) =
        _uiState.update { it.copy(password = value, errorMessage = null) }

    fun submit(onSuccess: () -> Unit) {
        val state = _uiState.value
        if (state.submitting) return
        _uiState.update { it.copy(submitting = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching { loginUseCase(state.serverUrl, state.username.trim(), state.password) }
                .onSuccess {
                    _uiState.update { it.copy(submitting = false) }
                    onSuccess()
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            submitting = false,
                            errorMessage = (error as? AppException)?.message ?: "登录失败，请稍后重试",
                        )
                    }
                }
        }
    }
}
```

- [ ] **Step 4: 写登录页（抖音风格）**

`ui/login/LoginScreen.kt`：

```kotlin
package com.echoes.album.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echoes.album.ui.theme.EchoesColors

/**
 * 登录页。抖音式的极简表单：纯黑背景、大标题、三个下划线输入框、一颗红色胶囊按钮。
 *
 * 服务器地址放在最上面且默认回填——自建系统这一项是必填的，藏进「高级设置」只会让家人打不开。
 */
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EchoesColors.Background)
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "时光",
            color = EchoesColors.TextPrimary,
            style = androidx.compose.material3.MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "你的照片，存在你自己的服务器上",
            color = EchoesColors.TextSecondary,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(40.dp))

        EchoesTextField(
            value = state.serverUrl,
            onValueChange = viewModel::onServerUrlChange,
            label = "服务器地址",
            placeholder = "http://192.168.1.9:8080",
            keyboardType = KeyboardType.Uri,
        )
        Spacer(Modifier.height(16.dp))
        EchoesTextField(
            value = state.username,
            onValueChange = viewModel::onUsernameChange,
            label = "用户名",
            placeholder = "4-20 位字母、数字或下划线",
            keyboardType = KeyboardType.Ascii,
        )
        Spacer(Modifier.height(16.dp))
        EchoesTextField(
            value = state.password,
            onValueChange = viewModel::onPasswordChange,
            label = "密码",
            placeholder = "",
            keyboardType = KeyboardType.Password,
            isPassword = true,
            imeAction = ImeAction.Done,
        )

        Spacer(Modifier.height(12.dp))
        Box(Modifier.height(20.dp)) {
            state.errorMessage?.let {
                Text(
                    text = it,
                    color = EchoesColors.Accent,
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { viewModel.submit(onLoggedIn) },
            enabled = state.canSubmit,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = androidx.compose.material3.MaterialTheme.shapes.small,
            colors = ButtonDefaults.buttonColors(
                containerColor = EchoesColors.Accent,
                contentColor = EchoesColors.TextPrimary,
                disabledContainerColor = EchoesColors.Accent.copy(alpha = 0.4f),
                disabledContentColor = EchoesColors.TextDisabled,
            ),
        ) {
            if (state.submitting) {
                CircularProgressIndicator(
                    modifier = Modifier.height(20.dp),
                    color = EchoesColors.TextPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Text("登录", style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun EchoesTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(placeholder, color = EchoesColors.TextDisabled) },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = EchoesColors.TextPrimary,
            unfocusedTextColor = EchoesColors.TextPrimary,
            focusedContainerColor = EchoesColors.Surface,
            unfocusedContainerColor = EchoesColors.Surface,
            focusedBorderColor = EchoesColors.Accent,
            unfocusedBorderColor = EchoesColors.Divider,
            focusedLabelColor = EchoesColors.Accent,
            unfocusedLabelColor = EchoesColors.TextSecondary,
            cursorColor = EchoesColors.Accent,
        ),
    )
}
```

- [ ] **Step 5: 写导航与 Activity**

`ui/navigation/Route.kt`：

```kotlin
package com.echoes.album.ui.navigation

object Route {
    const val LOGIN = "login"
    const val ALBUM = "album"
    const val ACCOUNTS = "accounts"

    const val VIEWER_ARG_INDEX = "index"
    const val VIEWER_PATTERN = "viewer/{$VIEWER_ARG_INDEX}"

    fun viewer(index: Int): String = "viewer/$index"
}
```

`ui/navigation/EchoesNavHost.kt`（`AlbumScreen` / `ViewerScreen` / `AccountScreen` 在 Task 8、9、14 补上；先只放登录与相册两条，后续任务往里加）：

```kotlin
package com.echoes.album.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.echoes.album.ui.album.AlbumScreen
import com.echoes.album.ui.album.AlbumViewModel
import com.echoes.album.ui.login.LoginScreen

/**
 * 全应用导航。
 *
 * `AlbumViewModel` 挂在 album 这个导航目的地上、并被 viewer 复用（`hiltViewModel(albumEntry)`），
 * 这样大图页与网格共享同一份已加载列表——否则进大图要重新拉一次分页，
 * 「左右滑动切换」到边界时也没法接着往下取。
 */
@Composable
fun EchoesNavHost(isLoggedIn: Boolean) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = if (isLoggedIn) Route.ALBUM else Route.LOGIN,
    ) {
        composable(Route.LOGIN) {
            LoginScreen(
                onLoggedIn = {
                    navController.navigate(Route.ALBUM) {
                        popUpTo(Route.LOGIN) { inclusive = true }
                    }
                },
            )
        }

        composable(Route.ALBUM) { entry ->
            val viewModel: AlbumViewModel = hiltViewModel(entry)
            AlbumScreen(
                viewModel = viewModel,
                onOpenItem = { index -> navController.navigate(Route.viewer(index)) },
                onOpenAccounts = { navController.navigate(Route.ACCOUNTS) },
                onLoggedOut = {
                    navController.navigate(Route.LOGIN) {
                        popUpTo(0) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Route.VIEWER_PATTERN,
            arguments = listOf(navArgument(Route.VIEWER_ARG_INDEX) { type = NavType.IntType }),
        ) { entry ->
            val albumEntry = remember(entry) { navController.getBackStackEntry(Route.ALBUM) }
            val viewModel: AlbumViewModel = hiltViewModel(albumEntry)
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            com.echoes.album.ui.viewer.ViewerScreen(
                items = state.items,
                initialIndex = entry.arguments?.getInt(Route.VIEWER_ARG_INDEX) ?: 0,
                onNearEnd = viewModel::loadNextPage,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.ACCOUNTS) {
            com.echoes.album.ui.account.AccountScreen(onBack = navController::popBackStack)
        }
    }
}
```

> 上面用到的 `remember` 需要 `import androidx.compose.runtime.remember`。

`MainActivity.kt` 改为：

```kotlin
package com.echoes.album

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echoes.album.application.auth.ObserveSessionUseCase
import com.echoes.album.ui.navigation.EchoesNavHost
import com.echoes.album.ui.theme.EchoesTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var observeSession: ObserveSessionUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EchoesTheme {
                val loggedIn by observeSession()
                    .map { it != null }
                    .collectAsStateWithLifecycle(initialValue = false)
                EchoesNavHost(isLoggedIn = loggedIn)
            }
        }
    }
}
```

- [ ] **Step 6: 跑测试与编译**

Run: `./gradlew :app:testDebugUnitTest --tests "*LoginViewModelTest"`
Expected: PASS（4 项）

（此时 `AlbumScreen` / `ViewerScreen` / `AccountScreen` 尚不存在，`compileDebugKotlin` 会失败——这是预期的，Task 8、9、14 补齐后再整体编译。若希望本任务独立可编译，先把这三处替换成空的 `@Composable fun` 占位，在对应任务里换成真实实现。）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/ui android/app/src/main/java/com/echoes/album/MainActivity.kt android/app/src/test/java/com/echoes/album/ui
git commit -m "feat(android): 登录页与导航骨架"
```

---

## Task 8: 相册网格

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/MediaRepositoryImpl.kt`
- Create: `app/src/main/java/com/echoes/album/application/album/LoadAlbumPageUseCase.kt`
- Create: `app/src/main/java/com/echoes/album/ui/album/AlbumViewModel.kt`
- Create: `app/src/main/java/com/echoes/album/ui/album/AlbumScreen.kt`
- Create: `app/src/main/java/com/echoes/album/ui/album/MediaCell.kt`
- Create: `app/src/main/java/com/echoes/album/ui/SignedUrlImage.kt`
- Modify: `app/src/main/java/com/echoes/album/infrastructure/di/RepositoryModule.kt`（绑定 `MediaRepository`）
- Test: `app/src/test/java/com/echoes/album/ui/album/AlbumViewModelTest.kt`

**Interfaces:**
- Consumes: `MediaApi`、`apiCall`、`AlbumPage`、`ApiConstants.ALBUM_PAGE_SIZE`、`LogoutUseCase`、`ObserveSessionUseCase`
- Produces:
  - `class LoadAlbumPageUseCase { suspend operator fun invoke(cursor: String?): AlbumPage }`
  - `data class AlbumUiState(items: List<MediaItem>, loading: Boolean, refreshing: Boolean, errorMessage: String?, hasMore: Boolean, isAdmin: Boolean)`
  - `class AlbumViewModel { val uiState: StateFlow<AlbumUiState>; fun refresh(); fun loadNextPage(); fun logout(onDone: () -> Unit) }`
  - `@Composable fun AlbumScreen(viewModel, onOpenItem: (Int) -> Unit, onOpenAccounts: () -> Unit, onLoggedOut: () -> Unit)`
  - `@Composable fun SignedUrlImage(url: String?, contentDescription: String?, modifier: Modifier, contentScale: ContentScale)`

- [ ] **Step 1: 写 ViewModel 的失败测试**

`app/src/test/java/com/echoes/album/ui/album/AlbumViewModelTest.kt`：

```kotlin
package com.echoes.album.ui.album

import com.echoes.album.application.album.LoadAlbumPageUseCase
import com.echoes.album.application.auth.LogoutUseCase
import com.echoes.album.application.auth.ObserveSessionUseCase
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.album.AlbumPage
import com.echoes.album.domain.model.album.MediaItem
import com.echoes.album.domain.model.album.MediaKind
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.Session
import com.echoes.album.domain.model.auth.UserRole
import com.echoes.album.infrastructure.work.BackupScheduler
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class AlbumViewModelTest {

    private val loadAlbumPage = mockk<LoadAlbumPageUseCase>()
    private val logoutUseCase = mockk<LogoutUseCase>(relaxed = true)
    private val observeSession = mockk<ObserveSessionUseCase>()
    private val backupScheduler = mockk<BackupScheduler>(relaxed = true)
    private val dispatcher = StandardTestDispatcher()

    private fun item(id: Long) = MediaItem(
        id = id, kind = MediaKind.IMAGE, originalFilename = "IMG_$id.jpg",
        contentType = "image/jpeg", fileSize = 100, width = 4, height = 3,
        capturedAt = Instant.EPOCH.plusSeconds(id), contentHash = "%064d".format(id),
        originalUrl = "http://h/o/$id", thumbnailUrl = "http://h/t/$id",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { observeSession() } returns flowOf(
            Session("t", Account(1, "mama", null, UserRole.USER)),
        )
        every { backupScheduler.progress } returns flowOf(
            com.echoes.album.domain.model.backup.BackupProgress.Idle,
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun newViewModel() =
        AlbumViewModel(loadAlbumPage, logoutUseCase, observeSession, backupScheduler)

    @Test
    fun `初始化时拉第一页`() = runTest {
        coEvery { loadAlbumPage(null) } returns AlbumPage(listOf(item(2), item(1)), "c1", true)

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(2L, 1L), viewModel.uiState.value.items.map { it.id })
        assertTrue(viewModel.uiState.value.hasMore)
        assertFalse(viewModel.uiState.value.loading)
    }

    @Test
    fun `下一页追加在末尾`() = runTest {
        coEvery { loadAlbumPage(null) } returns AlbumPage(listOf(item(3)), "c1", true)
        coEvery { loadAlbumPage("c1") } returns AlbumPage(listOf(item(2)), null, false)

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.loadNextPage()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(3L, 2L), viewModel.uiState.value.items.map { it.id })
        assertFalse(viewModel.uiState.value.hasMore)
    }

    @Test
    fun `到底之后再调 loadNextPage 不会重复请求`() = runTest {
        coEvery { loadAlbumPage(null) } returns AlbumPage(listOf(item(1)), null, false)

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.loadNextPage()
        viewModel.loadNextPage()
        dispatcher.scheduler.advanceUntilIdle()

        io.mockk.coVerify(exactly = 1) { loadAlbumPage(any()) }
    }

    @Test
    fun `refresh 会丢弃旧列表与游标重新从头拉`() = runTest {
        coEvery { loadAlbumPage(null) } returnsMany listOf(
            AlbumPage(listOf(item(1)), "c1", true),
            AlbumPage(listOf(item(9), item(1)), "c2", true),
        )

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.refresh()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(9L, 1L), viewModel.uiState.value.items.map { it.id })
    }

    @Test
    fun `加载失败时把提示语放进 state`() = runTest {
        coEvery { loadAlbumPage(null) } throws AppException(CommonErrorCode.NETWORK_UNAVAILABLE)

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals("网络连接不可用，请稍后重试", viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.loading)
    }

    @Test
    fun `管理员标记来自会话`() = runTest {
        every { observeSession() } returns flowOf(
            Session("t", Account(1, "admin", null, UserRole.ADMIN)),
        )
        coEvery { loadAlbumPage(null) } returns AlbumPage(emptyList(), null, false)

        val viewModel = newViewModel()
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isAdmin)
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*AlbumViewModelTest"`
Expected: FAIL，`Unresolved reference: AlbumViewModel`

- [ ] **Step 3: 写仓储与用例**

`infrastructure/remote/MediaRepositoryImpl.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import com.echoes.album.common.constants.MediaConstants
import com.echoes.album.domain.model.album.AlbumPage
import com.echoes.album.domain.model.backup.CommitCommand
import com.echoes.album.domain.model.backup.UploadTicket
import com.echoes.album.domain.repository.MediaRepository
import com.echoes.album.infrastructure.remote.api.MediaApi
import com.echoes.album.infrastructure.remote.dto.MediaCommitRequestDto
import com.echoes.album.infrastructure.remote.dto.SyncCheckRequestDto
import com.echoes.album.infrastructure.remote.dto.UploadTicketRequestDto
import com.echoes.album.infrastructure.remote.dto.toDomain
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaRepositoryImpl @Inject constructor(
    private val mediaApi: MediaApi,
) : MediaRepository {

    override suspend fun listPage(cursor: String?, size: Int): AlbumPage =
        apiCall { mediaApi.list(cursor, size) }.toDomain()

    override suspend fun findMissing(hashes: List<String>): List<String> {
        require(hashes.size <= MediaConstants.SYNC_CHECK_MAX_HASHES) {
            "单次查缺最多 ${MediaConstants.SYNC_CHECK_MAX_HASHES} 个哈希，请先分批"
        }
        if (hashes.isEmpty()) return emptyList()
        return apiCall { mediaApi.checkMissing(SyncCheckRequestDto(hashes)) }.missing
    }

    override suspend fun requestUpload(
        contentHash: String,
        filename: String,
        fileSize: Long,
        needPoster: Boolean,
    ): UploadTicket = apiCall {
        mediaApi.issueUploadTicket(
            UploadTicketRequestDto(contentHash, filename, fileSize, needPoster),
        )
    }.toDomain()

    override suspend fun commit(command: CommitCommand): Boolean = apiCall {
        mediaApi.commit(
            MediaCommitRequestDto(
                objectKey = command.objectKey,
                contentHash = command.contentHash,
                filename = command.filename,
                // Instant.toString() 就是 ISO-8601 的 `2019-05-01T08:30:00Z`，后端直接收
                capturedAt = command.capturedAt?.toString(),
                posterObjectKey = command.posterObjectKey,
            ),
        )
    }.deduplicated
}
```

`application/album/LoadAlbumPageUseCase.kt`：

```kotlin
package com.echoes.album.application.album

import com.echoes.album.common.constants.ApiConstants
import com.echoes.album.domain.model.album.AlbumPage
import com.echoes.album.domain.repository.MediaRepository
import javax.inject.Inject

/** 取网格的一页。页大小固定，调用方只管把上一页的游标原样传回来。 */
class LoadAlbumPageUseCase @Inject constructor(
    private val mediaRepository: MediaRepository,
) {
    suspend operator fun invoke(cursor: String?): AlbumPage =
        mediaRepository.listPage(cursor, ApiConstants.ALBUM_PAGE_SIZE)
}
```

在 `RepositoryModule` 里补上绑定：

```kotlin
    @Binds
    @Singleton
    abstract fun bindMediaRepository(impl: MediaRepositoryImpl): MediaRepository
```

- [ ] **Step 4: 写 AlbumViewModel**

`ui/album/AlbumViewModel.kt`：

```kotlin
package com.echoes.album.ui.album

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echoes.album.application.album.LoadAlbumPageUseCase
import com.echoes.album.application.auth.LogoutUseCase
import com.echoes.album.application.auth.ObserveSessionUseCase
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.album.MediaItem
import com.echoes.album.domain.model.backup.BackupProgress
import com.echoes.album.infrastructure.work.BackupScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumUiState(
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = false,
    val hasMore: Boolean = true,
    val errorMessage: String? = null,
    val isAdmin: Boolean = false,
    val backupProgress: BackupProgress = BackupProgress.Idle,
) {
    val isEmpty: Boolean get() = items.isEmpty() && !loading && errorMessage == null
}

/**
 * 网格的状态。
 *
 * 列表只活在内存里：`originalUrl` / `thumbnailUrl` 是 6 小时有效期的签名 URL，
 * 落盘缓存等于第二天打开满屏 403。进程被杀就重新拉第一页，几十毫秒的事。
 */
@HiltViewModel
class AlbumViewModel @Inject constructor(
    private val loadAlbumPage: LoadAlbumPageUseCase,
    private val logoutUseCase: LogoutUseCase,
    private val observeSession: ObserveSessionUseCase,
    private val backupScheduler: BackupScheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumUiState())
    val uiState: StateFlow<AlbumUiState> = _uiState.asStateFlow()

    private var nextCursor: String? = null

    init {
        viewModelScope.launch {
            observeSession().first()?.let { session ->
                _uiState.update { it.copy(isAdmin = session.account.isAdmin) }
            }
        }
        viewModelScope.launch {
            backupScheduler.progress.collect { progress ->
                _uiState.update { it.copy(backupProgress = progress) }
            }
        }
        refresh()
    }

    /** 从头拉。备份完一批之后调它，新传上来的老照片才会出现在正确的历史位置。 */
    fun refresh() {
        nextCursor = null
        _uiState.update { it.copy(items = emptyList(), hasMore = true, errorMessage = null) }
        loadPage(cursor = null, append = false)
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (state.loading || !state.hasMore) return
        loadPage(cursor = nextCursor, append = true)
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            logoutUseCase()
            onDone()
        }
    }

    private fun loadPage(cursor: String?, append: Boolean) {
        if (_uiState.value.loading) return
        _uiState.update { it.copy(loading = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching { loadAlbumPage(cursor) }
                .onSuccess { page ->
                    nextCursor = page.nextCursor
                    _uiState.update { state ->
                        state.copy(
                            items = if (append) state.items + page.items else page.items,
                            loading = false,
                            hasMore = page.hasMore,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            errorMessage = (error as? AppException)?.message ?: "加载失败",
                        )
                    }
                }
        }
    }
}
```

- [ ] **Step 5: 写图片组件与网格页**

`ui/SignedUrlImage.kt`：

```kotlin
package com.echoes.album.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.echoes.album.ui.theme.EchoesColors

/**
 * 加载签名 URL 的图片。
 *
 * **关键点是缓存键**：后端每次下发的 URL 都带新的 `expires` 与 `sig`，
 * 直接拿完整 URL 当缓存键的话，每次刷新列表所有缩略图都会重新下载一遍——
 * 流量白烧，滚动还会闪。去掉查询串之后的部分是内容寻址的对象键，内容不变它就不变，
 * 正好当缓存键。
 *
 * `url` 为 null（视频/HEIC 没有封面帧）时只画占位底色，不发请求。
 */
@Composable
fun SignedUrlImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (url == null) {
        androidx.compose.foundation.layout.Box(
            modifier = modifier.background(EchoesColors.Placeholder),
        )
        return
    }
    val cacheKey = url.substringBefore('?')
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .crossfade(true)
            .build(),
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier.background(EchoesColors.Placeholder),
    )
}
```

`ui/album/MediaCell.kt`：

```kotlin
package com.echoes.album.ui.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.echoes.album.domain.model.album.MediaItem
import com.echoes.album.ui.SignedUrlImage
import com.echoes.album.ui.theme.EchoesColors

/**
 * 网格里的一个格子：正方形、直角、无描边。
 *
 * 直角是刻意的——圆角会在 2dp 间距的密排网格里露出背景，看起来像没对齐。
 */
@Composable
fun MediaCell(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick),
    ) {
        SignedUrlImage(
            url = item.thumbnailUrl,
            contentDescription = item.originalFilename,
            modifier = Modifier.fillMaxSize(),
        )
        if (item.isVideo) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "视频",
                tint = EchoesColors.TextPrimary,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
        }
    }
}
```

`ui/album/AlbumScreen.kt`：

```kotlin
package com.echoes.album.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echoes.album.domain.model.backup.BackupProgress
import com.echoes.album.ui.theme.EchoesColors
import kotlinx.coroutines.flow.distinctUntilChanged

private const val GRID_COLUMNS = 3
private const val CELL_GAP_DP = 2

/** 距底部还剩几行时开始预取下一页。给足缓冲，滚动才不会停顿。 */
private const val PREFETCH_ROWS = 6

@Composable
fun AlbumScreen(
    viewModel: AlbumViewModel,
    onOpenItem: (Int) -> Unit,
    onOpenAccounts: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()

    // 滚到接近底部就预取下一页。用 snapshotFlow 而不是在 item 里判断，
    // 后者会因为 recomposition 触发多次请求
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                val threshold = state.items.size - GRID_COLUMNS * PREFETCH_ROWS
                if (state.items.isNotEmpty() && lastVisible >= threshold) {
                    viewModel.loadNextPage()
                }
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EchoesColors.Background),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(GRID_COLUMNS),
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(CELL_GAP_DP.dp),
            verticalArrangement = Arrangement.spacedBy(CELL_GAP_DP.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.items, key = { it.id }) { item ->
                val index = state.items.indexOf(item)
                MediaCell(item = item, onClick = { onOpenItem(index) })
            }
        }

        AlbumTopBar(
            isAdmin = state.isAdmin,
            progress = state.backupProgress,
            onOpenAccounts = onOpenAccounts,
            onLogout = { viewModel.logout(onLoggedOut) },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (state.isEmpty) {
            Text(
                text = "还没有内容\n打开 App 时会自动备份手机里的照片",
                color = EchoesColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        state.errorMessage?.let { message ->
            Text(
                text = message,
                color = EchoesColors.Accent,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
    }
}

/**
 * 顶部栏：透明浮在照片之上，只有备份进度和一个溢出菜单。
 *
 * 不做 TopAppBar 的实心容器——抖音的做法是内容占满、chrome 让路。
 */
@Composable
private fun AlbumTopBar(
    isAdmin: Boolean,
    progress: BackupProgress,
    onOpenAccounts: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EchoesColors.Scrim)
            .statusBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (!progress.isIdle) {
                Text(
                    text = "正在备份 ${progress.done}/${progress.total}",
                    color = EchoesColors.TextPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                )
            }
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = EchoesColors.TextPrimary)
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                modifier = Modifier.background(EchoesColors.Surface),
            ) {
                if (isAdmin) {
                    DropdownMenuItem(
                        text = { Text("成员管理", color = EchoesColors.TextPrimary) },
                        onClick = { menuExpanded = false; onOpenAccounts() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("退出登录", color = EchoesColors.Accent) },
                    onClick = { menuExpanded = false; onLogout() },
                )
            }
        }
        if (!progress.isIdle) {
            LinearProgressIndicator(
                progress = {
                    if (progress.total == 0) 0f else progress.done.toFloat() / progress.total
                },
                color = EchoesColors.Accent,
                trackColor = EchoesColors.Divider,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
```

- [ ] **Step 6: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*AlbumViewModelTest"`
Expected: PASS（6 项）

（`BackupScheduler` 在 Task 13 才实现；本任务先建一个只含 `val progress: Flow<BackupProgress>` 与 `fun enqueueNow()` 的接口/占位类，Task 13 填实现。）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album android/app/src/test/java/com/echoes/album/ui/album
git commit -m "feat(android): 相册网格与游标分页"
```

---

## Task 9: 大图 / 视频查看器

**Files:**
- Create: `app/src/main/java/com/echoes/album/ui/viewer/ViewerScreen.kt`
- Create: `app/src/main/java/com/echoes/album/ui/viewer/ZoomableImage.kt`
- Create: `app/src/main/java/com/echoes/album/ui/viewer/VideoPlayer.kt`

**Interfaces:**
- Consumes: `MediaItem`、`SignedUrlImage`、Media3 ExoPlayer
- Produces:
  - `@Composable fun ViewerScreen(items: List<MediaItem>, initialIndex: Int, onNearEnd: () -> Unit, onBack: () -> Unit)`
  - `@Composable fun ZoomableImage(url: String, contentDescription: String?, modifier: Modifier)`
  - `@Composable fun VideoPlayer(url: String, isActive: Boolean, modifier: Modifier)`

- [ ] **Step 1: 写查看器主屏**

`ui/viewer/ViewerScreen.kt`：

```kotlin
package com.echoes.album.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.echoes.album.domain.model.album.MediaItem
import com.echoes.album.ui.theme.EchoesColors
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 大图 / 视频详情。全屏纯黑 + 左右滑动切换，与抖音的沉浸式浏览一致。
 *
 * 分页边界：滑到最后几张时调 [onNearEnd] 让网格那边继续取下一页，
 * 用户可以一路滑到相册最早的一张，而不会在第一页末尾撞墙。
 */
private const val PREFETCH_TAIL = 3

@Composable
fun ViewerScreen(
    items: List<MediaItem>,
    initialIndex: Int,
    onNearEnd: () -> Unit,
    onBack: () -> Unit,
) {
    if (items.isEmpty()) {
        // 进程被杀后从通知栏恢复到这一页时列表是空的，直接退回网格由它重新拉
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, items.lastIndex),
        pageCount = { items.size },
    )

    LaunchedEffect(pagerState, items.size) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page >= items.size - PREFETCH_TAIL) onNearEnd()
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EchoesColors.Background),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // 预载相邻一页，左右滑动时不会看到空白再变清晰
            beyondViewportPageCount = 1,
        ) { page ->
            val item = items[page]
            if (item.isVideo) {
                VideoPlayer(
                    url = item.originalUrl,
                    // 只有当前页在播：多个 ExoPlayer 同时解码会卡顿、耗电、抢音频焦点
                    isActive = pagerState.currentPage == page,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                ZoomableImage(
                    url = item.originalUrl,
                    contentDescription = item.originalFilename,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                tint = EchoesColors.TextPrimary,
            )
        }

        Text(
            text = "${pagerState.currentPage + 1} / ${items.size}",
            color = EchoesColors.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 16.dp),
        )
    }
}
```

- [ ] **Step 2: 写可缩放图片**

`ui/viewer/ZoomableImage.kt`：

```kotlin
package com.echoes.album.ui.viewer

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import com.echoes.album.ui.SignedUrlImage

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2.5f

/**
 * 双指缩放 + 双击放大的大图。
 *
 * **缩到 1 倍时把平移量归零**：不归零的话缩回去之后图会偏在一边，
 * 而且 pager 的横向滑动手势会和残留的平移打架，用户会觉得「划不动」。
 */
@Composable
fun ZoomableImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    var scale by remember(url) { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .pointerInput(url) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > MIN_SCALE) {
                            scale = MIN_SCALE
                            offset = Offset.Zero
                        } else {
                            scale = DOUBLE_TAP_SCALE
                        }
                    },
                )
            }
            .pointerInput(url) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                    offset = if (scale <= MIN_SCALE) Offset.Zero else offset + pan
                }
            },
    ) {
        SignedUrlImage(
            url = url,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                ),
        )
    }
}
```

- [ ] **Step 3: 写视频播放器**

`ui/viewer/VideoPlayer.kt`：

```kotlin
package com.echoes.album.ui.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * 视频播放。
 *
 * 直接把 `originalUrl` 交给 ExoPlayer：那是自带签名的 URL，服务端支持 Range，
 * 边下边播不需要先整段下载完。**不要**给它加 Authorization 头，那条链路不认 JWT。
 *
 * [isActive] 为 false 时暂停：pager 里相邻页也会被组合，不控住会有好几路解码同时跑。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayer(
    url: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(url))
            prepare()
        }
    }

    LaunchedEffect(isActive) {
        if (isActive) player.play() else player.pause()
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                setShowNextButton(false)
                setShowPreviousButton(false)
            }
        },
        modifier = modifier,
    )
}
```

- [ ] **Step 4: 编译验证**

Run: `./gradlew :app:compileDebugKotlin`
Expected: 除 `AccountScreen` / `BackupScheduler` 尚未实现的引用外无其它错误（这两个分别在 Task 13、14 补齐）

- [ ] **Step 5: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/ui/viewer
git commit -m "feat(android): 大图左右滑动与视频播放"
```

---

## Task 10: Room 备份台账

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/persistence/BackupEntryEntity.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/persistence/BackupEntryDao.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/persistence/EchoesDatabase.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/persistence/RoomBackupLedger.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/di/DatabaseModule.kt`
- Modify: `app/src/main/java/com/echoes/album/infrastructure/di/RepositoryModule.kt`（绑定 `BackupLedger`）
- Test: `app/src/test/java/com/echoes/album/infrastructure/persistence/RoomBackupLedgerTest.kt`

**Interfaces:**
- Consumes: `BackupLedger`、`BackupEntry`、`BackupState`、`common.room.AuditFields`
- Produces:
  - `@Entity(tableName = "backup_entry", primaryKeys = ["owner_id", "media_store_id"]) class BackupEntryEntity`
  - `interface BackupEntryDao { findAll, upsert, updateState, markUploadedByHashes }`
  - `@Database(entities = [BackupEntryEntity::class], version = 1) abstract class EchoesDatabase`
  - `class RoomBackupLedger : BackupLedger`

- [ ] **Step 1: 写台账的失败测试（Robolectric + 内存库）**

`app/src/test/java/com/echoes/album/infrastructure/persistence/RoomBackupLedgerTest.kt`：

```kotlin
package com.echoes.album.infrastructure.persistence

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomBackupLedgerTest {

    private lateinit var database: EchoesDatabase
    private lateinit var ledger: RoomBackupLedger

    private fun entry(
        mediaStoreId: Long,
        ownerId: Long = 1,
        hash: String = "%064d".format(mediaStoreId),
        state: BackupState = BackupState.PENDING,
    ) = BackupEntry(
        mediaStoreId = mediaStoreId,
        ownerId = ownerId,
        dateModified = 1_700_000_000,
        contentHash = hash,
        byteSize = 2048,
        state = state,
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EchoesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        ledger = RoomBackupLedger(database.backupEntryDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `写入后按用户读回`() = runTest {
        ledger.upsert(entry(10))

        val all = ledger.findAll(ownerId = 1)

        assertEquals(1, all.size)
        assertEquals(BackupState.PENDING, all[10L]?.state)
        assertEquals(2048L, all[10L]?.byteSize)
    }

    @Test
    fun `台账按用户隔离，读不到别人的条目`() = runTest {
        ledger.upsert(entry(10, ownerId = 1))
        ledger.upsert(entry(11, ownerId = 2))

        assertEquals(setOf(10L), ledger.findAll(ownerId = 1).keys)
        assertEquals(setOf(11L), ledger.findAll(ownerId = 2).keys)
    }

    @Test
    fun `同一项重复写入是覆盖而不是新增`() = runTest {
        ledger.upsert(entry(10, hash = "a".repeat(64)))
        ledger.upsert(entry(10, hash = "b".repeat(64), state = BackupState.UPLOADED))

        val all = ledger.findAll(ownerId = 1)
        assertEquals(1, all.size)
        assertEquals("b".repeat(64), all[10L]?.contentHash)
        assertEquals(BackupState.UPLOADED, all[10L]?.state)
    }

    @Test
    fun `按哈希批量标记已备份`() = runTest {
        ledger.upsert(entry(10, hash = "a".repeat(64)))
        ledger.upsert(entry(11, hash = "b".repeat(64)))
        ledger.upsert(entry(12, hash = "c".repeat(64)))

        ledger.markUploadedByHashes(ownerId = 1, hashes = listOf("a".repeat(64), "c".repeat(64)))

        val all = ledger.findAll(ownerId = 1)
        assertEquals(BackupState.UPLOADED, all[10L]?.state)
        assertEquals(BackupState.PENDING, all[11L]?.state)
        assertEquals(BackupState.UPLOADED, all[12L]?.state)
    }

    @Test
    fun `更新单项状态`() = runTest {
        ledger.upsert(entry(10))

        ledger.updateState(ownerId = 1, mediaStoreId = 10, state = BackupState.FAILED)

        assertEquals(BackupState.FAILED, ledger.findAll(1)[10L]?.state)
    }

    @Test
    fun `空台账返回空 map 而不是 null`() = runTest {
        assertEquals(emptyMap<Long, BackupEntry>(), ledger.findAll(ownerId = 99))
        assertNull(ledger.findAll(ownerId = 99)[1L])
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*RoomBackupLedgerTest"`
Expected: FAIL，`Unresolved reference: EchoesDatabase`

- [ ] **Step 3: 写实体与 DAO**

`infrastructure/persistence/BackupEntryEntity.kt`：

```kotlin
package com.echoes.album.infrastructure.persistence

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import com.echoes.album.common.room.AuditFields
import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState

/**
 * 本机某一项的备份状态。
 *
 * 联合主键 `(owner_id, media_store_id)`：同一台手机可能被两个家庭成员先后登录，
 * 各自的「已备份」不能混在一起——否则换人登录后会把上一个人传过的那些跳过，
 * 新用户的相册永远是空的。
 */
@Entity(
    tableName = "backup_entry",
    primaryKeys = ["owner_id", "media_store_id"],
    indices = [Index(value = ["owner_id", "content_hash"])],
)
data class BackupEntryEntity(
    @ColumnInfo(name = "owner_id") val ownerId: Long,
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long,
    @ColumnInfo(name = "date_modified") val dateModified: Long,
    @ColumnInfo(name = "content_hash") val contentHash: String,
    @ColumnInfo(name = "byte_size") val byteSize: Long,
    @ColumnInfo(name = "state") val state: BackupState,
    @ColumnInfo(name = "attempt_count") val attemptCount: Int,
    @Embedded val audit: AuditFields = AuditFields(),
)

fun BackupEntryEntity.toDomain(): BackupEntry = BackupEntry(
    mediaStoreId = mediaStoreId,
    ownerId = ownerId,
    dateModified = dateModified,
    contentHash = contentHash,
    byteSize = byteSize,
    state = state,
    attemptCount = attemptCount,
)

fun BackupEntry.toEntity(): BackupEntryEntity = BackupEntryEntity(
    ownerId = ownerId,
    mediaStoreId = mediaStoreId,
    dateModified = dateModified,
    contentHash = contentHash,
    byteSize = byteSize,
    state = state,
    attemptCount = attemptCount,
)
```

`infrastructure/persistence/BackupEntryDao.kt`：

```kotlin
package com.echoes.album.infrastructure.persistence

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.echoes.album.domain.model.backup.BackupState

@Dao
interface BackupEntryDao {

    @Query("SELECT * FROM backup_entry WHERE owner_id = :ownerId")
    suspend fun findAll(ownerId: Long): List<BackupEntryEntity>

    @Upsert
    suspend fun upsert(entry: BackupEntryEntity)

    @Query(
        "UPDATE backup_entry SET state = :state, updated_at = :updatedAt " +
            "WHERE owner_id = :ownerId AND media_store_id = :mediaStoreId",
    )
    suspend fun updateState(
        ownerId: Long,
        mediaStoreId: Long,
        state: BackupState,
        updatedAt: Long = System.currentTimeMillis(),
    )

    /**
     * 按哈希批量标记已备份。
     *
     * SQLite 的参数上限是 999，而查缺一批最多 500 个哈希，调用方按批调用即可，
     * 这里不再自己切分——切两次容易切错。
     */
    @Query(
        "UPDATE backup_entry SET state = :state, updated_at = :updatedAt " +
            "WHERE owner_id = :ownerId AND content_hash IN (:hashes)",
    )
    suspend fun markStateByHashes(
        ownerId: Long,
        hashes: Collection<String>,
        state: BackupState = BackupState.UPLOADED,
        updatedAt: Long = System.currentTimeMillis(),
    )

    /** 退出登录时清掉本人的台账，避免换账号后误判。 */
    @Query("DELETE FROM backup_entry WHERE owner_id = :ownerId")
    suspend fun deleteByOwner(ownerId: Long)
}
```

`infrastructure/persistence/EchoesDatabase.kt`：

```kotlin
package com.echoes.album.infrastructure.persistence

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.echoes.album.domain.model.backup.BackupState

/**
 * 本地库。**只存备份台账**——媒体列表不落盘（签名 URL 6 小时就过期）。
 *
 * 改表结构时新增 Migration 并把 version 加一，**不要**用
 * `fallbackToDestructiveMigration()`：台账被清掉等于全相册重新算哈希再问一遍服务端，
 * 用户会看到一次莫名其妙的几小时高耗电。
 */
@Database(entities = [BackupEntryEntity::class], version = 1, exportSchema = true)
@TypeConverters(BackupStateConverter::class)
abstract class EchoesDatabase : RoomDatabase() {
    abstract fun backupEntryDao(): BackupEntryDao
}

class BackupStateConverter {

    @TypeConverter
    fun toState(value: String): BackupState =
        runCatching { BackupState.valueOf(value) }.getOrDefault(BackupState.PENDING)

    @TypeConverter
    fun fromState(state: BackupState): String = state.name
}
```

`infrastructure/persistence/RoomBackupLedger.kt`：

```kotlin
package com.echoes.album.infrastructure.persistence

import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState
import com.echoes.album.domain.repository.BackupLedger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomBackupLedger @Inject constructor(
    private val dao: BackupEntryDao,
) : BackupLedger {

    override suspend fun findAll(ownerId: Long): Map<Long, BackupEntry> =
        dao.findAll(ownerId).associate { it.mediaStoreId to it.toDomain() }

    override suspend fun upsert(entry: BackupEntry) = dao.upsert(entry.toEntity())

    override suspend fun updateState(ownerId: Long, mediaStoreId: Long, state: BackupState) =
        dao.updateState(ownerId, mediaStoreId, state)

    override suspend fun markUploadedByHashes(ownerId: Long, hashes: Collection<String>) {
        if (hashes.isEmpty()) return
        dao.markStateByHashes(ownerId, hashes, BackupState.UPLOADED)
    }
}
```

`infrastructure/di/DatabaseModule.kt`：

```kotlin
package com.echoes.album.infrastructure.di

import android.content.Context
import androidx.room.Room
import com.echoes.album.infrastructure.persistence.BackupEntryDao
import com.echoes.album.infrastructure.persistence.EchoesDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EchoesDatabase =
        Room.databaseBuilder(context, EchoesDatabase::class.java, "echoes.db").build()

    @Provides
    fun provideBackupEntryDao(database: EchoesDatabase): BackupEntryDao = database.backupEntryDao()
}
```

在 `RepositoryModule` 里补上绑定：

```kotlin
    @Binds
    @Singleton
    abstract fun bindBackupLedger(impl: RoomBackupLedger): BackupLedger
```

在 `app/build.gradle.kts` 的 `android { }` 里加上 Room schema 输出目录（`exportSchema = true` 要求）：

```kotlin
    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
```

（放在 `android { }` 之外、`dependencies { }` 之前的顶层即可。）

- [ ] **Step 4: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*RoomBackupLedgerTest"`
Expected: PASS（6 项）

- [ ] **Step 5: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/infrastructure/persistence android/app/src/main/java/com/echoes/album/infrastructure/di android/app/schemas android/app/build.gradle.kts android/app/src/test/java/com/echoes/album/infrastructure/persistence
git commit -m "feat(android): Room 备份台账"
```

---

## Task 11: 端口实现 —— 相册扫描、流式哈希、封面帧、直传

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/media/MediaStoreScanner.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/media/Sha256ContentHasher.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/media/AndroidPosterExtractor.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/remote/OkHttpByteUploader.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/di/PortModule.kt`
- Test: `app/src/test/java/com/echoes/album/infrastructure/media/Sha256ContentHasherTest.kt`
- Test: `app/src/test/java/com/echoes/album/infrastructure/remote/OkHttpByteUploaderTest.kt`

**Interfaces:**
- Consumes: `LocalMediaScanner`、`ContentHasher`、`PosterExtractor`、`ByteUploader`、`MediaTypeResolver`、`@ObjectClient OkHttpClient`
- Produces: 四个端口的实现 + Hilt 绑定；`OkHttpByteUploader` 支持 `UploadSource.Local` 与 `UploadSource.Bytes`

- [ ] **Step 1: 写哈希与直传的失败测试**

`app/src/test/java/com/echoes/album/infrastructure/media/Sha256ContentHasherTest.kt`：

```kotlin
package com.echoes.album.infrastructure.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class Sha256ContentHasherTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hasher = Sha256ContentHasher(context)

    @Test
    fun `算出的哈希与字节数与已知值一致`() = runTest {
        // "abc" 的 SHA-256 是公开已知值，用它验证算法本身没写错
        val file = File(context.cacheDir, "abc.bin").apply { writeBytes("abc".toByteArray()) }

        val result = hasher.hash(file.toURI().toString())

        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            result.hex,
        )
        assertEquals(3L, result.byteSize)
    }

    @Test
    fun `哈希是小写十六进制`() = runTest {
        val file = File(context.cacheDir, "case.bin").apply { writeBytes(byteArrayOf(-1, -1)) }

        val hex = hasher.hash(file.toURI().toString()).hex

        assertEquals(hex.lowercase(), hex)
        assertEquals(64, hex.length)
    }

    @Test
    fun `空文件也能算出哈希`() = runTest {
        val file = File(context.cacheDir, "empty.bin").apply { writeBytes(ByteArray(0)) }

        val result = hasher.hash(file.toURI().toString())

        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            result.hex,
        )
        assertEquals(0L, result.byteSize)
    }

    @Test
    fun `文件不存在时抛 LOCAL_MEDIA_UNREADABLE`() = runTest {
        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking {
                hasher.hash(File(context.cacheDir, "missing.bin").toURI().toString())
            }
        }
        assertEquals(CommonErrorCode.LOCAL_MEDIA_UNREADABLE, ex.errorCode)
    }
}
```

`app/src/test/java/com/echoes/album/infrastructure/remote/OkHttpByteUploaderTest.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.backup.UploadSource
import com.echoes.album.domain.model.backup.UploadTarget
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OkHttpByteUploaderTest {

    private lateinit var server: MockWebServer
    private lateinit var uploader: OkHttpByteUploader

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        uploader = OkHttpByteUploader(
            ApplicationProvider.getApplicationContext<Context>(),
            OkHttpClient(),
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun target() = UploadTarget(
        url = server.url("/media/o/originals/1/ab/cd/hash.jpg?expires=1&sig=x").toString(),
        method = "PUT",
        headers = mapOf("Content-Type" to "image/jpeg"),
        objectKey = "originals/1/ab/cd/hash.jpg",
        expiresAt = null,
    )

    @Test
    fun `裸字节 PUT，带上服务端指定的头，且不带 Authorization`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"code":"OK"}"""))

        uploader.put(target(), UploadSource.Bytes(byteArrayOf(1, 2, 3)))

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("image/jpeg", request.getHeader("Content-Type"))
        assertNull(request.getHeader("Authorization"))
        assertEquals(3L, request.bodySize)
        // 不能是 multipart
        assertEquals(false, request.getHeader("Content-Type")!!.startsWith("multipart/"))
    }

    @Test
    fun `Content-Length 必须准确，否则服务端会当成传坏了`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"code":"OK"}"""))

        uploader.put(target(), UploadSource.Bytes(ByteArray(1024)))

        assertEquals("1024", server.takeRequest().getHeader("Content-Length"))
    }

    @Test
    fun `服务端返回业务失败时抛对应错误码`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"success":false,"code":"MEDIA_4003","message":"文件内容与校验值不一致，请重新上传"}"""),
        )

        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { uploader.put(target(), UploadSource.Bytes(byteArrayOf(1))) }
        }
        assertEquals("MEDIA_4003", ex.errorCode.code)
    }

    @Test
    fun `连不上时抛 NETWORK_UNAVAILABLE`() = runTest {
        server.shutdown()

        val ex = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { uploader.put(target(), UploadSource.Bytes(byteArrayOf(1))) }
        }
        assertEquals(CommonErrorCode.NETWORK_UNAVAILABLE, ex.errorCode)
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*Sha256ContentHasherTest" --tests "*OkHttpByteUploaderTest"`
Expected: FAIL，`Unresolved reference: Sha256ContentHasher` / `OkHttpByteUploader`

- [ ] **Step 3: 写扫描器**

`infrastructure/media/MediaStoreScanner.kt`：

```kotlin
package com.echoes.album.infrastructure.media

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.echoes.album.domain.model.album.MediaKind
import com.echoes.album.domain.model.backup.LocalAsset
import com.echoes.album.domain.port.LocalMediaScanner
import com.echoes.album.domain.service.MediaTypeResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 查 MediaStore 拿本机全部照片与视频。
 *
 * 用 `MediaStore.Files` 的统一表一次查完图片和视频：分两次查再合并，
 * 排序要在内存里重做一遍，几万条时明显更慢。
 *
 * 扩展名不在后端白名单里的直接不返回——那些项传上去必然 415，
 * 与其让上传流程反复失败，不如扫描阶段就滤掉。
 */
@Singleton
class MediaStoreScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocalMediaScanner {

    private val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.Files.FileColumns.DATE_MODIFIED,
        MediaStore.Files.FileColumns.DATE_ADDED,
        MediaStore.Files.FileColumns.DATE_TAKEN,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
    )

    override suspend fun scan(): List<LocalAsset> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
        val selectionArgs = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        // 新的先备份：用户刚拍的照片最快出现在云端，感知最好
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"

        val assets = mutableListOf<LocalAsset>()
        context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)
            ?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val addedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
                val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_TAKEN)
                val typeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)

                while (cursor.moveToNext()) {
                    val filename = cursor.getString(nameColumn) ?: continue
                    val resolved = MediaTypeResolver.resolve(filename) ?: continue

                    val id = cursor.getLong(idColumn)
                    val mediaType = cursor.getInt(typeColumn)
                    val kind = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) {
                        MediaKind.VIDEO
                    } else {
                        MediaKind.IMAGE
                    }
                    // MEDIA_TYPE 与扩展名对不上时以 MEDIA_TYPE 为准（少见但存在，如改过后缀的文件）
                    if (kind != resolved.kind) continue

                    assets += LocalAsset(
                        mediaStoreId = id,
                        uri = ContentUris.withAppendedId(collection, id).toString(),
                        filename = filename,
                        kind = kind,
                        declaredSize = cursor.getLong(sizeColumn),
                        dateModified = cursor.getLong(modifiedColumn),
                        capturedAt = resolveCapturedAt(
                            dateTakenMillis = cursor.getLong(takenColumn),
                            dateAddedSeconds = cursor.getLong(addedColumn),
                        ),
                    )
                }
            }
        assets
    }

    /**
     * 拍摄时间。
     *
     * DATE_TAKEN 是毫秒、DATE_ADDED 是秒——这两个单位不一样是 MediaStore 的历史包袱，
     * 弄混会让老照片排到 1970 年或者五万年后。
     *
     * 取不到 DATE_TAKEN 时回退 DATE_ADDED：宁可用「入库时间」也比不传强，
     * 不传的话服务端会拿服务器当前时间兜底，老照片就全堆在「今天」了。
     */
    private fun resolveCapturedAt(dateTakenMillis: Long, dateAddedSeconds: Long): Instant? = when {
        dateTakenMillis > 0 -> Instant.ofEpochMilli(dateTakenMillis)
        dateAddedSeconds > 0 -> Instant.ofEpochSecond(dateAddedSeconds)
        else -> null
    }
}
```

- [ ] **Step 4: 写哈希器与封面帧抽取**

`infrastructure/media/Sha256ContentHasher.kt`：

```kotlin
package com.echoes.album.infrastructure.media

import android.content.Context
import android.net.Uri
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.backup.HashResult
import com.echoes.album.domain.port.ContentHasher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 流式算 SHA-256，顺带数出准确字节数。
 *
 * **一遍读完同时得到哈希与大小**：申请票据要报 fileSize，PUT 要给 Content-Length，
 * 两处都必须与真正上传的字节完全一致。用 MediaStore 的 SIZE 列不行——
 * 它可能与实际打开到的流不同（尤其是系统对未授权 App 做过定位信息裁剪的场景）。
 */
@Singleton
class Sha256ContentHasher @Inject constructor(
    @ApplicationContext private val context: Context,
) : ContentHasher {

    private companion object {
        const val BUFFER_SIZE = 1 shl 20 // 1 MB：几 GB 的视频也不能整个读进内存
        const val ALGORITHM = "SHA-256"
    }

    override suspend fun hash(uri: String): HashResult = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance(ALGORITHM)
        var total = 0L
        try {
            context.openOriginalStream(uri).use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
        } catch (ex: Exception) {
            throw AppException(CommonErrorCode.LOCAL_MEDIA_UNREADABLE, cause = ex)
        }
        HashResult(hex = digest.digest().toHexString(), byteSize = total)
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { "%02x".format(it) }
}

/**
 * 打开**原始**字节流。
 *
 * `MediaStore.setRequireOriginal` 是「原图保真」的关键：不调它的话，系统会返回
 * 一份抹掉定位信息的副本，字节与原文件不同——用户删掉手机原件后，
 * 从服务器拿回来的就不是当初那张。需要 `ACCESS_MEDIA_LOCATION` 权限；
 * 权限没批时该调用会抛，回退成普通打开（内容仍是完整照片，只是少了定位 EXIF）。
 */
internal fun Context.openOriginalStream(uri: String): java.io.InputStream {
    val parsed = Uri.parse(uri)
    val original = runCatching { android.provider.MediaStore.setRequireOriginal(parsed) }
        .getOrDefault(parsed)
    return runCatching { contentResolver.openInputStream(original) }.getOrNull()
        ?: contentResolver.openInputStream(parsed)
        ?: throw AppException(CommonErrorCode.LOCAL_MEDIA_UNREADABLE)
}
```

`infrastructure/media/AndroidPosterExtractor.kt`：

```kotlin
package com.echoes.album.infrastructure.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.echoes.album.common.constants.MediaConstants
import com.echoes.album.domain.model.album.MediaKind
import com.echoes.album.domain.model.backup.LocalAsset
import com.echoes.album.domain.port.PosterExtractor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 生成封面帧。**只影响缩略图好不好看，绝不影响原图**——原文件永远按原样上传。
 *
 * 抽不出来一律返回 null：设备解不开某个编码是常事，
 * 让它把整项上传搞失败等于为了缩略图丢掉备份，本末倒置。
 */
@Singleton
class AndroidPosterExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) : PosterExtractor {

    override suspend fun extract(asset: LocalAsset): ByteArray? = withContext(Dispatchers.IO) {
        val bitmap = when (asset.kind) {
            MediaKind.VIDEO -> extractVideoFrame(asset.uri)
            MediaKind.IMAGE -> decodeImage(asset.uri)
        } ?: return@withContext null

        try {
            ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, MediaConstants.POSTER_JPEG_QUALITY, output)
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** 取第一帧。用 `OPTION_CLOSEST_SYNC` 而不是精确帧：解码快得多，封面帧不需要精确。 */
    private fun extractVideoFrame(uri: String): Bitmap? = runCatching {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    }.getOrNull()

    /**
     * 解 HEIC / HEIF / DNG 这类服务端解不开的图片。
     *
     * `ImageDecoder` 在解码阶段就按目标尺寸采样，不会先把 4800 万像素的原图整个铺进内存。
     */
    private fun decodeImage(uri: String): Bitmap? = runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val longestEdge = maxOf(info.size.width, info.size.height)
            if (longestEdge > MediaConstants.POSTER_MAX_EDGE) {
                val scale = MediaConstants.POSTER_MAX_EDGE.toFloat() / longestEdge
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    }.getOrNull()
}
```

- [ ] **Step 5: 写直传实现与端口绑定**

`infrastructure/remote/OkHttpByteUploader.kt`：

```kotlin
package com.echoes.album.infrastructure.remote

import android.content.Context
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.common.exception.ErrorCodeRegistry
import com.echoes.album.common.result.ApiResponse
import com.echoes.album.domain.model.backup.UploadSource
import com.echoes.album.domain.model.backup.UploadTarget
import com.echoes.album.domain.port.ByteUploader
import com.echoes.album.infrastructure.di.ObjectClient
import com.echoes.album.infrastructure.media.openOriginalStream
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把裸字节 PUT 到签名 URL。
 *
 * 三条硬约束，任何一条破了都会出事：
 * 1. **不带 Authorization**：用的是不含 AuthInterceptor 的 [ObjectClient]
 * 2. **不用 multipart**：`ObjectEndpointMultipartRejectionFilter` 会在参数绑定前拒掉
 * 3. **不做任何转码**：body 直接是 contentResolver 打开的原始流
 */
@Singleton
class OkHttpByteUploader @Inject constructor(
    @ApplicationContext private val context: Context,
    @ObjectClient private val client: OkHttpClient,
) : ByteUploader {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun put(target: UploadTarget, source: UploadSource) = withContext(Dispatchers.IO) {
        val contentType = target.headers["Content-Type"]?.toMediaTypeOrNull()
        val body = when (source) {
            is UploadSource.Bytes -> RequestBody.create(contentType, source.value)
            is UploadSource.Local -> streamingBody(source, contentType)
        }

        val builder = Request.Builder().url(target.url).method(target.method, body)
        // 服务端指定的头原样带上；Content-Type 由 RequestBody 承载，这里跳过以免重复
        target.headers.forEach { (name, value) ->
            if (!name.equals("Content-Type", ignoreCase = true)) builder.header(name, value)
        }

        val response = try {
            client.newCall(builder.build()).execute()
        } catch (ex: IOException) {
            throw AppException(CommonErrorCode.NETWORK_UNAVAILABLE, cause = ex)
        }

        response.use {
            if (it.isSuccessful) return@withContext
            throw it.body?.string()
                ?.let { raw -> runCatching { json.decodeFromString<ApiResponse<Unit>>(raw) }.getOrNull() }
                ?.takeIf { envelope -> envelope.code.isNotBlank() }
                ?.let { envelope ->
                    val errorCode = ErrorCodeRegistry.resolve(envelope.code)
                    AppException(errorCode, envelope.message.ifBlank { errorCode.message })
                }
                ?: AppException(CommonErrorCode.INTERNAL_ERROR, "上传失败（HTTP ${it.code}）")
        }
    }

    /**
     * 流式 body：几 GB 的视频边读边发，不进内存。
     *
     * [UploadSource.Local.byteSize] 来自算哈希那一遍的实测值，
     * 报准 Content-Length 服务端才能正确判断是否传完——报错了会被当成损坏文件拒收。
     */
    private fun streamingBody(source: UploadSource.Local, contentType: MediaType?) =
        object : RequestBody() {
            override fun contentType(): MediaType? = contentType

            override fun contentLength(): Long = source.byteSize

            override fun writeTo(sink: BufferedSink) {
                context.openOriginalStream(source.uri).source().use { sink.writeAll(it) }
            }
        }
}
```

`infrastructure/di/PortModule.kt`：

```kotlin
package com.echoes.album.infrastructure.di

import com.echoes.album.domain.port.ByteUploader
import com.echoes.album.domain.port.ContentHasher
import com.echoes.album.domain.port.LocalMediaScanner
import com.echoes.album.domain.port.PosterExtractor
import com.echoes.album.infrastructure.media.AndroidPosterExtractor
import com.echoes.album.infrastructure.media.MediaStoreScanner
import com.echoes.album.infrastructure.media.Sha256ContentHasher
import com.echoes.album.infrastructure.remote.OkHttpByteUploader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 端口 → 实现的绑定。实现类一律带技术前缀，见 `ArchitectureTest` 的命名规则。 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PortModule {

    @Binds
    @Singleton
    abstract fun bindLocalMediaScanner(impl: MediaStoreScanner): LocalMediaScanner

    @Binds
    @Singleton
    abstract fun bindContentHasher(impl: Sha256ContentHasher): ContentHasher

    @Binds
    @Singleton
    abstract fun bindPosterExtractor(impl: AndroidPosterExtractor): PosterExtractor

    @Binds
    @Singleton
    abstract fun bindByteUploader(impl: OkHttpByteUploader): ByteUploader
}
```

- [ ] **Step 6: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*Sha256ContentHasherTest" --tests "*OkHttpByteUploaderTest"`
Expected: PASS（4 + 4 项）

- [ ] **Step 7: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/infrastructure android/app/src/test/java/com/echoes/album/infrastructure
git commit -m "feat(android): 相册扫描、流式哈希、封面帧与直传实现"
```

---

## Task 12: BackupRunner —— 补传编排（本迭代的核心）

**Files:**
- Create: `app/src/main/java/com/echoes/album/application/backup/BackupRunner.kt`
- Test: `app/src/test/java/com/echoes/album/application/backup/BackupRunnerTest.kt`

**Interfaces:**
- Consumes: `LocalMediaScanner`、`ContentHasher`、`PosterExtractor`、`ByteUploader`、`MediaRepository`、`BackupLedger`、`PosterPolicy`、`MediaConstants.SYNC_CHECK_MAX_HASHES`
- Produces:
  - `class BackupRunner { suspend fun run(ownerId: Long, onProgress: (done: Int, total: Int) -> Unit): BackupOutcome }`
  - `data class BackupOutcome(uploaded: Int, skipped: Int, failed: Int, interrupted: Boolean)`

**编排流程（spec 4.2 的全部机制都落在这里）：**

```
1. 扫描本机相册 → List<LocalAsset>（已按扩展名白名单过滤）
2. 对每一项查台账：
     命中且 dateModified 没变且 state=UPLOADED  → 完全跳过（连哈希都不算）
     命中且 dateModified 没变且 state=UNSUPPORTED → 完全跳过
     否则                                       → 算哈希，写台账（state=PENDING）
3. 把 PENDING/FAILED 的哈希按 500 一批调 /api/media/sync/check
     不在 missing 里的 → markUploadedByHashes（服务端已有，去重命中）
     在 missing 里的   → 进上传队列
4. 逐项走三步上传：申请票据 → PUT 原文件 →（需要时）PUT 封面帧 → 提交入库
5. 每完成一项回调 onProgress
```

- [ ] **Step 1: 写编排的失败测试**

`app/src/test/java/com/echoes/album/application/backup/BackupRunnerTest.kt`：

```kotlin
package com.echoes.album.application.backup

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.error.MediaErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.album.MediaKind
import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState
import com.echoes.album.domain.model.backup.CommitCommand
import com.echoes.album.domain.model.backup.HashResult
import com.echoes.album.domain.model.backup.LocalAsset
import com.echoes.album.domain.model.backup.UploadSource
import com.echoes.album.domain.model.backup.UploadTarget
import com.echoes.album.domain.model.backup.UploadTicket
import com.echoes.album.domain.port.ByteUploader
import com.echoes.album.domain.port.ContentHasher
import com.echoes.album.domain.port.LocalMediaScanner
import com.echoes.album.domain.port.PosterExtractor
import com.echoes.album.domain.repository.BackupLedger
import com.echoes.album.domain.repository.MediaRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class BackupRunnerTest {

    private val scanner = mockk<LocalMediaScanner>()
    private val hasher = mockk<ContentHasher>()
    private val posterExtractor = mockk<PosterExtractor>(relaxed = true)
    private val byteUploader = mockk<ByteUploader>(relaxed = true)
    private val mediaRepository = mockk<MediaRepository>(relaxed = true)
    private val ledger = mockk<BackupLedger>(relaxed = true)

    private val runner = BackupRunner(
        scanner, hasher, posterExtractor, byteUploader, mediaRepository, ledger,
    )

    private val ownerId = 1L

    private fun asset(
        id: Long,
        filename: String = "IMG_$id.jpg",
        kind: MediaKind = MediaKind.IMAGE,
        dateModified: Long = 1_700_000_000,
    ) = LocalAsset(
        mediaStoreId = id,
        uri = "content://media/external/file/$id",
        filename = filename,
        kind = kind,
        declaredSize = 1000,
        dateModified = dateModified,
        capturedAt = Instant.parse("2019-05-01T08:30:00Z"),
    )

    private fun hash(id: Long) = "%064d".format(id)

    private fun target(objectKey: String) = UploadTarget(
        url = "http://h/media/o/$objectKey?expires=1&sig=x",
        method = "PUT",
        headers = mapOf("Content-Type" to "image/jpeg"),
        objectKey = objectKey,
        expiresAt = null,
    )

    @Before
    fun setUp() {
        coEvery { ledger.findAll(ownerId) } returns emptyMap()
        coEvery { hasher.hash(any()) } answers {
            val uri = firstArg<String>()
            HashResult(hex = hash(uri.substringAfterLast('/').toLong()), byteSize = 1000)
        }
    }

    @Test
    fun `全新的一项走完整三步上传`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(alreadyExists = false, upload = target("originals/1/x.jpg"), posterUpload = null)

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(1, outcome.uploaded)
        coVerify { byteUploader.put(target("originals/1/x.jpg"), UploadSource.Local("content://media/external/file/1", 1000)) }
        coVerify { mediaRepository.commit(any()) }
        coVerify { ledger.updateState(ownerId, 1, BackupState.UPLOADED) }
    }

    @Test
    fun `台账里已是 UPLOADED 且文件没变的项连哈希都不算`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1))
        coEvery { ledger.findAll(ownerId) } returns mapOf(
            1L to BackupEntry(1, ownerId, 1_700_000_000, hash(1), 1000, BackupState.UPLOADED),
        )

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(0, outcome.uploaded)
        coVerify(exactly = 0) { hasher.hash(any()) }
        coVerify(exactly = 0) { mediaRepository.findMissing(any()) }
    }

    @Test
    fun `文件被改过时重新算哈希`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1, dateModified = 1_800_000_000))
        coEvery { ledger.findAll(ownerId) } returns mapOf(
            1L to BackupEntry(1, ownerId, 1_700_000_000, hash(1), 1000, BackupState.UPLOADED),
        )
        coEvery { mediaRepository.findMissing(any()) } returns emptyList()

        runner.run(ownerId) { _, _ -> }

        coVerify(exactly = 1) { hasher.hash(any()) }
    }

    @Test
    fun `查缺没报缺的项直接标记已备份，不再申请票据`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1), asset(2))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(2))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(false, target("originals/2/x.jpg"), null)

        runner.run(ownerId) { _, _ -> }

        coVerify { ledger.markUploadedByHashes(ownerId, listOf(hash(1))) }
        coVerify(exactly = 1) { mediaRepository.requestUpload(hash(2), any(), any(), any()) }
    }

    @Test
    fun `票据说已存在时跳过上传与提交`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(alreadyExists = true, upload = null, posterUpload = null)

        runner.run(ownerId) { _, _ -> }

        coVerify(exactly = 0) { byteUploader.put(any(), any()) }
        coVerify(exactly = 0) { mediaRepository.commit(any()) }
        coVerify { ledger.updateState(ownerId, 1, BackupState.UPLOADED) }
    }

    @Test
    fun `视频要申请并上传封面帧，提交时带上 posterObjectKey`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1, "VID_1.mp4", MediaKind.VIDEO))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), needPoster = true) } returns
            UploadTicket(false, target("originals/1/x.mp4"), target("posters/1/x.jpg"))
        coEvery { posterExtractor.extract(any()) } returns byteArrayOf(9, 9, 9)
        val command = slot<CommitCommand>()
        coEvery { mediaRepository.commit(capture(command)) } returns false

        runner.run(ownerId) { _, _ -> }

        coVerify { byteUploader.put(target("posters/1/x.jpg"), UploadSource.Bytes(byteArrayOf(9, 9, 9))) }
        assertEquals("posters/1/x.jpg", command.captured.posterObjectKey)
    }

    @Test
    fun `抽帧失败时原图照常上传，但提交里不能带 posterObjectKey`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1, "VID_1.mp4", MediaKind.VIDEO))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), needPoster = true) } returns
            UploadTicket(false, target("originals/1/x.mp4"), target("posters/1/x.jpg"))
        coEvery { posterExtractor.extract(any()) } returns null
        val command = slot<CommitCommand>()
        coEvery { mediaRepository.commit(capture(command)) } returns false

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(1, outcome.uploaded)
        coVerify(exactly = 1) { byteUploader.put(any(), any()) }
        assertNull(command.captured.posterObjectKey)
    }

    @Test
    fun `jpg 不需要封面帧`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(false, target("originals/1/x.jpg"), null)

        runner.run(ownerId) { _, _ -> }

        coVerify { mediaRepository.requestUpload(any(), any(), any(), needPoster = false) }
    }

    @Test
    fun `heic 需要封面帧`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1, "IMG_1.heic"))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(false, target("originals/1/x.heic"), target("posters/1/x.jpg"))

        runner.run(ownerId) { _, _ -> }

        coVerify { mediaRepository.requestUpload(any(), any(), any(), needPoster = true) }
    }

    @Test
    fun `哈希超过 500 个时分批查缺`() = runTest {
        val assets = (1L..1200L).map { asset(it) }
        coEvery { scanner.scan() } returns assets
        coEvery { mediaRepository.findMissing(any()) } returns emptyList()

        runner.run(ownerId) { _, _ -> }

        // 1200 → 500 + 500 + 200
        coVerify(exactly = 3) { mediaRepository.findMissing(any()) }
        coVerify { mediaRepository.findMissing(match { it.size == 500 }) }
        coVerify { mediaRepository.findMissing(match { it.size == 200 }) }
    }

    @Test
    fun `单项失败不影响后续项，标记为 FAILED 等下次重试`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1), asset(2))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1), hash(2))
        coEvery { mediaRepository.requestUpload(hash(1), any(), any(), any()) } throws
            AppException(CommonErrorCode.INTERNAL_ERROR)
        coEvery { mediaRepository.requestUpload(hash(2), any(), any(), any()) } returns
            UploadTicket(false, target("originals/2/x.jpg"), null)

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(1, outcome.uploaded)
        assertEquals(1, outcome.failed)
        coVerify { ledger.updateState(ownerId, 1, BackupState.FAILED) }
        coVerify { ledger.updateState(ownerId, 2, BackupState.UPLOADED) }
    }

    @Test
    fun `415 的项标记为 UNSUPPORTED，不再重试`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } throws
            AppException(MediaErrorCode.UNSUPPORTED_MEDIA_KIND)

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(1, outcome.skipped)
        coVerify { ledger.updateState(ownerId, 1, BackupState.UNSUPPORTED) }
    }

    @Test
    fun `断网时立刻停止整轮，剩下的留到下次`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1), asset(2), asset(3))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1), hash(2), hash(3))
        coEvery { mediaRepository.requestUpload(hash(1), any(), any(), any()) } throws
            AppException(CommonErrorCode.NETWORK_UNAVAILABLE)

        val outcome = runner.run(ownerId) { _, _ -> }

        assertTrue(outcome.interrupted)
        // 没有继续尝试第二、三项——断网时逐个重试只是白耗电
        coVerify(exactly = 1) { mediaRepository.requestUpload(any(), any(), any(), any()) }
    }

    @Test
    fun `进度按已完成项数回调`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1), asset(2))
        coEvery { mediaRepository.findMissing(any()) } returns listOf(hash(1), hash(2))
        coEvery { mediaRepository.requestUpload(any(), any(), any(), any()) } returns
            UploadTicket(false, target("originals/x.jpg"), null)
        val progress = mutableListOf<Pair<Int, Int>>()

        runner.run(ownerId) { done, total -> progress += done to total }

        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), progress)
    }

    @Test
    fun `本机文件读不到时跳过该项，不中断整轮`() = runTest {
        coEvery { scanner.scan() } returns listOf(asset(1), asset(2))
        coEvery { hasher.hash("content://media/external/file/1") } throws
            AppException(CommonErrorCode.LOCAL_MEDIA_UNREADABLE)
        coEvery { mediaRepository.findMissing(any()) } returns emptyList()

        val outcome = runner.run(ownerId) { _, _ -> }

        assertEquals(1, outcome.skipped)
        coVerify { mediaRepository.findMissing(listOf(hash(2))) }
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*BackupRunnerTest"`
Expected: FAIL，`Unresolved reference: BackupRunner`

- [ ] **Step 3: 写实现**

`application/backup/BackupRunner.kt`：

```kotlin
package com.echoes.album.application.backup

import com.echoes.album.common.constants.MediaConstants
import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.error.MediaErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.backup.BackupEntry
import com.echoes.album.domain.model.backup.BackupState
import com.echoes.album.domain.model.backup.CommitCommand
import com.echoes.album.domain.model.backup.LocalAsset
import com.echoes.album.domain.model.backup.UploadSource
import com.echoes.album.domain.port.ByteUploader
import com.echoes.album.domain.port.ContentHasher
import com.echoes.album.domain.port.LocalMediaScanner
import com.echoes.album.domain.port.PosterExtractor
import com.echoes.album.domain.repository.BackupLedger
import com.echoes.album.domain.repository.MediaRepository
import com.echoes.album.domain.service.PosterPolicy
import javax.inject.Inject

/** 一轮补传的结果。 */
data class BackupOutcome(
    val uploaded: Int = 0,
    /** 跳过的：不支持的格式、读不到的本机文件。这些不算失败，也不该反复重试。 */
    val skipped: Int = 0,
    val failed: Int = 0,
    /** 断网导致中途停止。调用方据此让 WorkManager 排队重试。 */
    val interrupted: Boolean = false,
)

/**
 * 「打开即同步」的全部编排。spec 4.2 的四条需求都落在这一个类里：
 *
 * - **自动发现未备份项**：扫描 + 查缺
 * - **原图原样**：全程只搬字节，不碰内容
 * - **去重**：本地台账（省掉重复算哈希）+ 服务端查缺（权威判断）
 * - **续传 / 补齐**：台账里非 UPLOADED 的项下次打开自然会再走一遍
 *
 * 服务端不保存任何同步会话，所以这里也不需要断点记录——**每次从头跑一遍就是续传**。
 */
class BackupRunner @Inject constructor(
    private val scanner: LocalMediaScanner,
    private val hasher: ContentHasher,
    private val posterExtractor: PosterExtractor,
    private val byteUploader: ByteUploader,
    private val mediaRepository: MediaRepository,
    private val ledger: BackupLedger,
) {

    suspend fun run(ownerId: Long, onProgress: (done: Int, total: Int) -> Unit): BackupOutcome {
        val assets = scanner.scan()
        val known = ledger.findAll(ownerId)

        var skipped = 0
        val pending = mutableListOf<PendingItem>()

        // ① 只给「新增的」和「改动过的」算哈希。已确认备份过的连文件都不打开——
        //    这是「反复打开 App 不会重复上传」在体感上成立的关键：几万张照片全量重算哈希要几十分钟
        for (asset in assets) {
            val entry = known[asset.mediaStoreId]
            if (entry != null && entry.dateModified == asset.dateModified) {
                when (entry.state) {
                    BackupState.UPLOADED, BackupState.UNSUPPORTED -> continue
                    BackupState.PENDING, BackupState.FAILED ->
                        pending += PendingItem(asset, entry.contentHash, entry.byteSize)
                }
                continue
            }
            val hashed = runCatching { hasher.hash(asset.uri) }.getOrElse {
                // 文件在扫描与读取之间被删了，或权限被撤销。跳过，下轮再说
                skipped++
                continue
            }
            ledger.upsert(
                BackupEntry(
                    mediaStoreId = asset.mediaStoreId,
                    ownerId = ownerId,
                    dateModified = asset.dateModified,
                    contentHash = hashed.hex,
                    byteSize = hashed.byteSize,
                    state = BackupState.PENDING,
                ),
            )
            pending += PendingItem(asset, hashed.hex, hashed.byteSize)
        }

        // ② 问服务端哪些还缺。分批是硬约束：一次超过 500 个哈希会被 400 拒掉
        val missingHashes = mutableSetOf<String>()
        for (batch in pending.map { it.contentHash }.distinct()
            .chunked(MediaConstants.SYNC_CHECK_MAX_HASHES)) {
            val missing = try {
                mediaRepository.findMissing(batch)
            } catch (ex: AppException) {
                return BackupOutcome(skipped = skipped, interrupted = true)
            }
            missingHashes += missing
            // 服务端说不缺的，本地一次性记成已备份，下次连查缺都省了
            ledger.markUploadedByHashes(ownerId, batch - missing.toSet())
        }

        val queue = pending.filter { it.contentHash in missingHashes }
        onProgress(0, queue.size)

        // ③ 逐项三步上传
        var uploaded = 0
        var failed = 0
        for ((index, item) in queue.withIndex()) {
            when (uploadOne(ownerId, item)) {
                ItemResult.SUCCESS -> uploaded++
                ItemResult.UNSUPPORTED -> skipped++
                ItemResult.FAILED -> failed++
                // 断网了就整轮停下：后面每一项都会以同样的方式失败，
                // 逐个重试只是白白耗电，而且会把台账全刷成 FAILED
                ItemResult.OFFLINE -> return BackupOutcome(uploaded, skipped, failed, interrupted = true)
            }
            onProgress(index + 1, queue.size)
        }
        return BackupOutcome(uploaded, skipped, failed, interrupted = false)
    }

    private suspend fun uploadOne(ownerId: Long, item: PendingItem): ItemResult {
        val asset = item.asset
        return try {
            val needPoster = PosterPolicy.needsPoster(asset.filename)
            val ticket = mediaRepository.requestUpload(
                contentHash = item.contentHash,
                filename = asset.filename,
                fileSize = item.byteSize,
                needPoster = needPoster,
            )

            if (ticket.alreadyExists) {
                ledger.updateState(ownerId, asset.mediaStoreId, BackupState.UPLOADED)
                return ItemResult.SUCCESS
            }

            val upload = ticket.upload
                ?: throw AppException(CommonErrorCode.MALFORMED_RESPONSE, "票据里没有上传地址")

            byteUploader.put(upload, UploadSource.Local(asset.uri, item.byteSize))

            // 封面帧抽不出来就不传、也不在提交里带它的键——带了会被服务端以
            // STORAGE_3005（文件尚未上传完成）拒掉，把一次本可成功的备份变成失败
            val posterObjectKey = ticket.posterUpload?.let { posterTarget ->
                posterExtractor.extract(asset)?.let { bytes ->
                    byteUploader.put(posterTarget, UploadSource.Bytes(bytes))
                    posterTarget.objectKey
                }
            }

            mediaRepository.commit(
                CommitCommand(
                    objectKey = upload.objectKey,
                    contentHash = item.contentHash,
                    filename = asset.filename,
                    capturedAt = asset.capturedAt,
                    posterObjectKey = posterObjectKey,
                ),
            )
            ledger.updateState(ownerId, asset.mediaStoreId, BackupState.UPLOADED)
            ItemResult.SUCCESS
        } catch (ex: AppException) {
            when (ex.errorCode) {
                MediaErrorCode.UNSUPPORTED_MEDIA_KIND -> {
                    ledger.updateState(ownerId, asset.mediaStoreId, BackupState.UNSUPPORTED)
                    ItemResult.UNSUPPORTED
                }

                CommonErrorCode.NETWORK_UNAVAILABLE -> ItemResult.OFFLINE

                CommonErrorCode.LOCAL_MEDIA_UNREADABLE -> {
                    ledger.updateState(ownerId, asset.mediaStoreId, BackupState.UNSUPPORTED)
                    ItemResult.UNSUPPORTED
                }

                else -> {
                    ledger.updateState(ownerId, asset.mediaStoreId, BackupState.FAILED)
                    ItemResult.FAILED
                }
            }
        }
    }

    private data class PendingItem(
        val asset: LocalAsset,
        val contentHash: String,
        val byteSize: Long,
    )

    private enum class ItemResult { SUCCESS, UNSUPPORTED, FAILED, OFFLINE }
}
```

- [ ] **Step 4: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest --tests "*BackupRunnerTest"`
Expected: PASS（15 项）

- [ ] **Step 5: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/application/backup android/app/src/test/java/com/echoes/album/application/backup
git commit -m "feat(android): 补传编排 BackupRunner"
```

---

## Task 13: WorkManager 调度、权限流程与进度提示

**Files:**
- Create: `app/src/main/java/com/echoes/album/infrastructure/work/BackupWorker.kt`
- Create: `app/src/main/java/com/echoes/album/infrastructure/work/BackupScheduler.kt`
- Create: `app/src/main/java/com/echoes/album/ui/album/MediaPermissionGate.kt`
- Modify: `app/src/main/java/com/echoes/album/ui/album/AlbumScreen.kt`（包一层权限门 + 备份完成后刷新）
- Test: `app/src/test/java/com/echoes/album/infrastructure/work/BackupSchedulerProgressTest.kt`

**Interfaces:**
- Consumes: `BackupRunner`、`SessionStore`、`BackupProgress`、WorkManager
- Produces:
  - `class BackupWorker : CoroutineWorker`（唯一工作名 `backup-sync`）
  - `class BackupScheduler { val progress: Flow<BackupProgress>; fun enqueueNow() }`
  - `@Composable fun MediaPermissionGate(onGranted: () -> Unit, content: @Composable () -> Unit)`

> Task 8 里为 `AlbumViewModel` 预留的 `BackupScheduler` 占位在这里换成真实实现，签名保持不变（`progress: Flow<BackupProgress>` + `enqueueNow()`）。

- [ ] **Step 1: 写进度映射的失败测试**

`app/src/test/java/com/echoes/album/infrastructure/work/BackupSchedulerProgressTest.kt`：

```kotlin
package com.echoes.album.infrastructure.work

import androidx.work.Data
import androidx.work.WorkInfo
import com.echoes.album.domain.model.backup.BackupProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSchedulerProgressTest {

    private fun progressData(done: Int, total: Int): Data = Data.Builder()
        .putInt(BackupWorker.KEY_DONE, done)
        .putInt(BackupWorker.KEY_TOTAL, total)
        .build()

    @Test
    fun `运行中映射出已完成与总数`() {
        val progress = toBackupProgress(WorkInfo.State.RUNNING, progressData(3, 10))

        assertEquals(BackupProgress(done = 3, total = 10, running = true), progress)
    }

    @Test
    fun `成功结束后回到空闲`() {
        val progress = toBackupProgress(WorkInfo.State.SUCCEEDED, progressData(10, 10))

        assertTrue(progress.isIdle)
    }

    @Test
    fun `排队中但还没报进度时不显示提示条`() {
        val progress = toBackupProgress(WorkInfo.State.ENQUEUED, Data.EMPTY)

        assertTrue(progress.isIdle)
    }

    @Test
    fun `总数为零时算空闲，避免显示 0 除法的进度条`() {
        val progress = toBackupProgress(WorkInfo.State.RUNNING, progressData(0, 0))

        assertTrue(progress.isIdle)
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*BackupSchedulerProgressTest"`
Expected: FAIL，`Unresolved reference: toBackupProgress`

- [ ] **Step 3: 写 Worker 与调度器**

`infrastructure/work/BackupWorker.kt`：

```kotlin
package com.echoes.album.infrastructure.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.echoes.album.application.backup.BackupRunner
import com.echoes.album.domain.port.SessionStore
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * 跑一轮补传。
 *
 * 「打开即补传」而不是常驻后台：spec 第 5 节写明 iOS 不承诺后台实时上传、两端要一致，
 * 安卓这边也就没必要去和厂商的后台限制搏斗。
 *
 * 中途被系统杀掉不需要任何补偿逻辑——台账里没标 UPLOADED 的项下次打开自然会重来。
 */
@HiltWorker
class BackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val backupRunner: BackupRunner,
    private val sessionStore: SessionStore,
) : CoroutineWorker(context, params) {

    companion object {
        const val UNIQUE_NAME = "backup-sync"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
    }

    override suspend fun doWork(): Result {
        val session = sessionStore.session.first() ?: return Result.success()

        val outcome = backupRunner.run(session.account.id) { done, total ->
            setProgressAsync(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
        }

        // 断网中断时交给 WorkManager 按退避策略重排；网络恢复后自然会接着跑剩下的
        return if (outcome.interrupted) Result.retry() else Result.success()
    }
}

/** 把 WorkManager 的状态映射成界面用的进度。抽成顶层函数是为了能脱离 Android 直接测。 */
fun toBackupProgress(state: WorkInfo.State, progress: Data): com.echoes.album.domain.model.backup.BackupProgress {
    val running = state == WorkInfo.State.RUNNING
    val done = progress.getInt(BackupWorker.KEY_DONE, 0)
    val total = progress.getInt(BackupWorker.KEY_TOTAL, 0)
    return com.echoes.album.domain.model.backup.BackupProgress(
        done = done,
        total = total,
        running = running && total > 0,
    )
}
```

（`toBackupProgress` 需要 `import androidx.work.WorkInfo`。）

`infrastructure/work/BackupScheduler.kt`：

```kotlin
package com.echoes.album.infrastructure.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.echoes.album.domain.model.backup.BackupProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 补传的调度入口。
 *
 * `ExistingWorkPolicy.KEEP`：用户反复切前后台会反复调 [enqueueNow]，
 * 用 REPLACE 的话每次都会把正在跑的那一轮打断重来，几万张照片永远传不完。
 */
@Singleton
class BackupScheduler @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val workManager = WorkManager.getInstance(context)

    val progress: Flow<BackupProgress> =
        workManager.getWorkInfosForUniqueWorkFlow(BackupWorker.UNIQUE_NAME)
            .map { infos ->
                val info = infos.firstOrNull() ?: return@map BackupProgress.Idle
                toBackupProgress(info.state, info.progress)
            }

    fun enqueueNow() {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(
                Constraints.Builder()
                    // 只要有网就传。不限 UNMETERED：spec 要的是「拿到即可用」，
                    // 默认只在 WiFi 传会让用户以为 App 坏了。省流量的开关留给后续迭代
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        workManager.enqueueUniqueWork(BackupWorker.UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
    }
}
```

- [ ] **Step 4: 写权限门并接进网格页**

`ui/album/MediaPermissionGate.kt`：

```kotlin
package com.echoes.album.ui.album

import android.Manifest
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.echoes.album.ui.theme.EchoesColors
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.MultiplePermissionsState
import com.google.accompanist.permissions.rememberMultiplePermissionsState

/**
 * 相册权限门。授权后调 [onGranted]（由调用方去排补传任务），未授权时给一句人话解释。
 *
 * `ACCESS_MEDIA_LOCATION` 一起要：没有它系统会返回抹掉定位信息的副本，
 * 那就不是「原图原样」了。它被拒绝时仍然继续——照片本身完整，只是少了定位 EXIF，
 * 为这个把整个备份卡住得不偿失。
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun MediaPermissionGate(
    onGranted: () -> Unit,
    content: @Composable () -> Unit,
) {
    val permissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }
    val state: MultiplePermissionsState = rememberMultiplePermissionsState(permissions)

    // 只要读相册的那几个给了就能开工，ACCESS_MEDIA_LOCATION 缺了不阻塞
    val canRead = state.permissions
        .filter { it.permission != Manifest.permission.ACCESS_MEDIA_LOCATION }
        .all { it.status.isGranted }

    LaunchedEffect(canRead) {
        if (canRead) onGranted() else state.launchMultiplePermissionRequest()
    }

    if (canRead) {
        content()
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(EchoesColors.Background)
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "需要访问相册",
                color = EchoesColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = "允许后，App 会自动把手机里还没备份的照片和视频传到你自己的服务器",
                color = EchoesColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Button(
                onClick = { state.launchMultiplePermissionRequest() },
                colors = ButtonDefaults.buttonColors(containerColor = EchoesColors.Accent),
            ) {
                Text("去授权")
            }
        }
    }
}
```

`ui/album/AlbumScreen.kt` 的改动：把整个 `Box` 包进权限门，并在备份从「运行中」变成「空闲」时刷新一次列表。

在 `AlbumScreen` 的函数体开头替换为：

```kotlin
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()

    // 备份跑完一轮就刷新：新传上去的老照片要出现在正确的历史位置，
    // 不刷新的话用户得手动杀进程重进才看得到
    var wasRunning by remember { mutableStateOf(false) }
    LaunchedEffect(state.backupProgress.running) {
        if (wasRunning && !state.backupProgress.running) viewModel.refresh()
        wasRunning = state.backupProgress.running
    }

    MediaPermissionGate(onGranted = viewModel::startBackup) {
        // …原来 Box { } 的全部内容放这里…
    }
```

并在 `AlbumViewModel` 里补一个方法：

```kotlin
    /** 权限就绪后由界面调用。重复调用是安全的：唯一工作名 + KEEP 策略。 */
    fun startBackup() = backupScheduler.enqueueNow()
```

- [ ] **Step 5: 跑测试确认全绿**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS（含新增 `BackupSchedulerProgressTest` 4 项）

- [ ] **Step 6: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/infrastructure/work android/app/src/main/java/com/echoes/album/ui/album android/app/src/test/java/com/echoes/album/infrastructure/work
git commit -m "feat(android): 打开即补传的调度、权限流程与进度提示"
```

---

## Task 14: 管理员建号（最小实现）

> spec 3、4.1 与验收标准第 1 条要求「管理员能创建家庭成员账号」。这里只做能满足该条的最小界面：
> 账号列表 + 一个建号表单。**不做**改密、停用、删除、角色分配——spec 没要求。

**Files:**
- Create: `app/src/main/java/com/echoes/album/application/account/CreateAccountUseCase.kt`
- Create: `app/src/main/java/com/echoes/album/application/account/ListAccountsUseCase.kt`
- Create: `app/src/main/java/com/echoes/album/ui/account/AccountViewModel.kt`
- Create: `app/src/main/java/com/echoes/album/ui/account/AccountScreen.kt`
- Test: `app/src/test/java/com/echoes/album/ui/account/AccountViewModelTest.kt`

**Interfaces:**
- Consumes: `AccountRepository`、`UsernameValidator`、`PasswordValidator`
- Produces:
  - `class CreateAccountUseCase { suspend operator fun invoke(username, password, nickname): Account }`
  - `class ListAccountsUseCase { suspend operator fun invoke(): List<Account> }`
  - `data class AccountUiState(accounts, username, password, nickname, submitting, errorMessage)`
  - `class AccountViewModel { val uiState; fun onUsernameChange/onPasswordChange/onNicknameChange/submit() }`
  - `@Composable fun AccountScreen(onBack: () -> Unit)`

- [ ] **Step 1: 写 ViewModel 的失败测试**

`app/src/test/java/com/echoes/album/ui/account/AccountViewModelTest.kt`：

```kotlin
package com.echoes.album.ui.account

import com.echoes.album.application.account.CreateAccountUseCase
import com.echoes.album.application.account.ListAccountsUseCase
import com.echoes.album.common.error.UserErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.model.auth.UserRole
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class AccountViewModelTest {

    private val createAccount = mockk<CreateAccountUseCase>()
    private val listAccounts = mockk<ListAccountsUseCase>()
    private val dispatcher = StandardTestDispatcher()

    private val admin = Account(1, "admin", null, UserRole.ADMIN)
    private val mama = Account(2, "mama", "妈妈", UserRole.USER)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { listAccounts() } returns listOf(admin)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `进入页面时拉账号列表`() = runTest {
        val viewModel = AccountViewModel(createAccount, listAccounts)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(admin), viewModel.uiState.value.accounts)
    }

    @Test
    fun `建号成功后清空表单并刷新列表`() = runTest {
        coEvery { createAccount("mama", "secret123", "妈妈") } returns mama
        coEvery { listAccounts() } returnsMany listOf(listOf(admin), listOf(admin, mama))

        val viewModel = AccountViewModel(createAccount, listAccounts)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onUsernameChange("mama")
        viewModel.onPasswordChange("secret123")
        viewModel.onNicknameChange("妈妈")
        viewModel.submit()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(admin, mama), viewModel.uiState.value.accounts)
        assertEquals("", viewModel.uiState.value.username)
        assertEquals("", viewModel.uiState.value.password)
    }

    @Test
    fun `用户名被占用时显示服务端提示语`() = runTest {
        coEvery { createAccount(any(), any(), any()) } throws
            AppException(UserErrorCode.USERNAME_ALREADY_EXISTS)

        val viewModel = AccountViewModel(createAccount, listAccounts)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onUsernameChange("mama")
        viewModel.onPasswordChange("secret123")
        viewModel.submit()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals("用户名已被占用", viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `本地校验不过时不发请求`() = runTest {
        val viewModel = AccountViewModel(createAccount, listAccounts)
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onUsernameChange("ab")
        viewModel.onPasswordChange("secret123")
        viewModel.submit()
        dispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 0) { createAccount(any(), any(), any()) }
        assertEquals("用户名为 4-20 位字母、数字或下划线", viewModel.uiState.value.errorMessage)
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `./gradlew :app:testDebugUnitTest --tests "*AccountViewModelTest"`
Expected: FAIL，`Unresolved reference: AccountViewModel`

- [ ] **Step 3: 写用例与 ViewModel**

`application/account/CreateAccountUseCase.kt`：

```kotlin
package com.echoes.album.application.account

import com.echoes.album.common.error.CommonErrorCode
import com.echoes.album.common.exception.AppException
import com.echoes.album.common.validation.PasswordValidator
import com.echoes.album.common.validation.UsernameValidator
import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.repository.AccountRepository
import javax.inject.Inject

/** 管理员建号。校验规则与后端 DTO 一致，先本地拦一道。 */
class CreateAccountUseCase @Inject constructor(
    private val accountRepository: AccountRepository,
) {

    suspend operator fun invoke(username: String, password: String, nickname: String?): Account {
        if (!UsernameValidator.isValid(username)) {
            throw AppException(CommonErrorCode.INVALID_PARAM, "用户名为 4-20 位字母、数字或下划线")
        }
        if (!PasswordValidator.isValid(password)) {
            throw AppException(CommonErrorCode.INVALID_PARAM, "密码长度需在 6-64 位之间")
        }
        return accountRepository.create(username, password, nickname)
    }
}
```

`application/account/ListAccountsUseCase.kt`：

```kotlin
package com.echoes.album.application.account

import com.echoes.album.domain.model.auth.Account
import com.echoes.album.domain.repository.AccountRepository
import javax.inject.Inject

class ListAccountsUseCase @Inject constructor(
    private val accountRepository: AccountRepository,
) {
    suspend operator fun invoke(): List<Account> = accountRepository.list()
}
```

`ui/account/AccountViewModel.kt`：

```kotlin
package com.echoes.album.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echoes.album.application.account.CreateAccountUseCase
import com.echoes.album.application.account.ListAccountsUseCase
import com.echoes.album.common.exception.AppException
import com.echoes.album.domain.model.auth.Account
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountUiState(
    val accounts: List<Account> = emptyList(),
    val username: String = "",
    val password: String = "",
    val nickname: String = "",
    val submitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val canSubmit: Boolean get() = !submitting && username.isNotBlank() && password.isNotBlank()
}

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val createAccount: CreateAccountUseCase,
    private val listAccounts: ListAccountsUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun onUsernameChange(value: String) =
        _uiState.update { it.copy(username = value, errorMessage = null) }

    fun onPasswordChange(value: String) =
        _uiState.update { it.copy(password = value, errorMessage = null) }

    fun onNicknameChange(value: String) =
        _uiState.update { it.copy(nickname = value, errorMessage = null) }

    fun submit() {
        val state = _uiState.value
        if (state.submitting) return
        _uiState.update { it.copy(submitting = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                createAccount(state.username.trim(), state.password, state.nickname.trim().ifBlank { null })
            }
                .onSuccess {
                    _uiState.update {
                        it.copy(submitting = false, username = "", password = "", nickname = "")
                    }
                    refresh()
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            submitting = false,
                            errorMessage = (error as? AppException)?.message ?: "创建失败",
                        )
                    }
                }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            runCatching { listAccounts() }
                .onSuccess { accounts -> _uiState.update { it.copy(accounts = accounts) } }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(errorMessage = (error as? AppException)?.message ?: "加载失败")
                    }
                }
        }
    }
}
```

- [ ] **Step 4: 写界面**

`ui/account/AccountScreen.kt`：

```kotlin
package com.echoes.album.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echoes.album.ui.theme.EchoesColors

/** 成员管理：上面是建号表单，下面是已有账号。仅管理员可见（入口在网格页的溢出菜单里）。 */
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EchoesColors.Background)
            .systemBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = EchoesColors.TextPrimary,
                )
            }
            Text(
                text = "成员管理",
                color = EchoesColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
            )
        }

        Spacer(Modifier.height(16.dp))
        AccountField(state.username, viewModel::onUsernameChange, "用户名")
        Spacer(Modifier.height(10.dp))
        AccountField(state.password, viewModel::onPasswordChange, "初始密码")
        Spacer(Modifier.height(10.dp))
        AccountField(state.nickname, viewModel::onNicknameChange, "昵称（可留空）")

        state.errorMessage?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = EchoesColors.Accent, style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = viewModel::submit,
            enabled = state.canSubmit,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = MaterialTheme.shapes.small,
            colors = ButtonDefaults.buttonColors(containerColor = EchoesColors.Accent),
        ) {
            Text("创建账号")
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = EchoesColors.Divider)
        LazyColumn(Modifier.fillMaxWidth()) {
            items(state.accounts, key = { it.id }) { account ->
                Column(Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = account.displayName,
                        color = EchoesColors.TextPrimary,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "${account.username} · ${if (account.isAdmin) "管理员" else "成员"}",
                        color = EchoesColors.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountField(value: String, onValueChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = EchoesColors.TextPrimary,
            unfocusedTextColor = EchoesColors.TextPrimary,
            focusedContainerColor = EchoesColors.Surface,
            unfocusedContainerColor = EchoesColors.Surface,
            focusedBorderColor = EchoesColors.Accent,
            unfocusedBorderColor = EchoesColors.Divider,
            focusedLabelColor = EchoesColors.Accent,
            unfocusedLabelColor = EchoesColors.TextSecondary,
            cursorColor = EchoesColors.Accent,
        ),
    )
}
```

- [ ] **Step 5: 跑全量测试并编译**

Run: `./gradlew :app:testDebugUnitTest && ./gradlew :app:assembleDebug`
Expected: 测试全绿；`BUILD SUCCESSFUL`

- [ ] **Step 6: 提交**

```bash
git add android/app/src/main/java/com/echoes/album/{application/account,ui/account} android/app/src/test/java/com/echoes/album/ui/account
git commit -m "feat(android): 管理员建号"
```

---

## Task 15: 端到端验收与工程文档

**Files:**
- Create: `android/README.md`
- Test: 手动执行 spec 第 7 节的 8 条验收标准

**Interfaces:**
- Consumes: 前 14 个任务的全部产物
- Produces: 可交付的 debug APK + 与后端 README 同风格的工程文档

- [ ] **Step 1: 起后端**

```bash
cd D:/proje/Echoes-of-Time
./mvnw install -DskipTests
./mvnw -pl echoes-web spring-boot:run
```

**关键一步**：手机与开发机在同一局域网时，后端必须监听 `0.0.0.0`（Spring Boot 默认如此），
并把 `ECHOES_STORAGE_PUBLIC_BASE_URL` 指到开发机的**局域网 IP** 而不是 `localhost`：

```bash
ECHOES_STORAGE_PUBLIC_BASE_URL=http://192.168.1.9:8080 ./mvnw -pl echoes-web spring-boot:run
```

不改这一项的话，下发给手机的签名 URL 会是 `http://localhost:8080/...`，手机上的 `localhost` 是它自己，
**上传和缩略图会全部失败**——这是本地联调最容易踩的一个坑。

用 `curl` 确认接口活着：

```bash
curl -s http://192.168.1.9:8080/actuator/health
curl -s -X POST http://192.168.1.9:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123456"}'
```

- [ ] **Step 2: 装 App 并跑通全量测试**

```bash
cd android
./gradlew :app:testDebugUnitTest    # 全部单元测试 + 架构测试
./gradlew :app:installDebug         # 装到已连接的设备/模拟器
```

Expected: 测试全绿；App 出现在桌面

- [ ] **Step 3: 逐条走 spec 第 7 节的验收标准**

| # | 验收项 | 怎么验 | 预期 |
|---|--------|--------|------|
| 1 | 管理员能创建至少两个账号；两人各自登录只看到自己的内容 | 用 `admin/admin123456` 登录 → 溢出菜单「成员管理」→ 建 `mama` 与 `baba` → 分别登录 | 各自网格互不可见；`mama` 登录时看不到 `baba` 的照片 |
| 2 | 历史照片/视频能被补传 | 授权后停在网格页 | 顶部出现「正在备份 X/Y」，数字递增；传完后网格出现内容 |
| 3 | 老照片排在正确的历史时间位置 | 相册里放一张 2019 年的照片 | 它排在按拍摄时间倒序的正确位置，而不是最前面 |
| 4 | 上传的是原图原样 | 见 Step 4 的比对命令 | 服务端文件的 SHA-256 与手机上的完全一致 |
| 5 | 网格流畅；大图能左右滑动；视频能播放 | 快速滚动网格 → 点开 → 左右滑 → 滑到视频 | 滚动不掉帧（网格加载的是 512 缩略图）；pager 左右切换；视频自动播放 |
| 6 | 中途切走或断网，重开能继续补传，最终传全 | 备份到一半按 Home 键 / 开飞行模式 → 重开 App | 从剩下的项继续，不从头再来 |
| 7 | 反复打开 App 同一张照片不重复上传 | 备份完成后杀进程重开三次 | 顶部提示条不出现（`total=0`）；服务端 `media_item` 行数不变 |
| 8 | iOS 与安卓体验一致 | 本迭代只交付安卓 | 记录为跨端约束，iOS 端按同一份 spec 与同一套接口实现 |

- [ ] **Step 4: 用 SQL 与哈希验证「原图保真」与「不重复上传」**

```bash
# 服务端存了几条（重开 App 三次后再查一遍，行数必须不变 → 验收第 7 条）
psql -d echoes_of_time -c "SELECT owner_id, count(*), sum(file_size) FROM media_item GROUP BY owner_id;"

# 拍摄时间来源分布：EXIF/客户端上报的应占绝大多数，UPLOAD_TIME 越少越好 → 验收第 3 条
psql -d echoes_of_time -c "SELECT captured_at_source, count(*) FROM media_item GROUP BY captured_at_source;"

# 原图保真：库里存的哈希就是文件名，直接算落盘文件的 SHA-256 比对 → 验收第 4 条
psql -d echoes_of_time -t -c "SELECT storage_key, content_hash FROM media_item LIMIT 5;" | while read key _ hash; do
  actual=$(sha256sum "data/media/$key" | cut -d' ' -f1)
  [ "$actual" = "$hash" ] && echo "OK   $key" || echo "FAIL $key ($actual != $hash)"
done
```

Expected: 全部 `OK`；重复打开 App 后 `count(*)` 不变

- [ ] **Step 5: 验证缩略图覆盖率**

```sql
-- 视频与 HEIC 应该都有 poster_key；为 null 的那些说明客户端抽帧失败，网格里会是占位图
SELECT kind, content_type,
       count(*) AS total,
       count(poster_key) AS with_poster
FROM media_item GROUP BY kind, content_type ORDER BY kind;
```

Expected: 所有 `VIDEO` 行与 `image/heic` 行的 `with_poster` 接近 `total`（个别设备解不开的编码可以为 0，但不应成片缺失）

- [ ] **Step 6: 写工程 README**

`android/README.md`，结构对齐后端 README：

```markdown
# Echoes of Time · Android

自建私人相册的安卓客户端。产品需求见 `../spec/`，实现方案见 `../plan/`。

## 技术栈

Kotlin 2.0 · Jetpack Compose (Material 3) · Hilt · Retrofit + OkHttp + kotlinx.serialization
· Room · WorkManager · Coil 3 · Media3 ExoPlayer · DataStore
· minSdk 29 / targetSdk 35 / JDK 17

## 分层约定

`com.echoes.album` 按 **DDD 四层**组织，外加一个横切基础包 `common`：

    common/          与业务无关的公共组件：错误码契约、统一响应信封、
                     业务异常、Room 实体基类、参数校验、常量
    ui/              Compose 屏幕与 ViewModel
    application/     用例服务（编排）
    domain/          model / repository / service / port
    infrastructure/  remote / persistence / media / session / work / di

**依赖方向：`ui → application → domain ← infrastructure`。** domain 是圆心，谁都能依赖它，它谁都不依赖。
`common` 是横切工具包，四层都能依赖它，**它不依赖任何一层**。

这不是靠自觉——`ArchitectureTest`（Konsist）会在 `./gradlew test` 阶段把违规的构建打红。

### 定位规则

| 放什么 | 放哪 |
|--------|------|
| Compose 屏幕、ViewModel、UiState | `ui/<feature>/` |
| 用例服务 | `application/<feature>/` |
| 实体、值对象、枚举 | `domain/model/<feature>/` |
| 仓储**接口** | `domain/repository/` |
| 仓储**实现** | `infrastructure/remote/` 或 `infrastructure/persistence/`，类名带技术前缀 |
| 纯领域规则 | `domain/service/`（如 `PosterPolicy`、`MediaTypeResolver`） |
| 出站端口 | `domain/port/`（`LocalMediaScanner`、`ContentHasher`、`PosterExtractor`、`ByteUploader`、`SessionStore`） |
| 端口实现 | `infrastructure/<技术>/`，如 `MediaStoreScanner`、`OkHttpByteUploader` |
| 错误码 | `common/error/`，取值与后端发布的字符串一一对应 |
| Hilt Module | `infrastructure/di/` |

### 一处有意保留的例外

`domain` 允许 import `java.time.*` 与 `kotlinx.coroutines.flow.Flow`——端口签名要表达
「持续变化的值」，自造一套流抽象只增加转换代码。这条在 `ArchitectureTest` 里精确开口，
除此之外 domain 不许出现任何 Android 或网络框架符号。

## 本地运行

先按 `../README.md` 起后端。**局域网联调时必须把 `ECHOES_STORAGE_PUBLIC_BASE_URL`
指到开发机的局域网 IP**，否则下发的签名 URL 里是 `localhost`，手机会连到它自己。

    ./gradlew :app:installDebug

App 登录页第一栏填服务器地址（如 `http://192.168.1.9:8080`），
它会被持久化，换台手机或重装只需再填一次。

## 跑测试

    ./gradlew :app:testDebugUnitTest

全部是单元测试，不需要设备也不需要后端：涉及 Android 框架的用 Robolectric，
涉及网络的用 MockWebServer，涉及端口的用 MockK 造替身。

## 与后端的契约要点

字节不经过业务后端：后端只下发签名 URL，客户端拿 URL 直接读写存储。

1. `POST /api/auth/login` 拿 token（30 天有效）
2. 扫描本机相册，算 SHA-256，**分批（≤500）** 调 `POST /api/media/sync/check`
3. 对返回的 `missing` 逐项走三步上传：申请票据 → PUT 裸字节 → 提交入库
4. 浏览：`GET /api/media?size=60`，`nextCursor` 原样回传

**几条不能破的约束**（破了会静默出错或丢数据）：

- **不做任何压缩转码**。原图保真是硬约束，`MediaStore.setRequireOriginal` 也不能省——
  不调它拿到的是抹掉定位信息的副本，字节与原文件不同。
- **不用 multipart**。对象端点只收裸字节，multipart 请求会被服务端过滤器直接拒掉。
- **签名 URL 上不带 `Authorization`**。用不含 `AuthInterceptor` 的 `@ObjectClient`。
- **`needPoster` 的判据是「服务端解不开的格式」**，即扩展名不在
  `jpg/jpeg/png/gif/bmp/webp` 里的全都要——不只是视频和 HEIC，DNG 也要。
  见 `PosterPolicy`。
- **抽帧失败时提交里不能带 `posterObjectKey`**，否则服务端回 `STORAGE_3005`，
  一次本可成功的备份变成失败。
- **媒体列表不落盘缓存**。`originalUrl` / `thumbnailUrl` 6 小时就过期。
- **图片缓存键要去掉查询串**。每次下发的 URL 签名都不同，拿完整 URL 当键等于关掉缓存。

## 写新功能时的约定

1. **新增 feature**：按上面的「定位规则」在四层里各建一个 `<feature>` 子包。
   写完跑 `./gradlew test`，`ArchitectureTest` 会告诉你有没有放错。
2. **数据类一律 `data class`**，字段全 `val`。
3. **错误处理**：底层抛 `AppException(ErrorCode)`；UI 层只负责显示 `message`。
   不要在中间层 catch 后返回 null 把失败吞掉。
4. **错误码**：新增时在 `common/error/` 下加枚举，**编码必须与后端发布的一致**；
   客户端独有的用 `CLIENT_` 前缀。
5. **访问外部世界**：一律经由 `domain/port/` 下的端口，不要在 application 层直接依赖 infrastructure。
6. **改表结构**：新增 Room `Migration` 并把 version 加一，**不要**用
   `fallbackToDestructiveMigration()`——台账被清等于全相册重算哈希。
7. **接口调用**：一律经过 `apiCall { }` 解信封，不要各自 `if (success)`。

## 不在本迭代范围内

删除 / 多选、上传进度详情页、失败列表与手动重试、去重的用户可见提示、
照片信息查看、存储用量、共享相册、网页端与搜索。见 `../spec/01-iteration-1-mvp.md` 第 6 节。
```

- [ ] **Step 7: 提交**

```bash
git add android/README.md
git commit -m "docs(android): 工程说明与契约要点"
```

---

## Self-Review

**1. spec 覆盖检查**

| spec 条目 | 落在哪 |
|-----------|--------|
| 4.1 管理员创建账号 | Task 14 |
| 4.1 用户登录 / 退出 | Task 6、7（登录）；Task 8 溢出菜单（退出） |
| 4.1 登录状态保持 | Task 6 `DataStoreSessionStore`（30 天 JWT 持久化） |
| 4.1 内容按用户隔离 | 服务端按 `uid` claim 隔离；客户端台账按 `owner_id` 隔离（Task 10） |
| 4.2 启动后自动扫描识别未备份项 | Task 11 `MediaStoreScanner` + Task 12 `BackupRunner` ①② |
| 4.2 自动上传、原图不压缩 | Task 11 `OkHttpByteUploader` + `openOriginalStream`（`setRequireOriginal`） |
| 4.2 去重（静默） | Task 12：本地台账 + 服务端 `sync/check`；不做 UI 提示 |
| 4.2 断点续传 / 漏传补齐 | Task 12：非 UPLOADED 的项下次自然重跑；Task 13 `Result.retry()` |
| 4.2 首次全量补传、分批后台推进 | Task 13 `BackupWorker`（唯一工作 + KEEP） |
| 4.3 网格缩略图、拍摄时间倒序 | Task 8 |
| 4.3 大图 / 视频详情 | Task 9 |
| 4.3 左右滑动切换 | Task 9 `HorizontalPager` |
| 4.3 视频播放 | Task 9 `VideoPlayer`（Media3） |
| 4.4 失败项下次重试 | Task 12 `BackupState.FAILED` → 下轮进队列 |
| 4.4 无网/弱网不崩溃 | Task 5 `NETWORK_UNAVAILABLE` 映射；Task 12 `interrupted` 早停 |
| 5 原图保真 | 全局约束 + Task 11 |
| 5 性能感受（缩略图而非原图） | Task 8 用 `thumbnailUrl`（服务端 512 派生图） |
| 5 两平台一致 | 同一套接口与同一份 spec；Task 15 记录 |
| 8-1 首次备份极简提示 | Task 13（用户已选「网格顶部一条」） |
| 8-2 登录失效策略 | 30 天 JWT；401 → 清会话回登录页（Task 5/6） |
| 8-3 手机删除后云端保留 | 客户端从不调删除接口，云端天然保留 |
| 8-4 视频体积上限 | 本迭代不设限；`fileSize` 取实测值，超大视频靠 `@ObjectClient` 的 30 分钟写超时兜底 |

spec 第 6 节「明确不做」的 8 项，本计划无对应任务 —— 符合要求 7。

**2. 占位符扫描**：无 TBD / TODO / 「类似 Task N」/「加上适当的错误处理」。每个代码步骤都给了可直接粘贴的完整代码。

**3. 类型一致性核对**（跨任务引用的签名）

- `BackupScheduler.progress: Flow<BackupProgress>` / `enqueueNow()` —— Task 8 占位、Task 13 实现，签名一致 ✓
- `AlbumViewModel.startBackup()` —— Task 13 新增，被 `MediaPermissionGate` 调用 ✓
- `MediaRepository.requestUpload(contentHash, filename, fileSize, needPoster)` —— Task 4 定义、Task 8 实现、Task 12 调用 ✓
- `UploadSource.Local(uri, byteSize)` / `UploadSource.Bytes(value)` —— Task 4 定义、Task 11 消费、Task 12 构造 ✓
- `BackupLedger.markUploadedByHashes(ownerId, hashes)` —— Task 4 定义、Task 10 实现、Task 12 调用 ✓
- `ContentHasher.hash(uri): HashResult(hex, byteSize)` —— Task 4 定义、Task 11 实现、Task 12 消费 ✓
- `SessionStore` 的 7 个成员 —— Task 4 定义、Task 6 实现、Task 5（拦截器）与 Task 13（Worker）消费 ✓
- `openOriginalStream(uri)` —— Task 11 `Sha256ContentHasher.kt` 里的 internal 扩展，被 `OkHttpByteUploader` 复用 ✓
- `toBackupProgress(state, progress)` —— Task 13 定义并被自身的 `BackupScheduler` 与测试消费 ✓
- `UserRole.USER`（不是 `MEMBER`）—— 全计划统一 ✓

---

## Verification

一句话验收：**后端跑起来 → 装 App → 登录 → 停在网格页看着「正在备份 X/Y」跑完 → 照片按拍摄时间倒序出现 → 点开左右滑 → 杀进程重开，提示条不再出现。**

自动化部分：

```bash
cd android && ./gradlew :app:testDebugUnitTest    # 单元测试 + Konsist 架构测试，无需设备与后端
cd android && ./gradlew :app:assembleDebug        # 构建
```

手动部分见 Task 15 Step 3 的验收表与 Step 4 的 SQL / 哈希比对。
