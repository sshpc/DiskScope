package com.example.storageanalyzer.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ls -lA` 解析测试。
 *
 * 这段逻辑是特权通道的唯一「文本接口」，不同 Android 版本 / ROM 的 ls 输出差异很大，
 * 必须在没有真机的情况下也能验证，否则扫描结果会静默出错（大小为 0、目录当文件等）。
 */
class LsParserTest {

    @Test
    fun `toybox 日期格式能正确解析`() {
        val line = "-rw-r--r-- 1 u0_a123 u0_a123 1048576 2024-05-01 12:34 photo.jpg"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        val e = entries[0]
        assertEquals("photo.jpg", e.name)
        assertFalse(e.isDirectory)
        assertEquals(1_048_576L, e.size)
        assertTrue(e.lastModified > 0)
    }

    @Test
    fun `busybox 月日时间格式能正确解析`() {
        val line = "drwxr-xr-x 2 root root 4096 May  1 12:34 Download"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals("Download", entries[0].name)
        assertTrue(entries[0].isDirectory)
        // 目录大小是 inode 元数据，必须归零，否则统计会虚高
        assertEquals(0L, entries[0].size)
        assertTrue(entries[0].lastModified > 0)
    }

    @Test
    fun `带年份的月日格式能正确解析`() {
        val line = "-rw-r--r-- 1 root root 2048 Jan 15  2020 old.txt"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals("old.txt", entries[0].name)
        assertEquals(2048L, entries[0].size)
        assertTrue(entries[0].lastModified > 0)
    }

    @Test
    fun `含空格的文件名完整保留`() {
        val line = "-rw-r--r-- 1 u0_a1 u0_a1 42 2024-05-01 12:34 my report final.pdf"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals("my report final.pdf", entries[0].name)
    }

    @Test
    fun `符号链接取链接名并标记为符号链接`() {
        val line = "lrwxrwxrwx 1 root root 21 2024-05-01 12:34 sdcard -> /storage/self/primary"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals("sdcard", entries[0].name)
        assertTrue(entries[0].isSymlink)
        // 符号链接不占用目标大小，也不应被当作目录递归
        assertFalse(entries[0].isDirectory)
        assertEquals(0L, entries[0].size)
    }

    @Test
    fun `total 行与非法行被忽略`() {
        val block = """
            total 128
            -rw-r--r-- 1 root root 100 2024-05-01 12:34 a.txt
            garbage line that is not ls output
            -rw-r--r-- 1 root root 200 2024-05-01 12:35 b.txt
        """.trimIndent()
        val entries = LsParser.parseEntries(block)
        assertEquals(2, entries.size)
        assertEquals(listOf("a.txt", "b.txt"), entries.map { it.name })
    }

    @Test
    fun `带千分位逗号的大小能正确解析`() {
        val line = "-rw-r--r-- 1 root root 1,234,567 2024-05-01 12:34 big.bin"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals(1_234_567L, entries[0].size)
    }

    @Test
    fun `多目录批量输出的段落能正确切分`() {
        val output = buildString {
            append("__DSCOPE_S*0*__\n")
            append("total 8\n")
            append("-rw-r--r-- 1 root root 10 2024-05-01 12:34 a.txt\n")
            append("__DSCOPE_E*0*__\n")
            append("__DSCOPE_S*1*__\n")
            append("ls: /data/private: Permission denied\n")
            append("__DSCOPE_E*1*__\n")
            append("__DSCOPE_S*2*__\n")
            append("drwx------ 3 root root 4096 2024-05-01 12:34 cache\n")
            append("__DSCOPE_E*2*__\n")
        }

        val sections = LsParser.parseSections(output)
        assertEquals(3, sections.size)

        val first = sections.first { it.index == 0 }
        assertTrue(first.accessible)
        assertEquals(1, first.entries.size)
        assertEquals("a.txt", first.entries[0].name)

        val denied = sections.first { it.index == 1 }
        assertFalse(denied.accessible)
        assertNotNull(denied.error)
        assertTrue(denied.error!!.contains("Permission denied"))

        val third = sections.first { it.index == 2 }
        assertTrue(third.accessible)
        assertEquals("cache", third.entries[0].name)
    }

    @Test
    fun `没有标记时返回空结果`() {
        val sections = LsParser.parseSections("-rw-r--r-- 1 root root 1 2024-05-01 12:34 a\n")
        assertTrue(sections.isEmpty())
    }

    @Test
    fun `非法日期不产生错误时间戳`() {
        // 2 月 30 日不存在，应返回 0 而不是被 Date 自动进位成 3 月
        val line = "-rw-r--r-- 1 root root 5 2024-02-30 10:00 weird.txt"
        val entries = LsParser.parseEntries(line)
        assertEquals(1, entries.size)
        assertEquals(0L, entries[0].lastModified)
    }

    @Test
    fun `df 输出能解析出总容量与可用容量`() {
        val output = """
            Filesystem      1K-blocks      Used Available Use% Mounted on
            /dev/block/dm-31 117615616  52428800  65186816  45% /data
        """.trimIndent()
        val parsed = ShellProbe.parseDf(output)
        assertNotNull(parsed)
        assertEquals(117_615_616L * 1024, parsed!!.first)
        assertEquals(65_186_816L * 1024, parsed.second)
    }

    @Test
    fun `挂载表过滤掉伪文件系统`() {
        val output = """
            /dev/block/dm-31 /data ext4 rw,seclabel,nosuid,nodev,noatime 0 0
            proc /proc proc rw,relatime 0 0
            sysfs /sys sysfs rw,seclabel,relatime 0 0
            /dev/block/dm-32 /storage/emulated/0 f2fs rw,lazytime 0 0
        """.trimIndent()
        val mounts = ShellProbe.parseMounts(output)
        assertEquals(2, mounts.size)
        assertEquals("/data", mounts[0].first)
        assertEquals("ext4", mounts[0].second)
        assertEquals("/storage/emulated/0", mounts[1].first)
    }

    @Test
    fun `扫描虚拟文件系统会被跳过`() {
        assertTrue(ScanPrune.shouldSkip("/proc"))
        assertTrue(ScanPrune.shouldSkip("/sys"))
        assertTrue(ScanPrune.shouldSkip("/dev"))
        assertTrue(ScanPrune.shouldSkip("/data/media/lost+found"))
        assertFalse(ScanPrune.shouldSkip("/data/app"))
        assertFalse(ScanPrune.shouldSkip("/storage/emulated/0/DCIM"))
    }

    @Test
    fun `含单引号的路径能被安全引用`() {
        val quoted = ShellSession.quote("/data/it's here/file.txt")
        assertEquals("'/data/it'\\''s here/file.txt'", quoted)
    }

    @Test
    fun `空输出解析为空列表`() {
        assertTrue(LsParser.parseEntries("").isEmpty())
        assertNull(LsParser.parseSections("").firstOrNull())
    }
}
