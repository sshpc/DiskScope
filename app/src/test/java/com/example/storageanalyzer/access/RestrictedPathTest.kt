package com.example.storageanalyzer.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedPathTest {

    private val shared = "/storage/emulated/0"

    @Test
    fun `encode inserts zero width before Android segment`() {
        assertEquals(
            "$shared/\u200BAndroid/data",
            RestrictedPath.encode("$shared/Android/data"),
        )
    }

    @Test
    fun `encode keeps trailing path intact`() {
        assertEquals(
            "$shared/\u200BAndroid/data/com.foo/files",
            RestrictedPath.encode("$shared/Android/data/com.foo/files"),
        )
        assertEquals(
            "$shared/\u200BAndroid/obb/com.foo/main.1.obb",
            RestrictedPath.encode("$shared/Android/obb/com.foo/main.1.obb"),
        )
    }

    @Test
    fun `encode returns null for ordinary paths`() {
        assertNull(RestrictedPath.encode("$shared/Download"))
        assertNull(RestrictedPath.encode("$shared/Android/media/com.foo"))
        assertNull(RestrictedPath.encode("$shared/MyAndroid/data"))
        assertNull(RestrictedPath.encode("/"))
    }

    @Test
    fun `encode is idempotent guard`() {
        val once = RestrictedPath.encode("$shared/Android/data")
        assertNull(RestrictedPath.encode(once!!))
    }

    @Test
    fun `strip restores readable path`() {
        val encoded = RestrictedPath.encode("$shared/Android/data/com.foo")!!
        assertEquals("$shared/Android/data/com.foo", RestrictedPath.strip(encoded))
    }

    @Test
    fun `isRestricted matches guarded dirs and their children`() {
        assertTrue(RestrictedPath.isRestricted("$shared/Android/data"))
        assertTrue(RestrictedPath.isRestricted("$shared/Android/data/com.foo/files/a.txt"))
        assertTrue(RestrictedPath.isRestricted("$shared/Android/obb"))
        // 编码后的路径也应识别为受限目录
        assertTrue(RestrictedPath.isRestricted(RestrictedPath.encode("$shared/Android/data")!!))
    }

    @Test
    fun `isRestricted ignores lookalikes`() {
        assertFalse(RestrictedPath.isRestricted("$shared/Android/media"))
        assertFalse(RestrictedPath.isRestricted("$shared/Android/Data"))
        assertFalse(RestrictedPath.isRestricted("$shared/MyAndroid/data"))
        assertFalse(RestrictedPath.isRestricted("$shared/data"))
    }
}
