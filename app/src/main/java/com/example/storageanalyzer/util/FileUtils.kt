package com.example.storageanalyzer.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.Lister
import com.example.storageanalyzer.access.RestrictedPath
import com.example.storageanalyzer.access.ShellLister
import com.example.storageanalyzer.access.ShellSession
import com.example.storageanalyzer.data.FileNode
import java.io.File
import java.util.Locale

/** 文件类型分类 */
enum class FileType {
    VIDEO, IMAGE, AUDIO, DOCUMENT, ARCHIVE, APK, OTHER;

    fun displayName(): String = when (this) {
        VIDEO -> "视频"
        IMAGE -> "图片"
        AUDIO -> "音频"
        DOCUMENT -> "文档"
        ARCHIVE -> "压缩包"
        APK -> "安装包"
        OTHER -> "其他"
    }
}

/** 文件操作与类型识别工具 */
object FileUtils {

    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "flv", "wmv", "webm", "m4v", "3gp", "ts", "rmvb", "rm")
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tiff", "svg", "raw")
    private val audioExt = setOf("mp3", "flac", "aac", "wav", "ogg", "m4a", "wma", "ape", "opus", "amr", "mid")
    private val docExt = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub", "rtf", "json", "xml", "html", "htm")
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "iso", "cab")

    fun extension(name: String): String {
        val idx = name.lastIndexOf('.')
        return if (idx >= 0 && idx < name.length - 1) {
            name.substring(idx + 1).lowercase(Locale.US)
        } else ""
    }

    fun fileTypeOf(node: FileNode): FileType {
        if (node.isDirectory) return FileType.OTHER
        return fileTypeOfName(node.name)
    }

    fun fileTypeOfName(name: String): FileType {
        val ext = extension(name)
        return when (ext) {
            in videoExt -> FileType.VIDEO
            in imageExt -> FileType.IMAGE
            in audioExt -> FileType.AUDIO
            in docExt -> FileType.DOCUMENT
            in archiveExt -> FileType.ARCHIVE
            "apk", "apks", "xapk" -> FileType.APK
            else -> FileType.OTHER
        }
    }

    /** 完整类型描述：如 "MP4 视频" */
    fun typeDescription(node: FileNode): String {
        if (node.isDirectory) return "目录"
        val ext = extension(node.name)
        val type = fileTypeOfName(node.name)
        return if (ext.isNotEmpty()) {
            ext.uppercase(Locale.US) + " " + type.displayName()
        } else {
            type.displayName()
        }
    }

    /** MIME 类型（用于 Intent） */
    fun mimeType(name: String): String {
        val ext = extension(name)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return mime ?: when (fileTypeOfName(name)) {
            FileType.VIDEO -> "video/*"
            FileType.IMAGE -> "image/*"
            FileType.AUDIO -> "audio/*"
            else -> "application/octet-stream"
        }
    }

    /** 通过 FileProvider 生成 content Uri */
    fun contentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /**
     * 该路径当前 App 自己能否直接读取。
     *
     * 特权路径（如 /data/data/xxx）在 Root/Shizuku 下能被扫描到，但本进程仍读不到，
     * 打开/分享前必须先经特权 shell 复制到应用私有缓存。
     */
    fun isLocallyReadable(path: String): Boolean = try {
        val f = File(path)
        f.exists() && f.canRead()
    } catch (t: Throwable) {
        false
    }

    /**
     * 受限目录（Android/data、Android/obb）中的文件本进程能否读取。
     *
     * 与 [isLocallyReadable] 分开：这些文件只有在持有「所有文件访问」权限时才能读，
     * 而且必须以改写后的路径访问。返回 true 时路径本身是带零宽字符的，
     * **不能**直接交给 FileProvider 分享，只能经 [copyViaRestricted] 复制到缓存。
     */
    fun isRestrictedReadable(path: String): Boolean {
        val encoded = RestrictedPath.encode(path) ?: return false
        return try {
            val f = File(encoded)
            f.exists() && f.canRead() && f.isFile
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 把本进程读不到的文件复制到应用缓存，返回本地可分享的 File。
     * 普通可读文件直接返回原 File。
     *
     * 两条复制通道：
     * - SAF 授权覆盖该路径 → 走 ContentResolver 流式拷贝（无需任何特权）
     * - 否则 → 交给特权 shell `cat`
     *
     * 注意：**不要**用 chmod 改源文件权限——那是在改用户的数据。
     */
    fun localCopyForShare(
        context: Context,
        node: FileNode,
        lister: Lister?,
        safTree: com.example.storageanalyzer.access.SafTree? = null,
    ): File? {
        val src = File(node.path)
        if (isLocallyReadable(node.path)) return src

        // 大文件复制到缓存会占用双倍空间且极慢，直接拒绝并让 UI 提示
        if (node.size > MAX_SHARE_COPY_BYTES) return null

        val cacheDir = File(context.cacheDir, "shared").apply { mkdirs() }
        // 用文件名 + 大小做缓存键，避免同名覆盖
        val target = File(cacheDir, "${node.size}_${node.name}")
        if (target.exists() && target.length() == node.size) return target

        if (copyViaRestricted(node.path, target)) return target

        if (safTree != null) {
            copyViaSaf(context, node.path, safTree, target)?.let { if (it) return target }
        }

        val shell = (lister as? ShellLister)?.sessionOrNull() ?: return null
        val quotedSrc = ShellSession.quote(node.path)
        val quotedDst = ShellSession.quote(target.absolutePath)
        val script = buildString {
            append("cat ")
            append(quotedSrc)
            append(" > ")
            append(quotedDst)
            append(" 2>/dev/null\n")
            append("chmod 600 ")
            append(quotedDst)
            append(" 2>/dev/null\n")
            append("test -s ")
            append(quotedDst)
            append(" && echo __COPY_OK__\n")
        }
        val out = shell.exec(script) ?: return null
        return if (out.contains("__COPY_OK__")) target else null
    }

    /**
     * 通过路径改写读取受限目录中的文件。
     *
     * 这是免特权的最后一条通道：需要「所有文件访问」权限，
     * 但不需要 Root / Shizuku / SAF。复制到缓存后再交给系统打开，
     * 避免把带零宽字符的路径暴露给 FileProvider。
     */
    private fun copyViaRestricted(path: String, target: File): Boolean {
        val encoded = RestrictedPath.encode(path) ?: return false
        return try {
            val src = File(encoded)
            if (!src.exists() || !src.isFile || !src.canRead()) return false
            src.inputStream().use { ins ->
                target.outputStream().use { outs -> ins.copyTo(outs) }
            }
            target.length() > 0
        } catch (t: Throwable) {
            try {
                target.delete()
            } catch (_: Throwable) {
            }
            false
        }
    }

    /** 通过 SAF 复制；返回 null 表示该路径不在授权树内 */
    private fun copyViaSaf(
        context: Context,
        path: String,
        tree: com.example.storageanalyzer.access.SafTree,
        target: File,
    ): Boolean? {
        val root = tree.rootPath.trimEnd('/')
        if (path != root && !path.startsWith("$root/")) return null
        return try {
            val relative = path.substring(root.length + 1)
            val documentId = if (tree.documentId.endsWith(":")) {
                tree.documentId + relative
            } else {
                "${tree.documentId}/$relative"
            }
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree.uri, documentId)
            val input = context.contentResolver.openInputStream(uri) ?: return false
            input.use { ins ->
                target.outputStream().use { outs -> ins.copyTo(outs) }
            }
            target.exists() && target.length() > 0
        } catch (t: Throwable) {
            false
        }
    }

    /** 需要复制到缓存才能打开/分享时，超过此大小就拒绝（避免撑爆缓存） */
    const val MAX_SHARE_COPY_BYTES: Long = 256L * 1024 * 1024

    /** 用系统应用打开文件。返回 false 表示没有可用应用或无法读取。 */
    fun openFile(
        context: Context,
        node: FileNode,
        lister: Lister?,
        safTree: com.example.storageanalyzer.access.SafTree? = null,
    ): Boolean {
        if (node.isDirectory) return false
        val local = localCopyForShare(context, node, lister, safTree) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri(context, local), mimeType(node.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /** 通过系统分享面板分享文件 */
    fun shareFile(
        context: Context,
        node: FileNode,
        lister: Lister?,
        safTree: com.example.storageanalyzer.access.SafTree? = null,
    ): Boolean {
        if (node.isDirectory) return false
        val local = localCopyForShare(context, node, lister, safTree) ?: return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType(node.name)
            putExtra(Intent.EXTRA_STREAM, contentUri(context, local))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(
                Intent.createChooser(intent, "分享文件").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * 删除文件或目录。
     *
     * 三条通道按可用性依次尝试：
     * 1. 本进程能直接写的路径 → `File.deleteRecursively()`
     * 2. SAF 授权覆盖的路径 → `DocumentsContract.deleteDocument()`
     * 3. 特权 shell → `rm -rf` 并回读校验
     */
    fun deleteOnDisk(
        context: Context,
        path: String,
        isDirectory: Boolean,
        level: AccessLevel,
        lister: Lister?,
        safTree: com.example.storageanalyzer.access.SafTree? = null,
    ): Boolean {
        val file = File(path)
        val directlyAccessible = try {
            file.parentFile?.canWrite() == true
        } catch (t: Throwable) {
            false
        }

        if (directlyAccessible) {
            val ok = if (isDirectory) file.deleteRecursively() else file.delete()
            if (ok) return true
            // 普通删除失败时，继续尝试 SAF / 特权通道
        }

        // 受限目录：路径改写后由本进程直接删（需要「所有文件访问」权限）
        RestrictedPath.encode(path)?.let { encoded ->
            val restricted = File(encoded)
            val ok = try {
                if (isDirectory) restricted.deleteRecursively() else restricted.delete()
            } catch (t: Throwable) {
                false
            }
            if (ok) return true
        }

        // SAF：需要该路径落在授权树内
        if (safTree != null) {
            deleteViaSaf(context, path, safTree)?.let { if (it) return true }
        }

        val shell = (lister as? ShellLister)?.sessionOrNull() ?: return false
        val quoted = ShellSession.quote(path)
        val out = shell.exec("rm -rf $quoted 2>&1; if [ -e $quoted ]; then echo __RM_FAIL__; else echo __RM_OK__; fi")
            ?: return false
        return out.contains("__RM_OK__") && !out.contains("__RM_FAIL__")
    }

    /** 通过 SAF 删除；返回 null 表示该路径不在授权树内、无法走这条通道 */
    private fun deleteViaSaf(
        context: Context,
        path: String,
        tree: com.example.storageanalyzer.access.SafTree,
    ): Boolean? {
        val root = tree.rootPath.trimEnd('/')
        if (path != root && !path.startsWith("$root/")) return null
        return try {
            val relative = if (path == root) "" else path.substring(root.length + 1)
            val documentId = if (relative.isEmpty()) {
                tree.documentId
            } else if (tree.documentId.endsWith(":")) {
                tree.documentId + relative
            } else {
                "${tree.documentId}/$relative"
            }
            val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree.uri, documentId)
            android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (t: Throwable) {
            false
        }
    }
}
