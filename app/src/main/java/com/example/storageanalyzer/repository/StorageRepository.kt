package com.example.storageanalyzer.repository

import android.content.Context
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.data.ScanResult
import com.example.storageanalyzer.scanner.ScanManager
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.scanner.StorageScanner
import com.example.storageanalyzer.util.AppSettings
import com.example.storageanalyzer.util.FileUtils
import com.example.storageanalyzer.util.SettingsStore
import com.example.storageanalyzer.util.StorageUtils
import com.example.storageanalyzer.util.StorageVolumeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 存储仓库：统一对外提供扫描状态、存储卷、设置、目录树查询与文件操作。
 * UI 不直接触碰 File 系统，一律经过本层。
 */
class StorageRepository(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    private val scanner = StorageScanner()
    private val scanManager = ScanManager(scanner)

    val scanState: StateFlow<ScanState> = scanManager.state

    private val settingsStore = SettingsStore(appContext)
    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()

    /** 目录树版本号：删除等修改后递增，驱动 UI 立即刷新（无需重新扫描） */
    private val _treeVersion = MutableStateFlow(0L)
    val treeVersion: StateFlow<Long> = _treeVersion.asStateFlow()

    /** 大文件索引（扫描完成后一次性构建，按大小降序） */
    @Volatile
    private var filesIndex: List<FileNode> = emptyList()

    init {
        refreshVolumes()
    }

    fun refreshVolumes() {
        scope.launch(Dispatchers.IO) {
            _volumes.value = StorageUtils.getVolumes()
        }
    }

    fun startScan(volume: StorageVolumeInfo) {
        val rootFile = File(volume.rootPath)
        scanManager.startScan(
            scope = scope,
            rootFile = rootFile,
            rootLabel = volume.label,
            onComplete = { result ->
                buildFilesIndex(result)
            },
        )
    }

    fun cancelScan() {
        scanManager.cancelScan()
    }

    private fun buildFilesIndex(result: ScanResult) {
        scope.launch(Dispatchers.Default) {
            val files = ArrayList<FileNode>(result.fileCount.coerceAtMost(500_000).toInt())
            val stack = ArrayDeque<FileNode>()
            stack.addLast(result.root)
            while (stack.isNotEmpty()) {
                val node = stack.removeLast()
                if (node.isDirectory) {
                    node.children.forEach { stack.addLast(it) }
                } else {
                    files.add(node)
                }
            }
            files.sortByDescending { it.size }
            filesIndex = files
        }
    }

    /** 当前扫描结果（完成或取消后保留） */
    val currentResult: ScanResult?
        get() = when (val s = scanState.value) {
            is ScanState.Completed -> s.result
            is ScanState.Cancelled -> s.result
            else -> null
        }

    /** 根节点（用于目录浏览） */
    val rootNode: FileNode?
        get() = currentResult?.root

    /** 按完整路径查找节点（基于已扫描的目录树，不触碰磁盘） */
    fun findNodeByPath(path: String): FileNode? {
        val root = rootNode ?: return null
        if (path == root.path) return root
        var node: FileNode = root
        val rootPath = root.path.trimEnd('/')
        val relative = if (path.startsWith(rootPath)) {
            path.substring(rootPath.length).trimStart('/')
        } else {
            return null
        }
        if (relative.isEmpty()) return root
        for (segment in relative.split('/')) {
            val next = node.children.firstOrNull { it.name == segment } ?: return null
            node = next
        }
        return node
    }

    /** 最大的 N 个目录（根的直接子目录，按大小降序） */
    fun topDirectories(limit: Int = 10): List<FileNode> =
        rootNode?.children
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.size }
            ?.take(limit)
            ?: emptyList()

    /** 大于阈值的最大文件（基于预构建索引） */
    fun topFiles(thresholdBytes: Long, limit: Int = 200): List<FileNode> =
        filesIndex.asSequence()
            .filter { it.size >= thresholdBytes }
            .take(limit)
            .toList()

    /** 基于扫描结果的名称搜索（不区分大小写，目录+文件） */
    suspend fun search(query: String, limit: Int = 300): List<FileNode> =
        withContext(Dispatchers.Default) {
            val root = rootNode ?: return@withContext emptyList()
            val q = query.trim().lowercase()
            if (q.isEmpty()) return@withContext emptyList()
            val results = ArrayList<FileNode>(64)
            val stack = ArrayDeque<FileNode>()
            stack.addLast(root)
            while (stack.isNotEmpty() && results.size < limit) {
                val node = stack.removeLast()
                if (node !== root && node.name.lowercase().contains(q)) {
                    results.add(node)
                }
                if (node.isDirectory) {
                    node.children.forEach { stack.addLast(it) }
                }
            }
            results
        }

    /**
     * 删除节点（磁盘 + 目录树同步扣减统计），在 IO 线程执行。
     * 返回是否成功。
     */
    suspend fun deleteNode(node: FileNode): Boolean = withContext(Dispatchers.IO) {
        val ok = FileUtils.deleteOnDisk(node)
        if (ok) {
            withContext(Dispatchers.Default) {
                val parent = node.parent
                parent?.removeChild(node)
                // 沿祖先链扣减统计：目录需扣减自身
                val (bytes, files, dirs) = nodeStats(node)
                parent?.subtractStats(bytes, files, dirs)
            }
            _treeVersion.value += 1L
        }
        ok
    }

    private fun nodeStats(node: FileNode): Triple<Long, Long, Long> {
        return if (node.isDirectory) {
            Triple(node.size, node.fileCount, node.dirCountIncludingSelf())
        } else {
            Triple(node.size, 1L, 0L)
        }
    }

    // ---- 设置 ----

    fun setThemeMode(mode: com.example.storageanalyzer.util.ThemeMode) =
        settingsStore.setThemeMode(mode)

    fun setDefaultSort(sort: com.example.storageanalyzer.util.DefaultSort) =
        settingsStore.setDefaultSort(sort)

    fun setPostScanView(view: com.example.storageanalyzer.util.PostScanView) =
        settingsStore.setPostScanView(view)
}
