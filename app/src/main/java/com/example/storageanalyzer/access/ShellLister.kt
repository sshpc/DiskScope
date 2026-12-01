package com.example.storageanalyzer.access

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 特权 shell 下的目录列举。
 *
 * 性能设计：
 * - **不**逐文件调用 `stat`（每个文件一次进程，十万文件不可接受），
 *   而是按批把多个目录交给**同一条** shell 会话，用 `ls -lA` 一次读完。
 * - 每个目录用标记行包裹，输出里能精确定位是哪个目录失败。
 * - 同一批内最多 48 个目录、且脚本总长受控，避免写入超过管道缓冲（64KB）而阻塞。
 */
class ShellLister(
    private val session: ShellSession,
    override val batchSize: Int = 48,
) : Lister {

    override val level: AccessLevel get() = session.level

    override val isAlive: Boolean get() = session.isAlive

    /** 供文件操作（复制/删除）复用同一条 shell，避免重复起进程 */
    fun sessionOrNull(): ShellSession? = session.takeIf { it.isAlive }

    override fun close() {
        session.close()
    }

    override suspend fun list(
        paths: List<String>,
        onDir: (index: Int, entries: List<RawEntry>?, accessible: Boolean) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var batchStart = 0
        while (batchStart < paths.size) {
            // 每批检查取消，避免 shell 往返期间无法中断
            currentCoroutineContext().ensureActive()
            // 按路径长度限制批次，避免单条脚本过长
            val batchEnd = batchEndFor(paths, batchStart)
            val batch = paths.subList(batchStart, batchEnd)
            val out = session.exec(buildScript(batch))
            if (out == null) {
                // 会话已断：整批标记不可访问，交由上层结束扫描
                for (i in batch.indices) onDir(batchStart + i, null, false)
                return@withContext
            }
            val byIndex = HashMap<Int, LsParser.Section>(batch.size * 2)
            for (s in LsParser.parseSections(out)) byIndex[s.index] = s
            for (i in batch.indices) {
                val s = byIndex[i]
                if (s == null || !s.accessible) {
                    onDir(batchStart + i, null, false)
                } else {
                    onDir(batchStart + i, s.entries, true)
                }
            }
            batchStart = batchEnd
        }
    }

    private fun batchEndFor(paths: List<String>, start: Int): Int {
        var end = start
        var chars = 0
        while (end < paths.size && end - start < batchSize) {
            chars += paths[end].length + 3
            if (end > start && chars > MAX_SCRIPT_CHARS) break
            end += 1
        }
        return if (end == start) start + 1 else end
    }

    private fun buildScript(batch: List<String>): String {
        val sb = StringBuilder(batch.size * 64 + 96)
        sb.append("i=0\n")
        sb.append("for p in")
        for (p in batch) {
            sb.append(' ').append(ShellSession.quote(p))
        }
        sb.append("; do\n")
        // \$i 交给 shell 展开；标记里的 * 让真实文件名几乎不可能与之相同
        sb.append("echo \"__DSCOPE_S*\$i*__\"\n")
        sb.append("ls -lA \"\$p\" 2>&1\n")
        sb.append("echo \"__DSCOPE_E*\$i*__\"\n")
        sb.append("i=\$((i+1))\n")
        sb.append("done\n")
        return sb.toString()
    }

    private companion object {
        /** 单条脚本的路径字符上限，保证写入管道时不会填满 64KB 缓冲 */
        const val MAX_SCRIPT_CHARS = 24_000
    }
}
