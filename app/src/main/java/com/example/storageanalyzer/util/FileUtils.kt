package com.example.storageanalyzer.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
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

    /** 用系统应用打开文件。返回 false 表示没有可用应用。 */
    fun openFile(context: Context, node: FileNode): Boolean {
        if (node.isDirectory) return false
        val file = File(node.path)
        if (!file.exists()) return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri(context, file), mimeType(node.name))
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
    fun shareFile(context: Context, node: FileNode): Boolean {
        if (node.isDirectory) return false
        val file = File(node.path)
        if (!file.exists()) return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType(node.name)
            putExtra(Intent.EXTRA_STREAM, contentUri(context, file))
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

    /** 后台线程删除文件或目录（递归） */
    fun deleteOnDisk(node: FileNode): Boolean {
        val file = File(node.path)
        if (!file.exists()) return true
        return if (file.isDirectory) {
            file.deleteRecursively()
        } else {
            file.delete()
        }
    }
}
