package com.example.storageanalyzer.access

import android.net.Uri

/**
 * 一个通过 SAF（Storage Access Framework）授权给本应用的目录树。
 *
 * @param uri 用户授权时拿到的 tree uri（需 takePersistableUriPermission 持久化）
 * @param documentId 树根的 document id，如 `primary:Android/data`
 * @param rootPath 尽力还原出的真实路径，如 `/storage/emulated/0/Android/data`。
 *   仅作为展示与扫描根的标识；真正的读写一律走 [uri]，不依赖这个路径。
 * @param label 展示名
 */
data class SafTree(
    val uri: Uri,
    val documentId: String,
    val rootPath: String,
    val label: String,
)
