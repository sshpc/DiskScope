package com.example.storageanalyzer.access

import java.util.Calendar
import java.util.Locale

/**
 * 解析 shell 里 `ls -lA` 的输出。
 *
 * 为什么不用 `stat`：逐个文件调用意味着每个文件一次 fork+exec，十万文件时完全不可接受。
 * 让 `ls` 一次输出整个目录，代价是必须解析文本，所以把规则集中在这里并用单元测试覆盖。
 *
 * 兼容的日期格式：
 * - toybox（Android 6+，绝大多数设备）：`2024-05-01 12:34`
 * - toolbox / busybox：`May  1 12:34` 或 `May  1  2023`
 *
 * 权限位首字符：`d`=目录、`l`=符号链接、`-`=普通文件。
 */
object LsParser {

    /** 一个目录段落的解析结果 */
    data class Section(
        val index: Int,
        val entries: List<RawEntry>,
        /** 非 null 表示该目录不可访问（权限被拒等） */
        val error: String?,
    ) {
        val accessible: Boolean get() = error == null
    }

    /** 段落起始/结束标记，由 [ShellLister] 生成；`*` 分隔以避免与真实文件名碰撞 */
    private val SECTION_START = Regex("^__DSCOPE_S\\*(\\d+)\\*__$")
    private val SECTION_END = Regex("^__DSCOPE_E\\*(\\d+)\\*__$")

    private val PERMS = Regex(
        "^([dlbcps-])([rwxsStT-]{9})[.+@]?\\s+(\\d+)\\s+(\\S+)\\s+(\\S+)\\s+([\\d,]+)\\s+(.+)$"
    )
    private val DATE_ISO = Regex(
        "^(\\d{4})-(\\d{2})-(\\d{2})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s+(.*)$"
    )
    private val DATE_MONTH_TIME = Regex(
        "^([A-Za-z]{3,9})\\s+(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s+(.*)$"
    )
    private val DATE_MONTH_YEAR = Regex(
        "^([A-Za-z]{3,9})\\s+(\\d{1,2})\\s+(\\d{4})\\s+(.*)$"
    )
    private val MONTHS = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    /** 解析整段输出（多目录批量结果的拼接） */
    fun parseSections(output: String): List<Section> {
        val result = ArrayList<Section>()
        var currentIndex = -1
        val buffer = StringBuilder()
        var sawError: String? = null

        fun flush() {
            if (currentIndex >= 0) {
                result.add(
                    Section(
                        index = currentIndex,
                        entries = parseEntries(buffer.toString()),
                        error = sawError,
                    )
                )
            }
            buffer.setLength(0)
            sawError = null
        }

        for (raw in output.lineSequence()) {
            val line = raw.trimEnd('\r')
            val start = SECTION_START.matchEntire(line)
            if (start != null) {
                flush()
                currentIndex = start.groupValues[1].toIntOrNull() ?: -1
                continue
            }
            if (SECTION_END.matchEntire(line) != null) {
                flush()
                currentIndex = -1
                continue
            }
            if (currentIndex < 0) continue
            if (line.startsWith("ls:")) {
                if (sawError == null) sawError = line.trim()
                continue
            }
            buffer.append(line).append('\n')
        }
        flush()
        return result
    }

    /** 解析单个目录的 `ls -lA` 输出 */
    fun parseEntries(block: String): List<RawEntry> {
        if (block.isEmpty()) return emptyList()
        val out = ArrayList<RawEntry>()
        for (raw in block.lineSequence()) {
            val line = raw.trimEnd()
            if (line.isEmpty()) continue
            if (line.startsWith("total ")) continue
            val entry = parseLine(line) ?: continue
            out.add(entry)
        }
        return out
    }

    private fun parseLine(line: String): RawEntry? {
        val m = PERMS.find(line) ?: return null
        val typeChar = m.groupValues[1]
        // 分组顺序：1=类型 2=权限 3=链接数 4=所有者 5=所属组 6=大小 7=日期+文件名
        val rest = m.groupValues[7]

        val parsed = parseDateAndName(rest) ?: return null
        val rawName = parsed.second
        if (rawName.isEmpty()) return null

        val isSymlink = typeChar == "l"
        val isDirectory = typeChar == "d"
        // 符号链接形如 "name -> target"：只取链接名，并按文件处理以避免目录环
        val name = if (isSymlink) rawName.substringBefore(" -> ") else rawName
        if (name.isEmpty() || name == "." || name == "..") return null

        val size = m.groupValues[6].replace(",", "").toLongOrNull() ?: 0L
        return RawEntry(
            name = name,
            isDirectory = isDirectory,
            // 目录的大小是 inode 元数据大小（如 4096），不是实际占用，必须归零
            size = if (isDirectory || isSymlink) 0L else size,
            lastModified = parsed.first,
            isSymlink = isSymlink,
        )
    }

    /** 返回 (修改时间毫秒, 文件名) */
    private fun parseDateAndName(rest: String): Pair<Long, String>? {
        DATE_ISO.matchEntire(rest)?.let { d ->
            val ms = epochMillis(
                year = d.groupValues[1].toInt(),
                month = d.groupValues[2].toInt(),
                day = d.groupValues[3].toInt(),
                hour = d.groupValues[4].toInt(),
                minute = d.groupValues[5].toInt(),
                second = d.groupValues[6].toIntOrNull() ?: 0,
            )
            return ms to d.groupValues[7]
        }

        DATE_MONTH_TIME.matchEntire(rest)?.let { d ->
            val month = MONTHS[d.groupValues[1].take(3).lowercase(Locale.US)] ?: return@let
            val day = d.groupValues[2].toInt()
            val hour = d.groupValues[3].toInt()
            val minute = d.groupValues[4].toInt()
            val second = d.groupValues[5].toIntOrNull() ?: 0
            // 没有年份：推断为「不过期的最近一年」
            var year = Calendar.getInstance().get(Calendar.YEAR)
            var ms = epochMillis(year, month, day, hour, minute, second)
            if (ms > System.currentTimeMillis() + DAY_MS) {
                year -= 1
                ms = epochMillis(year, month, day, hour, minute, second)
            }
            return ms to d.groupValues[6]
        }

        DATE_MONTH_YEAR.matchEntire(rest)?.let { d ->
            val month = MONTHS[d.groupValues[1].take(3).lowercase(Locale.US)] ?: return@let
            val day = d.groupValues[2].toInt()
            val year = d.groupValues[3].toInt()
            return epochMillis(year, month, day, 0, 0, 0) to d.groupValues[4]
        }

        return null
    }

    private fun epochMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long {
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(year, month - 1, day, hour, minute, second)
        // 拒绝非法日期（如 2 月 30 日），避免产出错误时间戳
        if (cal.get(Calendar.MONTH) != month - 1 || cal.get(Calendar.DAY_OF_MONTH) != day) {
            return 0L
        }
        return cal.timeInMillis
    }

    private const val DAY_MS = 24L * 3600 * 1000
}
