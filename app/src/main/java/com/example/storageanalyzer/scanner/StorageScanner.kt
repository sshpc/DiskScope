package com.example.storageanalyzer.scanner

import android.os.SystemClock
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
 * - 迭代式 DFS（显式栈），避免深层目录递归 StackOverflow。
 * - canonicalPath 去重集合，防止符号链接造成无限循环。
 * - 单个文件/目录 IO 异常只跳过，不影响整体扫描。
 * - 进度节流（默认每 120ms 上报一次），不阻塞 IO 线程。
 * - 通过协程取消（ensureActive）支持随时取消。
 */
class StorageScanner(
    private val progressIntervalMs: Long = 120L,
    private val activityCheckInterval: Int = 128,
) {

    suspend fun scan(
        rootFile: File,
        rootLabel: String,
        onProgress: (ScanProgress) -> Unit,
        onCancel: (ScanResult) -> Unit = {},
    ): ScanResult = withContext(Dispatchers.IO) {
        val startElapsed = SystemClock.elapsedRealtime()
        val root = FileNode(
            name = rootLabel,
            isDirectory = true,
            parent = null,
            lastModified = rootFile.lastModified(),
        )
        root.pathOverride = rootFile.absolutePath

        val visited = HashSet<String>()
        val stack = ArrayDeque<FileNode>()
        stack.addLast(root)

        var files = 0L
        var dirs = 0L
        var bytes = 0L
        var hasInaccessible = false
        var lastEmit = 0L
        var opCount = 0

        try {
            visited.add(canonicalOrEmpty(rootFile))

            while (stack.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val dir = stack.removeLast()
                val dirFile = File(dir.path)

                val entries = try {
                    dirFile.listFiles()
                } catch (e: SecurityException) {
                    null
                } catch (e: IOException) {
                    null
                }
                if (entries == null) {
                    dir.inaccessible = true
                    hasInaccessible = true
                    continue
                }

                for (entry in entries) {
                    if (++opCount % activityCheckInterval == 0) {
                        currentCoroutineContext().ensureActive()
                    }
                    if (entry.isDirectory) {
                        val canonical = canonicalOrEmpty(entry)
                        if (canonical.isNotEmpty() && !visited.add(canonical)) {
                            continue // 符号链接循环或重复挂载点，跳过
                        }
                        val node = FileNode(
                            name = entry.name,
                            isDirectory = true,
                            parent = dir,
                            lastModified = safeLastModified(entry),
                        )
                        dir.addChild(node)
                        dir.propagateDir()
                        dirs += 1
                        stack.addLast(node)
                    } else {
                        val len = try {
                            entry.length()
                        } catch (e: SecurityException) {
                            0L
                        }
                        val node = FileNode(
                            name = entry.name,
                            isDirectory = false,
                            parent = dir,
                            lastModified = safeLastModified(entry),
                            fileSize = len,
                        )
                        dir.addChild(node)
                        dir.propagateFile(len)
                        files += 1
                        bytes += len
                    }
                }

                val now = SystemClock.elapsedRealtime()
                if (now - lastEmit >= progressIntervalMs) {
                    lastEmit = now
                    onProgress(
                        ScanProgress(
                            filesScanned = files,
                            dirsScanned = dirs,
                            bytesFound = bytes,
                            currentPath = dir.path,
                            elapsedMs = now - startElapsed,
                        )
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            val elapsed = SystemClock.elapsedRealtime() - startElapsed
            val partial = ScanResult(
                root = root,
                rootPath = rootFile.absolutePath,
                rootLabel = rootLabel,
                fileCount = files,
                dirCount = dirs,
                totalBytes = bytes,
                durationMs = elapsed,
                cancelled = true,
                hasInaccessible = hasInaccessible,
            )
            onCancel(partial)
            throw e
        }

        val elapsed = SystemClock.elapsedRealtime() - startElapsed
        onProgress(
            ScanProgress(files, dirs, bytes, rootFile.absolutePath, elapsed)
        )
        ScanResult(
            root = root,
            rootPath = rootFile.absolutePath,
            rootLabel = rootLabel,
            fileCount = files,
            dirCount = dirs,
            totalBytes = bytes,
            durationMs = elapsed,
            cancelled = false,
            hasInaccessible = hasInaccessible,
        )
    }

    private fun canonicalOrEmpty(file: File): String = try {
        file.canonicalPath
    } catch (e: IOException) {
        ""
    }

    private fun safeLastModified(file: File): Long = try {
        file.lastModified()
    } catch (e: SecurityException) {
        0L
    }
}
