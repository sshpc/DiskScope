package com.example.storageanalyzer.data

import com.example.storageanalyzer.access.AccessLevel

/**
 * 文件系统节点：目录或文件。
 *
 * 内存优化考虑：
 * - 不保存完整路径字符串，路径由 parent 链按需拼接（根节点可指定 pathOverride）。
 * - 文件节点不分配 children 列表。
 * - 大小与计数在扫描时沿 parent 链向上传播，无需二次聚合。
 */
class FileNode(
    val name: String,
    val isDirectory: Boolean,
    val parent: FileNode?,
    val lastModified: Long,
    fileSize: Long = 0L,
) {
    /** 仅根节点使用：真实根路径（如 /storage/emulated/0） */
    var pathOverride: String? = null

    /** 节点自身大小（文件=文件大小；目录=所有子孙文件大小之和，由扫描时累加） */
    var size: Long = fileSize
        private set

    /** 子孙文件总数（目录） */
    var fileCount: Long = 0L
        private set

    /** 子孙目录总数（目录，不含自身） */
    var dirCount: Long = 0L
        private set

    /** 目录无法访问（权限受限等），此时 size 不代表真实数据量 */
    var inaccessible: Boolean = false

    private var childrenList: MutableList<FileNode>? = if (isDirectory) ArrayList(16) else null

    val children: List<FileNode> get() = childrenList ?: emptyList()

    /** 拼接完整路径 */
    val path: String
        get() {
            pathOverride?.let { return it }
            val p = parent ?: return name
            // 根是 "/" 时不能拼出 "//data"
            val base = p.path
            return if (base == "/") "/$name" else "$base/$name"
        }

    fun addChild(node: FileNode) {
        childrenList?.add(node)
    }

    fun removeChild(node: FileNode) {
        childrenList?.remove(node)
    }

    /** 扫描时：沿祖先链累加文件大小与计数 */
    fun propagateFile(bytes: Long) {
        var node: FileNode? = this
        while (node != null) {
            node.size += bytes
            node.fileCount += 1
            node = node.parent
        }
    }

    /** 扫描时：沿祖先链累加子目录计数 */
    fun propagateDir(count: Long = 1) {
        var node: FileNode? = this
        while (node != null) {
            node.dirCount += count
            node = node.parent
        }
    }

    /** 删除节点后：沿祖先链扣减统计 */
    fun subtractStats(bytes: Long, files: Long, dirs: Long) {
        var node: FileNode? = this
        while (node != null) {
            node.size -= bytes
            node.fileCount -= files
            node.dirCount -= dirs
            node = node.parent
        }
    }

    /** 该节点包含的子孙目录数（含自身），用于删除时扣减 */
    fun dirCountIncludingSelf(): Long = dirCount + 1
}

/** 扫描过程中的实时进度 */
data class ScanProgress(
    val filesScanned: Long,
    val dirsScanned: Long,
    val bytesFound: Long,
    val currentPath: String,
    val elapsedMs: Long,
)

/** 一次扫描的完整结果 */
data class ScanResult(
    val root: FileNode,
    val rootPath: String,
    val rootLabel: String,
    val fileCount: Long,
    val dirCount: Long,
    val totalBytes: Long,
    val durationMs: Long,
    val cancelled: Boolean,
    val hasInaccessible: Boolean,
    /** 本次扫描使用的访问级别 */
    val accessLevel: AccessLevel = AccessLevel.DIRECT,
    /** 无法访问的目录数量（权限受限） */
    val inaccessibleCount: Long = 0L,
)
