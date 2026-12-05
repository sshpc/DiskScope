package com.example.storageanalyzer.access

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 普通权限下的目录列举：直接走 `java.io.File`。
 *
 * 优点是不需要任何额外进程，速度最快；
 * 缺点是受 Scoped Storage 与 SELinux 限制，读不到 /data 等目录。
 *
 * 唯一例外是 Android/data 与 Android/obb：系统在 FUSE 层按**路径字符串**拦截它们，
 * 只要在路径里插一个不可见的零宽空格就能落到同一个 inode 上，
 * 不需要 Root、Shizuku 或「所有文件访问」权限即可列举并统计大小。
 * 具体原理与能力边界见 [RestrictedPath]，这里只负责在真正 IO 前改写路径。
 */
class DirectLister : Lister {

    override val level: AccessLevel = AccessLevel.DIRECT

    // 本地调用没有往返成本，批量大小只影响协程让出频率
    override val batchSize: Int = 64

    override suspend fun list(
        paths: List<String>,
        onDir: (index: Int, entries: List<RawEntry>?, accessible: Boolean) -> Unit,
    ) = withContext(Dispatchers.IO) {
        paths.forEachIndexed { index, path ->
            // 逐目录检查取消：一层可能有上万个目录，只在层间检查会让「取消」迟迟不生效
            currentCoroutineContext().ensureActive()
            val entries = listFiles(path)

            if (entries == null) {
                onDir(index, null, false)
            } else {
                val raw = ArrayList<RawEntry>(entries.size)
                for (entry in entries) {
                    val isSymlink = isSymlink(entry)
                    val isDir = try {
                        if (isSymlink) false else entry.isDirectory
                    } catch (e: SecurityException) {
                        false
                    }
                    val size = if (isDir || isSymlink) 0L else try {
                        entry.length()
                    } catch (e: SecurityException) {
                        0L
                    }
                    val modified = try {
                        entry.lastModified()
                    } catch (e: SecurityException) {
                        0L
                    }
                    raw.add(
                        RawEntry(
                            name = entry.name,
                            isDirectory = isDir,
                            size = size,
                            lastModified = modified,
                            isSymlink = isSymlink,
                        )
                    )
                }
                onDir(index, raw, true)
            }
        }
    }

    /**
     * 列出目录内容，受限目录（Android/data、Android/obb）自动走路径改写。
     *
     * 只有真正需要时才会尝试改写：普通目录不受影响，
     * 不会因为一次多余的 `listFiles()` 拖慢 DFS。
     */
    private fun listFiles(path: String): Array<File>? {
        val direct = try {
            File(path).listFiles()
        } catch (e: SecurityException) {
            null
        } catch (e: IOException) {
            null
        }
        if (direct != null) return direct

        val encoded = RestrictedPath.encode(path) ?: return null
        return try {
            File(encoded).listFiles()
        } catch (e: SecurityException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    /**
     * 判断是否为符号链接。
     *
     * 必须识别出来：否则 /sdcard、/storage/self/primary 这类链接目录会被重复递归，
     * 既拖慢扫描也把同一份数据统计两次。
     */
    private fun isSymlink(file: File): Boolean = try {
        android.system.Os.lstat(file.absolutePath).st_mode and android.system.OsConstants.S_IFMT ==
            android.system.OsConstants.S_IFLNK
    } catch (t: Throwable) {
        false
    }

    override fun close() {
        // 无资源需要释放
    }
}
