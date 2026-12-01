package com.example.storageanalyzer.access

/**
 * 文件系统访问级别，按能力从弱到强排列。
 *
 * - [NONE]   未获得任何存储权限
 * - [DIRECT] 普通应用权限（MANAGE_EXTERNAL_STORAGE / READ_EXTERNAL_STORAGE）
 * - [SHIZUKU] 通过 Shizuku（ADB 授权的 shell 身份）执行命令，免 Root 即可读 Android/data、Android/obb
 * - [ROOT]   拥有 uid=0，可读整个 /data 与 / 分区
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
    SHIZUKU(
        rank = 2,
        label = "Shizuku",
        shortLabel = "Shizuku",
        description = "以 shell 身份运行，可扫描 Android/data、Android/obb 等受限目录。",
    ),
    ROOT(
        rank = 3,
        label = "Root",
        shortLabel = "Root",
        description = "拥有超级用户权限，可扫描整个磁盘，包括 /data 与系统分区。",
    ),
    ;

    fun atLeast(other: AccessLevel): Boolean = rank >= other.rank

    /** 是否为「特权」通道（需要 shell 会话） */
    val isPrivileged: Boolean
        get() = this == SHIZUKU || this == ROOT

    /** 该级别能否读取 Android/data 这类被系统屏蔽的目录 */
    val canReadRestrictedDirs: Boolean
        get() = isPrivileged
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
