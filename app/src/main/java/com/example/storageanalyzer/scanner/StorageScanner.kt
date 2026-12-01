package com.example.storageanalyzer.scanner

import android.os.SystemClock
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.Lister
import com.example.storageanalyzer.access.ScanPrune
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.data.ScanProgress
import com.example.storageanalyzer.data.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 存储扫描器。
 *
 * 设计要点：
 * - 迭代式分层 BFS：一层目录一次性批量列举（普通权限走 File API，特权走 shell），
 *   避免深层递归 StackOverflow，也让 shell 通道可以合并命令减少往返。
 * - 路径级去重，防止重复挂载与符号链接造成无限循环（符号链接在 Lister 层已标记跳过）。
 * - 单个文件/目录 IO 异常只跳过，不影响整体扫描；不可访问的目录单独计数。
 * - 进度节流（默认每 120ms 上报一次），不阻塞 IO 线程。
 * - 通过协程取消（ensureActive）支持随时取消。
 */
class StorageScanner(
    private val progressIntervalMs: Long = 120L,
) {

    /**
     * 扫描一个根目录。
     *
     * @param lister 目录列举通道（普通 / 特权）
     * @param prunePath 返回 true 的路径整体跳过（虚拟文件系统、重复挂载视图等）
     */
    suspend fun scan(
        rootPath: String,
        rootLabel: String,
        lister: Lister,
        level: AccessLevel,
        prunePath: (String) -> Boolean = { false },
        onProgress: (ScanProgress) -> Unit,
        onCancel: (ScanResult) -> Unit = {},
    ): ScanResult = withContext(Dispatchers.IO) {
        val startElapsed = SystemClock.elapsedRealtime()
        val normalizedRoot = rootPath.trimEnd('/').ifEmpty { "/" }
        val root = FileNode(
            name = rootLabel,
            isDirectory = true,
            parent = null,
            lastModified = try {
                File(normalizedRoot).lastModified()
            } catch (e: Throwable) {
                0L
            },
        )
        root.pathOverride = normalizedRoot

        // 同一层待列举的目录节点，批量提交给 Lister
        var frontier = listOf(root)
        // 待列举的路径（与 frontier 一一对应）
        var paths = listOf(normalizedRoot)

        var files = 0L
        var dirs = 0L
        var bytes = 0L
        var inaccessibleDirs = 0L
        var lastEmit = 0L
        var lastPath = normalizedRoot
        /**
         * 已入队的目录路径。
         *
         * 这里刻意用**路径字符串**而不是 canonicalPath：
         * 特权路径（/data/app/...）对本进程不可读，canonicalPath 会对每个目录
         * 抛一次 IOException 再回退，等于白付一次 syscall 开销。
         * 符号链接已由 Lister 标记并跳过，重复视图（/data/media 与 /storage/emulated）
         * 由 prunePath 处理，因此路径级去重已经足够。
         */
        val visited = HashSet<String>(4096)

        try {
            visited.add(normalizedRoot)

            while (paths.isNotEmpty()) {
                currentCoroutineContext().ensureActive()

                val nextFrontier = ArrayList<FileNode>(paths.size * 2)
                val nextPaths = ArrayList<String>(paths.size * 2)

                lister.list(paths) { index, entries, accessible ->
                    val dir = frontier.getOrNull(index) ?: return@list
                    if (!accessible || entries == null) {
                        dir.inaccessible = true
                        inaccessibleDirs += 1
                        return@list
                    }
                    // 直接取本层路径，避免对每个子项都沿 parent 链递归拼路径（O(深度) × 子项数）
                    val basePath = paths[index]
                    for (entry in entries) {
                        if (entry.isSymlink) continue
                        if (entry.isDirectory) {
                            val childPath = joinPath(basePath, entry.name)
                            if (prunePath(childPath) || ScanPrune.shouldSkip(childPath)) {
                                continue
                            }
                            val node = FileNode(
                                name = entry.name,
                                isDirectory = true,
                                parent = dir,
                                lastModified = entry.lastModified,
                            )
                            dir.addChild(node)
                            dir.propagateDir()
                            dirs += 1

                            if (!visited.add(childPath)) continue
                            nextFrontier.add(node)
                            nextPaths.add(childPath)
                            lastPath = childPath
                        } else {
                            val node = FileNode(
                                name = entry.name,
                                isDirectory = false,
                                parent = dir,
                                lastModified = entry.lastModified,
                                fileSize = entry.size,
                            )
                            dir.addChild(node)
                            dir.propagateFile(entry.size)
                            files += 1
                            bytes += entry.size
                        }
                    }
                }

                frontier = nextFrontier
                paths = nextPaths
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmit >= progressIntervalMs) {
                    lastEmit = now
                    onProgress(
                        ScanProgress(
                            filesScanned = files,
                            dirsScanned = dirs,
                            bytesFound = bytes,
                            // 报「刚扫完的最后一个目录」，而不是下一层第一个——
                            // 后者在扫描末尾会是空串，进度条上的路径会突然消失
                            currentPath = lastPath,
                            elapsedMs = now - startElapsed,
                        )
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            val elapsed = SystemClock.elapsedRealtime() - startElapsed
            val partial = ScanResult(
                root = root,
                rootPath = normalizedRoot,
                rootLabel = rootLabel,
                fileCount = files,
                dirCount = dirs,
                totalBytes = bytes,
                durationMs = elapsed,
                cancelled = true,
                hasInaccessible = inaccessibleDirs > 0,
                accessLevel = level,
                inaccessibleCount = inaccessibleDirs,
            )
            onCancel(partial)
            throw e
        }

        val elapsed = SystemClock.elapsedRealtime() - startElapsed
        onProgress(
            ScanProgress(files, dirs, bytes, "", elapsed)
        )
        ScanResult(
            root = root,
            rootPath = normalizedRoot,
            rootLabel = rootLabel,
            fileCount = files,
            dirCount = dirs,
            totalBytes = bytes,
            durationMs = elapsed,
            cancelled = false,
            hasInaccessible = inaccessibleDirs > 0,
            accessLevel = level,
            inaccessibleCount = inaccessibleDirs,
        )
    }

    private fun joinPath(parent: String, name: String): String =
        if (parent == "/") "/$name" else "$parent/$name"
}
