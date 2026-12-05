package com.example.storageanalyzer.access

/**
 * 「受限目录」直读通道：靠路径字符串变形绕过 Android 11+ 的封禁。
 *
 * 背景：Android 11 起，外部存储的 FUSE 层会**按路径字符串**拦截
 * `Android/data` 与 `Android/obb`——只要调用者不是目录的所有者，
 * 打开这两个目录就会被拒绝（`EACCES`）。
 *
 * 但这个判断发生在 FUSE 的路径解析里，而 Linux VFS 本身把这类路径当作
 * 普通字符串处理。也就是说：`/storage/emulated/0/Android/data` 会被拦，
 * 而 `/storage/emulated/0/\u200BAndroid/data`（中间插一个零宽空格，
 * 渲染上完全不可见）在 FUSE 看来是另一个"名字"，不会被规则命中，
 * 最终落到同一个 inode 上（实测两者 inode 相同）。
 *
 * 这解释了为什么 MT 管理器一类工具在未 Root、未装 Shizuku 的手机上
 * 也能浏览 Android/data。
 *
 * 能力边界（实测，targetSdk 36）：
 * - 进入目录、列出子目录：**不需要任何权限**
 * - 列出其他应用的文件、拿到大小：需要「所有文件访问」。没有该权限时
 *   FUSE 的 readdir 会按 uid 过滤，别人的文件直接不出现（不是报错，是空列表），
 *   所以统计结果会接近 0。这一点很容易被误判成「功能坏了」，UI 必须说清楚。
 * - 读取文件内容、写入、删除：同样需要「所有文件访问」权限，否则 `EACCES`
 *
 * 因此本通道在无权限时只能给出**目录骨架**，有权限时才是完整的占用视图。
 */
object RestrictedPath {

    /** 零宽空格 U+200B */
    const val ZERO_WIDTH: String = "\u200B"

    /** 需要绕过的目录前缀（都以 `/` 开头，避免误伤 `MyAndroid/data` 之类） */
    private val GUARDED = listOf("/Android/data", "/Android/obb")

    /**
     * 把真实路径改写为「可被内核接受」的等价路径。
     *
     * @return 改写后的路径；该路径不属于受限目录时返回 null（调用方据此回退）
     */
    fun encode(path: String): String? {
        // 已经改写过的不再重复处理
        if (path.contains(ZERO_WIDTH)) return null
        for (guarded in GUARDED) {
            val index = path.indexOf(guarded)
            if (index < 0) continue
            val end = index + guarded.length
            // `Android/data` 必须是一个完整目录段：后面只能是结尾或 '/'
            if (end != path.length && path[end] != '/') continue
            return path.substring(0, index + 1) + ZERO_WIDTH + path.substring(index + 1)
        }
        return null
    }

    /** 去掉用于伪装的零宽字符，还原成用户能看懂的真实路径 */
    fun strip(path: String): String = path.replace(ZERO_WIDTH, "")

    /** 该路径是否位于 Android/data 或 Android/obb 之下（含它们自身） */
    fun isRestricted(path: String): Boolean {
        val plain = strip(path)
        for (guarded in GUARDED) {
            if (plain.endsWith(guarded)) return true
            if (plain.contains("$guarded/")) return true
        }
        return false
    }
}
