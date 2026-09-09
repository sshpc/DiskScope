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
  - 实时显示扫描进度
  - 文件数量 / 目录数量
  - 扫描耗时
  - 支持取消扫描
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

采用简单的分层架构：

```text
UI
 │
 ▼
ViewModel
 │
 ▼
Repository
 │
 ▼
StorageScanner
 │
 ▼
Android File System
```

核心模块：

```text
app/
└── src/main/java/
    └── com/example/storageanalyzer/

        data/
            FileNode.kt
            ScanResult.kt

        scanner/
            StorageScanner.kt
            ScanManager.kt

        repository/
            StorageRepository.kt

        viewmodel/
            HomeViewModel.kt
            BrowserViewModel.kt

        ui/
            screen/
            component/

        util/
            FileUtils.kt
            StorageUtils.kt
            PermissionUtils.kt
            FormatUtils.kt
```

## 🔐 Storage Permission

由于 Android 从 Scoped Storage 开始逐渐限制应用对文件系统的访问，DiskScope **无法像 Windows 上的 WizTree 一样无条件访问整个磁盘**。

实际可扫描范围取决于：

- Android 版本
- 当前存储权限
- Scoped Storage
- Storage Access Framework
- MediaStore
- 设备厂商限制

因此：

> DiskScope 只分析当前 Android 系统允许应用访问的文件和目录。

对于无法访问的目录，不会将其错误地统计为 `0 B`，而是标记为无法访问。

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

确保已经安装：

- Android Studio
- Android SDK
- JDK

然后：

```bash
git clone https://github.com/yourname/diskscope.git
cd diskscope
```

执行：

```bash
./gradlew assembleDebug
```

Windows：

```bat
gradlew.bat assembleDebug
```

APK：

```text
app/build/outputs/apk/debug/app-debug.apk
```
