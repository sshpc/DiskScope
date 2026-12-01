package com.example.storageanalyzer.access

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 通过 SAF（Storage Access Framework）列举目录。
 *
 * 与 [ShellLister] 的关键差异：
 * - 没有进程开销，但**每个目录一次 ContentResolver 跨进程查询**，比 File API 慢一个量级。
 *   这是 SAF 的固有代价，换来的是一套不需要任何特权、不装任何外部软件的合规通道。
 * - 只能拿到 DocumentsProvider 暴露的元数据（名字 / MIME / 大小 / 修改时间），
 *   拿不到 inode、block 占用、符号链接信息。
 * - 目录大小由子项汇总（provider 给目录的 SIZE 通常是 null 或 0，不可信）。
 */
class SafLister(
    private val context: Context,
    private val tree: SafTree,
    /** 每批提交多少目录，控制并发查询数 */
    override val batchSize: Int = 8,
) : Lister {

    override val level: AccessLevel = AccessLevel.SAF

    private val resolver get() = context.contentResolver

    /** 查询列：只要这四列，减少 IPC 传输量 */
    private val projection = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    )

    override suspend fun list(
        paths: List<String>,
        onDir: (index: Int, entries: List<RawEntry>?, accessible: Boolean) -> Unit,
    ) = withContext(Dispatchers.IO) {
        paths.forEachIndexed { index, absPath ->
            currentCoroutineContext().ensureActive()
            val documentId = documentIdFor(absPath)
            if (documentId == null) {
                onDir(index, null, false)
                return@forEachIndexed
            }
            val entries = try {
                listChildren(documentId)
            } catch (t: Throwable) {
                null
            }
            if (entries == null) {
                onDir(index, null, false)
            } else {
                onDir(index, entries, true)
            }
        }
    }

    /**
     * 绝对路径 → 该树内的 document id。
     *
     * 树的 documentId 形如 `primary:Android/data`，加上相对路径即可。
     * 路径不在树内时返回 null（说明调用方给错了根）。
     */
    private fun documentIdFor(absPath: String): String? {
        val root = tree.rootPath.trimEnd('/')
        if (absPath == root) return tree.documentId
        if (!absPath.startsWith("$root/")) return null
        val relative = absPath.substring(root.length + 1)
        return if (tree.documentId.endsWith(":")) {
            tree.documentId + relative
        } else {
            "${tree.documentId}/$relative"
        }
    }

    /** 列举一个目录的子项；失败返回 null */
    private fun listChildren(parentDocumentId: String): List<RawEntry>? {
        val childrenUri: Uri = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree.uri,
            parentDocumentId,
        )
        val out = ArrayList<RawEntry>(32)
        var cursor: Cursor? = null
        try {
            cursor = resolver.query(childrenUri, projection, null, null, null) ?: return null
            val idIndex = cursor.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(Document.COLUMN_SIZE)
            val modifiedIndex = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                if (name.isNullOrEmpty()) continue
                val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) else null
                val isDirectory = mime == Document.MIME_TYPE_DIR
                // 目录的 SIZE 不可信，一律按 0 处理，由子项汇总
                val size = if (isDirectory) {
                    0L
                } else {
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L
                }
                val modified = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) {
                    cursor.getLong(modifiedIndex)
                } else {
                    0L
                }
                out.add(
                    RawEntry(
                        name = name,
                        isDirectory = isDirectory,
                        size = size,
                        lastModified = modified,
                        // SAF 不暴露符号链接，按普通文件/目录处理
                        isSymlink = false,
                    )
                )
            }
        } catch (t: Throwable) {
            return null
        } finally {
            try {
                cursor?.close()
            } catch (_: Throwable) {
            }
        }
        return out
    }

    override fun close() {
        // 无长连接资源需要释放
    }
}
