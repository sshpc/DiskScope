package com.example.storageanalyzer.access

import android.os.Build

/**
 * 文件系统访问通道。
 *
 * 这些通道**不是**一条严格的强弱阶梯，而是几条能力各异的路径：
 *
 * - [DIRECT]  普通应用权限。最快，但读不到 Android/data。
 * - [SAF]     用户手动授权目录树。合规、无需任何特权。**但 Android 11 起，
 *             系统选择器对 Android/data 与 Android/obb 直接禁用「使用此文件夹」，
 *             因此这条通道只在 Android 10 及以下能进这两个目录。**
 * - [SHIZUKU] 借 ADB 身份起 shell。能读 Android/data、Android/obb，速度接近 DIRECT。
 * - [ROOT]    uid=0。能读整个 /data 与系统分区。
 *
 * [rank] 只用来给 UI 排优先级和做「是否具备某能力」的判断，不代表包含关系：
 * SAF 与 SHIZUKU 都能读受限目录，但互相不能替代。
 */
enum class AccessLevel(
    val rank: Int,
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    NONE(
        rank = 0,
        label = "未授权",
        shortLabel = "未授权",
        description = "尚未获得存储访问权限。",
    ),
    DIRECT(
        rank = 1,
        label = "普通权限",
        shortLabel = "普通",
        description = "可扫描共享存储（/storage/emulated/0）中系统允许访问的文件。",
    ),
    SAF(
        rank = 2,
        label = "SAF 授权",
        shortLabel = "SAF",
        description = "通过系统文件选择器授权目录，无需 Root 或安装其他软件。" +
            "Android 11 起系统禁止选中 Android/data 与 Android/obb。",
    ),
    SHIZUKU(
        rank = 3,
        label = "Shizuku",
        shortLabel = "Shizuku",
        description = "以 shell 身份运行，可扫描 Android/data、Android/obb 等受限目录。",
    ),
    ROOT(
        rank = 4,
        label = "Root",
        shortLabel = "Root",
        description = "拥有超级用户权限，可扫描整个磁盘，包括 /data 与系统分区。",
    ),
    ;

    fun atLeast(other: AccessLevel): Boolean = rank >= other.rank

    /** 是否为「特权」通道（需要 shell 会话） */
    val isPrivileged: Boolean
        get() = this == SHIZUKU || this == ROOT

    /**
     * 该级别能否读取 Android/data 这类被系统屏蔽的目录。
     *
     * 注意 SAF 是**版本相关**的：Android 11（API 30）起，DocumentsUI 对
     * Android/data、Android/obb 硬编码拦截，按钮置灰，App 无法申请。
     * 因此 SAF 在 API 30+ 上实际读不到这两个目录——把它当成「能读」会让
     * UI 给出错误承诺，用户照着做必然失败。
     */
    val canReadRestrictedDirs: Boolean
        get() = when (this) {
            SAF -> safCanReadRestricted(Build.VERSION.SDK_INT)
            SHIZUKU, ROOT -> true
            else -> false
        }

    /** 该级别是否靠 shell 命令实现（影响会话生命周期管理） */
    val usesShell: Boolean
        get() = isPrivileged

    companion object {
        /**
         * SAF 在给定 API 级别下能否读取受限目录。
         *
         * 抽成显式传参的纯函数，是为了让这段版本判断能被 JVM 单元测试覆盖
         * （单元测试里 Build.VERSION.SDK_INT 恒为 0，直接读它会得到假阳性）。
         */
        fun safCanReadRestricted(sdkInt: Int): Boolean = sdkInt < Build.VERSION_CODES.R
    }
}

/**
 * 一条目录项（不区分来源：本地 File 或 shell）。
 *
 * @param name 文件名
 * @param isDirectory 是否为目录。符号链接一律按文件处理，避免环。
 * @param size 文件字节数（目录忽略此值，由子项汇总）
 * @param lastModified 修改时间（毫秒），无法获取时为 0
 * @param isSymlink 是否为符号链接
 */
data class RawEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val isSymlink: Boolean = false,
)
