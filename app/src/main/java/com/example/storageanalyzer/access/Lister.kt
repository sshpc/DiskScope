package com.example.storageanalyzer.access

import java.io.Closeable

/**
 * 目录列举抽象：屏蔽「直接 File API」与「shell 命令」两种实现，
 * 让扫描器用同一套逻辑处理普通权限与特权路径。
 */
interface Lister : Closeable {

    /** 该 Lister 使用的访问级别 */
    val level: AccessLevel

    /** 一次批量列举多少个目录（shell 通道可批量提交以减少往返） */
    val batchSize: Int

    /**
     * 批量列举目录。
     *
     * @param paths 绝对路径列表
     * @param onDir (索引, 目录项列表, 是否可访问)。`null` 表示不可访问。
     */
    suspend fun list(paths: List<String>, onDir: (index: Int, entries: List<RawEntry>?, accessible: Boolean) -> Unit)

    /** 会话是否仍然可用 */
    val isAlive: Boolean
        get() = true
}
