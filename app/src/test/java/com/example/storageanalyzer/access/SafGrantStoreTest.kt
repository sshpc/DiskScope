package com.example.storageanalyzer.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SAF document id ↔ 路径映射测试。
 *
 * 这段逻辑决定「用户授权的那个目录，到底对应文件系统上的哪个路径」。
 * 一旦算错，扫描根就会错位——要么扫不到东西，要么把父目录整个扫一遍。
 * 而它依赖的 document id 格式是 ExternalStorageProvider 的约定，没有编译期保证，
 * 所以必须用测试锁住。
 *
 * 注意：这些是纯 JVM 单元测试，不加载 Android 运行时，
 * 因此 primaryRoot 一律显式传入，不依赖 Environment。
 */
class SafGrantStoreTest {

    private val primary = "/storage/emulated/0"

    @Test
    fun `primary 卷的空相对路径解析为共享存储根`() {
        assertEquals(primary, SafGrantStore.pathForDocumentId("primary:", primary))
    }

    @Test
    fun `primary 下的子目录能正确拼接`() {
        assertEquals(
            "$primary/Android/data",
            SafGrantStore.pathForDocumentId("primary:Android/data", primary),
        )
    }

    @Test
    fun `多层嵌套路径能正确拼接`() {
        assertEquals(
            "$primary/Android/data/com.tencent.mm/cache",
            SafGrantStore.pathForDocumentId("primary:Android/data/com.tencent.mm/cache", primary),
        )
    }

    @Test
    fun `路径前后的多余斜杠被规整`() {
        assertEquals(
            "$primary/Android/obb",
            SafGrantStore.pathForDocumentId("primary:/Android/obb/", primary),
        )
    }

    @Test
    fun `SD 卡卷 id 解析为 storage 下的对应目录`() {
        assertEquals(
            "/storage/1A2B-3C4D/Android/data",
            SafGrantStore.pathForDocumentId("1A2B-3C4D:Android/data", primary),
        )
    }

    @Test
    fun `home 卷解析为 Documents 目录`() {
        assertEquals("$primary/Documents", SafGrantStore.pathForDocumentId("home:", primary))
    }

    @Test
    fun `没有冒号的非法 document id 返回 null`() {
        assertNull(SafGrantStore.pathForDocumentId("nodocumentid", primary))
        assertNull(SafGrantStore.pathForDocumentId("", primary))
    }

    @Test
    fun `路径能反向转成 document id`() {
        assertEquals("primary:", SafGrantStore.documentIdForPath(primary, primary))
        assertEquals(
            "primary:Android/data",
            SafGrantStore.documentIdForPath("$primary/Android/data", primary),
        )
    }

    @Test
    fun `SD 卡路径能反向转成 document id`() {
        assertEquals(
            "1A2B-3C4D:DCIM",
            SafGrantStore.documentIdForPath("/storage/1A2B-3C4D/DCIM", primary),
        )
    }

    @Test
    fun `往返转换保持一致`() {
        val cases = listOf(
            "primary:",
            "primary:Android",
            "primary:Android/data",
            "primary:Android/data/com.example.app/files",
        )
        for (id in cases) {
            val path = SafGrantStore.pathForDocumentId(id, primary)
            assertEquals("往返失败: $id", id, SafGrantStore.documentIdForPath(path!!, primary))
        }
    }

    @Test
    fun `SAF 在 Android 11 及以上读不到受限目录`() {
        // 关键事实：API 30 起 DocumentsUI 对 Android/data、Android/obb
        // 硬编码拦截「使用此文件夹」按钮，App 连申请的机会都没有。
        // 若这里判成 true，UI 会给出错误承诺，用户照着做必然失败。
        assertFalse(AccessLevel.safCanReadRestricted(30))  // Android 11
        assertFalse(AccessLevel.safCanReadRestricted(33))  // Android 13
        assertFalse(AccessLevel.safCanReadRestricted(36))  // Android 16
    }

    @Test
    fun `SAF 在 Android 10 及以下能读受限目录`() {
        assertTrue(AccessLevel.safCanReadRestricted(26))
        assertTrue(AccessLevel.safCanReadRestricted(28))
        assertTrue(AccessLevel.safCanReadRestricted(29))
    }

    @Test
    fun `特权通道不受版本影响始终能读受限目录`() {
        assertTrue(AccessLevel.SHIZUKU.canReadRestrictedDirs)
        assertTrue(AccessLevel.ROOT.canReadRestrictedDirs)
        assertFalse(AccessLevel.DIRECT.canReadRestrictedDirs)
        assertFalse(AccessLevel.NONE.canReadRestrictedDirs)
    }

    @Test
    fun `SAF 不走 shell 通道`() {
        // 这点很关键：如果把 SAF 误判为 shell 通道，
        // 检测逻辑会去拉起 su 进程，无 Root 设备上会卡住
        assertFalse(AccessLevel.SAF.usesShell)
        assertTrue(AccessLevel.SHIZUKU.usesShell)
        assertTrue(AccessLevel.ROOT.usesShell)
        assertFalse(AccessLevel.DIRECT.usesShell)
    }

    @Test
    fun `SAF 的 rank 高于普通权限但低于 Shizuku`() {
        assertTrue(AccessLevel.SAF.rank > AccessLevel.DIRECT.rank)
        assertTrue(AccessLevel.SAF.rank < AccessLevel.SHIZUKU.rank)
    }
}
