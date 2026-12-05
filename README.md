# DiskScope

> Android 存储空间分析工具，帮助你快速找到占用空间最大的文件和目录。

DiskScope 是一个基于 **Kotlin + Jetpack Compose** 开发的 Android 存储空间分析工具。

设计理念参考 [WizTree](https://diskanalyzer.com/) / TreeSize，针对 Android 文件系统进行适配，通过目录树、大小排序和 Treemap 可视化，让你快速了解手机存储空间到底被什么占用了。

## ✨ Features

- 📦 **存储空间概览**

  - 总容量
  - 已使用空间
  - 剩余空间
  - 使用率
- 🔍 **快速扫描**

  - 扫描可访问的 Android 存储目录
  - 支持多扫描范围：内部存储 / SD 卡 / 应用数据 `/data` / 整个系统 `/`
  - 实时显示扫描进度
  - 文件数量 / 目录数量
  - 扫描耗时
  - 支持取消扫描
- 🚪 **受限目录直读（免权限进入 `Android/data` / `Android/obb`）**

  - 不需要 Root、Shizuku、SAF，也不需要「所有文件访问」即可进入这两个目录
  - 原理是路径改写：拦截器只匹配路径字符串，内核把它当普通名字处理（详见下文）
  - 授予「所有文件访问」后，文件与大小都能读到，并支持打开、分享、删除
- 🔓 **特权访问（Root / Shizuku）**

  - 自动探测并优先使用最高可用权限
  - Shizuku 免 Root 读取 `Android/data`、`Android/obb`
  - Root 可扫描整个磁盘（`/data`、系统分区）
  - 特权目录同样支持浏览、排序、Treemap、打开、分享、删除
  - 无法访问的目录单独计数，不混入 `0 B`
- 📱 **应用占用（免 Root 查看 `Android/data`）**

  - 基于系统 `StorageStatsManager` + 「使用情况访问」权限
  - 按应用列出「应用本体 / 数据 / 缓存」三段占用
  - 数据部分包含 `Android/data/<包名>` 与内部私有目录
  - 支持按总占用或数据占用排序、过滤系统应用
  - 按应用汇总的定量视图（只有聚合值，无文件树）；要文件树请用上面的受限目录直读
- 📁 **目录分析**

  - 按目录查看空间占用
  - 目录大小统计
  - 大小排序
  - 名称排序
  - 文件数量统计
  - 目录层级下钻
- 🗂️ **大文件查找**

  - 快速发现占用空间最大的文件
  - 支持按文件大小排序
  - 支持大小阈值筛选
- 🔎 **文件搜索**

  - 根据文件名搜索
  - 基于扫描结果进行搜索
  - 无需重复扫描文件系统
- 📊 **Treemap 可视化**

  - 通过面积表示空间占用
  - 快速定位空间占用最大的目录
  - 点击区域直接进入对应目录
  - 支持逐级下钻
- 📄 **文件操作**

  - 查看文件详情
  - 打开文件
  - 分享文件
  - 删除文件
  - 删除目录
- 🌙 **主题**

  - 浅色模式
  - 深色模式
  - 跟随系统

## 📱 Screenshots

![1788924281853](image/README/1788924281853.jpg)

![1788924298914](image/README/1788924298914.jpg)

## 🛠️ Tech Stack

- Kotlin
- Jetpack Compose
- Material 3
- AndroidX
- Kotlin Coroutines
- ViewModel
- StateFlow
- Navigation Compose

## 🏗️ Architecture

分层架构，扫描通道通过 `Lister` 抽象与上层解耦：

```text
UI
 │
 ▼
ViewModel
 │
 ▼
Repository
 │
 ├──────────────► AccessManager ──► 权限探测 / 卷发现 / 会话生命周期
 ▼                                  │
StorageScanner                      │
 │                                  │
 ▼                                  ▼
Lister ◄──────────────── DirectLister / ShellLister
 │                                  │
 ▼                                  ▼
Android File System         File API / su / Shizuku
```

核心模块：

```text
app/
└── src/main/java/
    └── com/example/storageanalyzer/

        access/                 ← 访问通道抽象层
            AccessLevel.kt      通道枚举（NONE/DIRECT/SAF/SHIZUKU/ROOT）
            RestrictedPath.kt   受限目录的路径改写（绕过 Android/data 的字符串拦截）
            AccessManager.kt    通道探测、存储卷枚举、会话与 SAF 授权管理
            AccessProviders.kt  Root / Shizuku 通道实现与探测
            AppStorageStats.kt  应用占用统计（StorageStatsManager，使用情况访问）
            Lister.kt           目录列举接口（屏蔽三种通道的差异）
            DirectLister.kt     普通权限实现（File API）
            SafLister.kt        SAF 实现（ContentResolver 查询）
            SafGrantStore.kt    SAF 授权持久化与 document id ↔ 路径映射
            SafTree.kt          SAF 授权树
            ShellLister.kt      特权 shell 实现（批量 ls）
            ShellSession.kt     持久化 shell 会话（请求-标记响应协议）
            LsParser.kt         ls -lA 输出解析

        data/
            FileNode.kt         节点 + ScanProgress + ScanResult

        scanner/
            StorageScanner.kt   分层 BFS 扫描、剪枝、不可访问统计
            ScanManager.kt      扫描任务生命周期

        repository/
            StorageRepository.kt

        viewmodel/
            HomeViewModel.kt
            BrowserViewModel.kt

        ui/
            screen/
                AppStorageScreen.kt   应用占用列表（使用情况访问）
                AccessScreen.kt       特权与 SAF 管理
            component/          AccessLevelCard / Treemap / 列表等

        util/
            FileUtils.kt        文件操作（含特权路径的复制/删除）
            PermissionUtils.kt  存储权限 + 使用情况访问（appop）判断与跳转
            FormatUtils.kt
            SettingsStore.kt
```

单元测试在 `app/src/test/java/.../access/`：

- `LsParserTest`（15 项）：各 ROM 的 `ls -lA` 输出格式差异
- `SafGrantStoreTest`（16 项）：SAF document id ↔ 路径映射，以及 SAF 在 API 30+ 读不到受限目录的版本判断
- `RestrictedPathTest`（7 项）：受限路径的改写与还原、边界（`MyAndroid/data`、`Android/Data` 不应命中）

## 🔐 Storage Permission

Android 从 Scoped Storage 开始限制应用对文件系统的访问，因此 DiskScope **无法像 Windows 上的 WizTree 那样无条件访问整个磁盘**。

可扫描范围取决于当前拥有的**访问通道**。这些通道不是一条强弱阶梯，而是几条能力各异的路径，可以同时存在：

| 通道 | 获取方式 | 能扫描的范围 | 速度 |
| --- | --- | --- | --- |
| 普通权限 | `MANAGE_EXTERNAL_STORAGE`（Android 11+）或 `READ_EXTERNAL_STORAGE` | 共享存储 `/storage/emulated/0` | 最快 |
| **受限目录直读** | 无（默认开启） | `Android/data`、`Android/obb` 的**目录结构**；有 `MANAGE_EXTERNAL_STORAGE` 时还能拿到文件、大小并读写 | 最快 |
| **应用占用统计** | `PACKAGE_USAGE_STATS`（使用情况访问） | 每个应用的聚合占用（含 `Android/data` 部分），**非文件树** | 秒级 |
| SAF | 用户用系统文件选择器亲手授权目录 | 被授权的目录树。**Android 11+ 无法选中 `Android/data` / `Android/obb`** | 慢 |
| Shizuku | Shizuku / Sui 以 ADB（shell）身份授权 | `Android/data`、`Android/obb` | 快 |
| Root | `su` 授权 | 整个磁盘：`/data`、系统分区 | 快 |

在 App 内的「特权与 SAF」页面可以查看和管理全部通道。

### `Android/data` 其实进得去：字符串拦截与路径改写

Android 11 起，系统会拦截普通应用对 `Android/data` 与 `Android/obb` 的访问：直接打开这两个路径会得到 `EACCES`，SAF 的目录选择器也把 `使用此文件夹` 置灰（`Can't use this folder / To protect your privacy, choose another folder`，对应 AOSP 字符串 `directory_blocked_header_title` / `directory_blocked_header_subtitle`）。

但这个拦截发生在 **FUSE 的路径字符串匹配**上，而不是在内核的目录权限上。`/storage/emulated/0/Android/data` 会被规则命中，而 `/storage/emulated/0/\u200BAndroid/data`（在 `Android` 前插入一个零宽空格 U+200B，渲染上完全不可见）在匹配器看来是另一个名字，绕过规则后落到**同一个 inode**上——`stat` 两者 inode 相同，可复现。

MT 管理器一类工具能在未 Root、未装 Shizuku 的手机上浏览 `Android/data`，用的就是这个办法。DiskScope 现在也内置了这条通道（`RestrictedPath`），在首页选择「应用数据（Android/data）」或「应用外部数据（Android/obb）」即可。

**能做到什么，取决于有没有「所有文件访问」权限**（实测 targetSdk 36，Android 15）：

| 能力 | 无任何权限 | 有 `MANAGE_EXTERNAL_STORAGE` |
| --- | --- | --- |
| 进入目录、列出子目录 | ✅ | ✅ |
| 列出其他应用的文件、读取大小 | ❌（FUSE 按 uid 过滤 readdir，别人的文件直接不出现） | ✅ |
| 统计占用 | ⚠️ 接近 0（只有目录骨架） | ✅ 准确 |
| 打开 / 分享 / 删除 | ❌ | ✅ |

最后一行那个「❌ 不报错，只是空列表」最容易造成误解：扫描会「成功」但结果是 0 B。因此缺少该权限时，扫描结果下方会明确提示「只看到了目录骨架」，而不是让用户以为工具算错了。

其余几条通道（Shizuku、Root、SAF、应用占用统计）依然保留，它们的价值在于能覆盖 `Android/data` **之外**的范围：

- **Shizuku**（免 Root，但需安装一次）：以 ADB 身份运行命令，能拿到完整文件树，也能读 `/data` 下的部分内容，速度接近普通权限。
- **Root**：扫描整个磁盘，包括 `/data` 与系统分区。
- **SAF**：在 Android 10 及以下仍然可以授权 `Android/data`；Android 11+ 上仍可用于共享存储中的其他目录。
- **应用占用统计**：按应用汇总的定量视图，零权限，但只有聚合数字。

授权后无需重装或重启，回到首页会自动重新检测。

### 应用占用统计的实现

```text
HomeScreen            →  「查看应用占用」入口
AppStorageScreen      →  PermissionUtils.hasUsageStatsAccess()（AppOps 判断）
                      →  未授权时引导到 Settings.ACTION_USAGE_ACCESS_SETTINGS
AppStorageStats.load() →  StorageStatsManager.queryStatsForPackage(UUID_DEFAULT, pkg, user)
                      →  拆成 appBytes / dataBytes / cacheBytes
```

关键点：

- 权限判断必须用 `AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS)`。manifest 里声明后 `checkSelfPermission` 可能已返回 `GRANTED`，但 appop 仍是 `MODE_DEFAULT`，此时查询会抛 `SecurityException`。
- 系统没有「一次拿全部应用统计」的公开 API，只能逐包查询。300 个应用约 1–3 秒，因此放在 IO 线程并支持协程取消。
- 单个包查询失败（`NameNotFoundException` / `SecurityException` / `IOException`）只跳过该包，不能让整次枚举失败。

### SAF 通道的实现

```text
AccessScreen          →  ACTION_OPEN_DOCUMENT_TREE（EXTRA_INITIAL_URI 定位到 Android/data）
                      →  takePersistableUriPermission（重启后仍有效）
AccessManager         →  SafGrantStore 读取系统里已持久化的 tree uri
StorageScanner.scan() →  SafLister.list()  →  ContentResolver.query（每个目录一次）
```

SAF 只能拿到 DocumentsProvider 暴露的元数据（名字 / MIME / 大小 / 修改时间），拿不到 inode 与 block 占用，目录大小靠子项汇总。每个目录都要单独跨进程查询，所以比 File API 慢一个量级——这是它的固有代价，换来的是完全不需要特权。

`document id ↔ 真实路径` 的映射由 `SafGrantStoreTest` 覆盖（16 项），因为这套格式依赖 ExternalStorageProvider 的约定，没有编译期保证。

SAF 权限是沿目录树**向下**的：授权一个目录只能访问它自己和它的子孙，子目录的授权不会反推给父目录。所以不存在「授权 `Android/data` 顺带打通 `Android/obb`」这回事，每个目录都要单独授权。

### 特权通道的实现

特权通道不是「每读一个文件就起一次进程」，而是在整个扫描期间复用一个持久化的 shell 会话：

```text
AccessManager.detect()  →  ShellSession（su 或 Shizuku 子进程，一次建立）
                                   │
StorageScanner.scan()  →  ShellLister.list()  →  ls -lA（按批提交，一次多个目录）
```

这样十万级文件的扫描不会被进程创建开销拖垮；`ls` 的输出由 `LsParser` 解析并做了单元测试覆盖（不同 ROM 的 `ls` 日期格式不一致）。

对于无法访问的目录，不会将其错误地统计为 `0 B`，而是标记为无法访问，并在扫描结果中单独计数。

### 已知限制

- 路径改写依赖系统「按字符串拦截」的现有实现。OEM 若改成按 inode 或按 uid 过滤目录内容，这条通道会在对应机型上退化为「只能看到目录骨架」——那种情况下请改用 Shizuku / Root。
- Android 11 起，部分系统版本的 DocumentsUI 会**隐藏** `Android/data`，导致在 SAF 选择器里根本点不到这个目录。这是系统行为，无法绕过；该目录已由路径改写通道覆盖。
- SAF 通道不支持按 inode 去重，同一数据通过不同挂载点出现时可能重复统计。
- SAF 授权在 App 卸载后失效。

## ⚡ Performance

DiskScope 的扫描器针对大量文件进行了优化。

扫描任务运行在：

```text
Dispatchers.IO
```

并支持：

- 异步扫描
- 扫描进度
- 扫描取消
- 异常目录跳过
- 大量文件处理
- 避免 UI 阻塞
- 避免一次性渲染大量文件

目标是在普通 Android 手机上，即使存在数十万甚至更多文件，也能够保持较好的使用体验。

## 🔒 Privacy

DiskScope 是一个**纯本地工具**。

不会上传：

- 文件名
- 文件路径
- 文件大小
- 图片
- 视频
- 文档
- 用户存储数据

项目本身不依赖服务器，也不需要用户注册。

## 📦 Build

### 直接下载

到 [Releases](https://github.com/sshpc/DiskScope/releases) 下载最新的 `app-release.apk` 安装即可，无需自行编译。

### 本地编译

需要：

- JDK 17
- Android SDK（`compileSdk = 36`，`build-tools 36.0.0`）

```bash
git clone git@github.com:sshpc/DiskScope.git
cd DiskScope

# 指定 SDK 路径（只需一次）
echo "sdk.dir=$ANDROID_HOME" > local.properties

./gradlew assembleDebug
```

Windows：

```bat
gradlew.bat assembleDebug
```

APK 位置：

```text
app/build/outputs/apk/debug/app-debug.apk      # 调试版
app/build/outputs/apk/release/app-release.apk  # 发布版
```

### 运行单元测试

`ls` 输出解析是特权通道里唯一依赖文本约定的部分，各 ROM 格式不一致，务必保持测试通过：

```bash
./gradlew testDebugUnitTest
```

### CI 与发布

`.github/workflows/build.yml` 会在以下时机自动运行：

| 触发 | 行为 |
| --- | --- |
| 推送到 `main` | 跑单测 + 构建 Release APK，产物存为 Actions artifact |
| 推送 `v*` tag | 额外发布到 GitHub Releases，附带 APK 供直接下载 |
| Pull Request | 仅验证编译与测试 |
| 手动 | Actions 页面 Run workflow |

发版流程：

```bash
# 1. 改 app/build.gradle.kts 里的 versionCode / versionName（versionCode 必须递增）
# 2. 提交
git add -A && git commit -m "chore: bump version to 1.1.0"
# 3. 打 tag 并推送，CI 会自动构建并发布
git tag -a v1.1.0 -m "DiskScope v1.1.0"
git push origin main --tags
```
