package com.example.storageanalyzer.access

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract

/**
 * SAF 授权的持久化管理。
 *
 * 权限本身由系统保存（[android.content.ContentResolver.getPersistedUriPermissions]），
 * 本类只负责：
 * 1. 把系统里已持久化的 tree uri 还原成 [SafTree]；
 * 2. document id ↔ 真实路径 的映射（仅用于展示和「哪个目录被授权了」的判断）。
 *
 * 注意：document id 的格式由各 DocumentsProvider 自行定义，没有标准。
 * 这里按 AOSP 的 ExternalStorageProvider 约定解析（`volume:relative/path`），
 * 这是 `Android/data` 场景下唯一相关的 provider。其它 provider 会被跳过而不是猜错。
 */
class SafGrantStore(private val context: Context) {

    private val resolver get() = context.contentResolver

    /** 系统里当前持久化的、可读的 SAF 目录树 */
    fun grantedTrees(): List<SafTree> = try {
        resolver.persistedUriPermissions
            .asSequence()
            .filter { it.isReadPermission }
            .mapNotNull { permission -> toTree(permission.uri) }
            .distinctBy { it.uri.toString() }
            .sortedBy { it.rootPath }
            .toList()
    } catch (t: Throwable) {
        emptyList()
    }

    /**
     * 把一个 tree uri 转成 [SafTree]。无法解析出真实路径时返回 null
     * （例如用户授权了云盘或第三方 provider，这类树无法映射到文件系统路径）。
     */
    fun toTree(uri: Uri): SafTree? = try {
        val documentId = DocumentsContract.getTreeDocumentId(uri)
        val rootPath = pathForDocumentId(documentId) ?: return null
        SafTree(
            uri = uri,
            documentId = documentId,
            rootPath = rootPath,
            label = labelFor(rootPath),
        )
    } catch (t: Throwable) {
        null
    }

    /**
     * 持久化一个新授权的目录树。
     *
     * 同时尝试申请写权限：扫描本身只需要读，但「删除文件」功能需要写，
     * 能拿到就一并拿到，拿不到也不影响扫描。
     */
    fun persist(uri: Uri): SafTree? {
        val readFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val readWrite = readFlags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(uri, readWrite)
        } catch (t: Throwable) {
            // 有些 provider 不提供写权限，退回到只读
            try {
                resolver.takePersistableUriPermission(uri, readFlags)
            } catch (t2: Throwable) {
                return null
            }
        }
        return toTree(uri)
    }

    fun release(tree: SafTree) {
        try {
            resolver.releasePersistableUriPermission(
                tree.uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (t: Throwable) {
            try {
                resolver.releasePersistableUriPermission(
                    tree.uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (t2: Throwable) {
                // 权限可能已被系统回收，忽略
            }
        }
    }

    /** 找出覆盖某个绝对路径的已授权树（取最深的一个） */
    fun coveringTree(absPath: String): SafTree? =
        grantedTrees()
            .filter { absPath == it.rootPath || absPath.startsWith(it.rootPath.trimEnd('/') + "/") }
            .maxByOrNull { it.rootPath.length }

    /** 该路径能否通过 SAF 访问 */
    fun canAccess(absPath: String): Boolean = coveringTree(absPath) != null

    companion object {

        /** AOSP 外部存储 provider 的 authority */
        const val EXTERNAL_STORAGE_PROVIDER = "com.android.externalstorage.documents"

        /** 主共享存储的 volume id */
        private const val PRIMARY_VOLUME = "primary"

        /**
         * document id → 真实路径。
         *
         * ExternalStorageProvider 的约定：`<volumeId>:<relative/path>`，
         * 其中 primary 对应 /storage/emulated/0，其它为 SD 卡卷 id。
         *
         * @param primaryRoot 共享存储根路径。默认取 Environment，
         *   显式传入是为了让这段纯逻辑能在 JVM 单元测试里验证
         *   （Environment 在非 Android 运行时不可用）。
         */
        @JvmStatic
        @JvmOverloads
        fun pathForDocumentId(
            documentId: String,
            primaryRoot: String = primaryRoot(),
        ): String? {
            val separator = documentId.indexOf(':')
            if (separator <= 0) return null
            val volume = documentId.substring(0, separator)
            val relative = documentId.substring(separator + 1).trim('/')

            val base = when (volume) {
                PRIMARY_VOLUME -> primaryRoot
                // "home" 是 Android 11+ 的 Documents 目录
                "home" -> "$primaryRoot/Documents"
                // 其余按卷 id 处理（SD 卡形如 1A2B-3C4D）
                else -> "/storage/$volume"
            }
            return if (relative.isEmpty()) base else "$base/$relative"
        }

        /**
         * 真实路径 → document id（针对 ExternalStorageProvider）
         *
         * @param primaryRoot 同 [pathForDocumentId]，便于测试注入
         */
        @JvmStatic
        @JvmOverloads
        fun documentIdForPath(
            absPath: String,
            primaryRoot: String = primaryRoot(),
        ): String? {
            if (absPath == primaryRoot) return "$PRIMARY_VOLUME:"
            if (absPath.startsWith("$primaryRoot/")) {
                return "$PRIMARY_VOLUME:" + absPath.substring(primaryRoot.length + 1)
            }
            val match = Regex("^/storage/([^/]+)(?:/(.*))?$").find(absPath) ?: return null
            val volume = match.groupValues[1]
            val rest = match.groupValues.getOrNull(2).orEmpty()
            return if (rest.isEmpty()) "$volume:" else "$volume:$rest"
        }

        /** 共享存储根路径；取不到时退回 AOSP 的固定值 */
        private fun primaryRoot(): String = try {
            Environment.getExternalStorageDirectory().absolutePath
        } catch (t: Throwable) {
            "/storage/emulated/0"
        }

        /**
         * `Android/data` 的初始定位 uri。
         *
         * 用 EXTRA_INITIAL_URI 把选择器直接带到这个目录，
         * 减少用户自己翻目录的麻烦。
         */
        fun androidDataUri(): Uri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_PROVIDER,
            "$PRIMARY_VOLUME:Android/data",
        )

        fun androidObbUri(): Uri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_PROVIDER,
            "$PRIMARY_VOLUME:Android/obb",
        )

        fun androidRootUri(): Uri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_PROVIDER,
            "$PRIMARY_VOLUME:Android",
        )

        /** 共享存储根目录 */
        fun sharedRootUri(): Uri = DocumentsContract.buildDocumentUri(
            EXTERNAL_STORAGE_PROVIDER,
            "$PRIMARY_VOLUME:",
        )

        private fun labelFor(rootPath: String): String {
            val primary = primaryRoot()
            return when {
                rootPath == primary -> "共享存储（SAF）"
                rootPath.startsWith("$primary/") ->
                    "SAF: " + rootPath.substring(primary.length + 1)
                else -> "SAF: $rootPath"
            }
        }
    }
}
