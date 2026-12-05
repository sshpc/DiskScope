package com.example.storageanalyzer.repository

import android.content.Context
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.AccessManager
import com.example.storageanalyzer.access.AppStorageStats
import com.example.storageanalyzer.access.AppUsage
import com.example.storageanalyzer.access.Volume
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.data.ScanResult
import com.example.storageanalyzer.scanner.ScanManager
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.scanner.StorageScanner
import com.example.storageanalyzer.util.AppSettings
import com.example.storageanalyzer.util.FileUtils
import com.example.storageanalyzer.util.SettingsStore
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

    val accessManager = AccessManager(appContext)

    /** 应用占用统计（需要「使用情况访问」权限；无权限时 load 返回空列表） */
    private val appStats = AppStorageStats(appContext)

    val scanState: StateFlow<ScanState> = scanManager.state

    private val settingsStore = SettingsStore(appContext)
    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _volumes = MutableStateFlow<List<Volume>>(emptyList())
    val volumes: StateFlow<List<Volume>> = _volumes.asStateFlow()

    /** 当前访问级别（NONE 表示没权限） */
    private val _accessLevel = MutableStateFlow(AccessLevel.NONE)
    val accessLevel: StateFlow<AccessLevel> = _accessLevel.asStateFlow()

    /** 权限探测结果快照（含 Root/Shizuku 各自可用性，驱动 UI 的授权入口） */
    private val _accessSnapshot = MutableStateFlow(
        com.example.storageanalyzer.access.AccessManager.Snapshot(
            level = AccessLevel.NONE,
            rootAvailable = false,
            shizukuInstalled = false,
            shizukuGranted = false,
            directAvailable = false,
            safTreeCount = 0,
        )
    )
    val accessSnapshot: StateFlow<com.example.storageanalyzer.access.AccessManager.Snapshot> =
        _accessSnapshot.asStateFlow()

    /** 权限探测是否完成 */
    private val _detecting = MutableStateFlow(true)
    val detecting: StateFlow<Boolean> = _detecting.asStateFlow()

    /** 目录树版本号：删除等修改后递增，驱动 UI 立即刷新（无需重新扫描） */
    private val _treeVersion = MutableStateFlow(0L)
    val treeVersion: StateFlow<Long> = _treeVersion.asStateFlow()

    /** 大文件索引（扫描完成后一次性构建，按大小降序） */
    @Volatile
    private var filesIndex: List<FileNode> = emptyList()

    init {
        scope.launch { refreshAccess() }
    }

    /** 重新探测权限 + 刷新卷列表（Android 11+ 需在系统设置里授权后回到 App 调用） */
    suspend fun refreshAccess(): AccessLevel = withContext(Dispatchers.IO) {
        _detecting.value = true
        try {
            val level = accessManager.detect()
            _accessLevel.value = level
            _accessSnapshot.value = accessManager.snapshot()
            _volumes.value = accessManager.listVolumes()
            level
        } finally {
            _detecting.value = false
        }
    }

    fun refreshVolumesAsync() {
        scope.launch {
            _accessLevel.value = accessManager.current
            _accessSnapshot.value = accessManager.snapshot()
            _volumes.value = accessManager.listVolumes()
        }
    }

    /** 请求 Shizuku 授权；授权结果通过回调刷新状态 */
    fun requestShizukuPermission() {
        com.example.storageanalyzer.access.ShizukuSupport.requestPermission()
    }

    /** 释放特权 shell 会话（Activity 销毁时调用） */
    fun release() {
        accessManager.release()
    }

    fun startScan(volume: Volume) {
        // SAF 卷用 SAF 通道；它的 level 与特权等级无关，单独处理。
        // 受限目录（Android/data、Android/obb）在无特权时靠路径改写直读，
        // 能力上等价于「普通权限」，因此按 DIRECT 记账，UI 据此提示哪些文件打不开。
        val level = when {
            volume.safTree != null -> AccessLevel.SAF
            volume.kind == com.example.storageanalyzer.access.VolumeKind.RESTRICTED ->
                if (accessManager.current.isPrivileged) accessManager.current else AccessLevel.DIRECT
            else -> accessManager.current
        }
        val lister = accessManager.listerFor(volume)
        if (lister == null) {
            // 特权会话可能已被系统回收：明确报错而不是静默什么都不做
            scanManager.failWith(
                when {
                    volume.safTree != null ->
                        "SAF 授权已失效，请重新在「特权与 SAF」页面授权该目录。"
                    volume.requiredLevel.isPrivileged ->
                        "特权通道不可用：请确认 Root 或 Shizuku 仍在运行，并重新授权。"
                    else ->
                        "没有可用的存储读取权限。"
                }
            )
            return
        }
        scanManager.startScan(
            scope = scope,
            rootPath = volume.rootPath,
            rootLabel = volume.label,
            lister = lister,
            level = level,
            prunePath = pruneFor(volume.rootPath),
            onComplete = { result ->
                buildFilesIndex(result)
            },
        )
    }

    // ---- SAF 授权 ----

    /** 当前已授权的 SAF 目录树 */
    val safTrees: List<com.example.storageanalyzer.access.SafTree>
        get() = accessManager.safTrees

    /** 保存用户刚授权（或拒绝）的目录树 */
    fun onSafTreePicked(uri: android.net.Uri?): Boolean {
        if (uri == null) return false
        val tree = accessManager.persistSafTree(uri) ?: return false
        scope.launch { refreshAccess() }
        return tree.rootPath.isNotEmpty()
    }

    fun releaseSafTree(tree: com.example.storageanalyzer.access.SafTree) {
        accessManager.releaseSafTree(tree)
        scope.launch { refreshAccess() }
    }

    /** 该路径能否通过 SAF 访问（用于文件操作判断） */
    fun safTreeFor(path: String): com.example.storageanalyzer.access.SafTree? =
        accessManager.safTrees
            .filter { path == it.rootPath || path.startsWith(it.rootPath.trimEnd('/') + "/") }
            .maxByOrNull { it.rootPath.length }

    /**
     * 扫描根为 / 时的剪枝规则。
     *
     * 关键点：`/data/media/0` 与 `/storage/emulated/0` 是**同一份数据**的两种视图
     * （前者是 FUSE/sdcardfs 的底层目录，后者是用户可见路径）。
     * 若两个都扫，同一份照片会被统计两次，总占用直接虚高。
     * 因此扫 / 时用 /data/media 代表这份数据，跳过 /storage/emulated。
     */
    private fun pruneFor(rootPath: String): (String) -> Boolean {
        if (rootPath.trimEnd('/') != "") {
            return { false }
        }
        return { path ->
            path == "/proc" || path.startsWith("/proc/") ||
                path == "/sys" || path.startsWith("/sys/") ||
                path == "/dev" || path.startsWith("/dev/") ||
                path == "/acct" || path == "/config" || path == "/d" || path == "/seccomp" ||
                path == "/storage/emulated" || path.startsWith("/storage/emulated/")
        }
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

    /** 规范化扫描根路径，供「结果是否属于当前卷」的判断使用 */
    fun sameVolume(a: String, b: String): Boolean =
        normalize(a) == normalize(b)

    private fun normalize(path: String): String = path.trimEnd('/').ifEmpty { "/" }

    /** 根节点（用于目录浏览） */
    val rootNode: FileNode?
        get() = currentResult?.root

    /** 按完整路径查找节点（基于已扫描的目录树，不触碰磁盘） */
    fun findNodeByPath(path: String): FileNode? {
        val root = rootNode ?: return null
        if (path == root.path) return root
        var node: FileNode = root
        val rootPath = root.path.trimEnd('/')
        val relative = if (rootPath == "" || rootPath == "/") {
            path.trimStart('/')
        } else if (path.startsWith(rootPath)) {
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
     * 特权路径（/data、Android/data）下用 shell 的 rm -rf，普通路径用 File API，
     * SAF 授权目录用 DocumentsContract。
     */
    suspend fun deleteNode(node: FileNode): Boolean = withContext(Dispatchers.IO) {
        val ok = FileUtils.deleteOnDisk(
            appContext,
            node.path,
            node.isDirectory,
            accessManager.current,
            accessManager.lister(),
            safTreeFor(node.path),
        )
        if (ok) {
            withContext(Dispatchers.Default) {
                val parent = node.parent
                parent?.removeChild(node)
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

    // ---- 应用占用统计（使用情况访问）----

    /** 应用占用列表（按总占用降序）；未授权时为空 */
    private val _appUsages = MutableStateFlow<List<AppUsage>>(emptyList())
    val appUsages: StateFlow<List<AppUsage>> = _appUsages.asStateFlow()

    /** 应用统计是否正在加载 */
    private val _appUsagesLoading = MutableStateFlow(false)
    val appUsagesLoading: StateFlow<Boolean> = _appUsagesLoading.asStateFlow()

    /**
     * 加载应用占用统计。
     *
     * 每个包一次 Binder 查询，几百个应用需要数秒，因此：
     * - 只在用户主动进入该页面时调用，不在启动时预取；
     * - 用协程取消支持用户中途离开；
     * - 失败（未授权）时静默返回空列表，由 UI 提示去授权。
     */
    suspend fun loadAppUsages(): List<AppUsage> = withContext(Dispatchers.IO) {
        _appUsagesLoading.value = true
        try {
            val list = appStats.load()
            _appUsages.value = list
            list
        } catch (t: kotlinx.coroutines.CancellationException) {
            throw t
        } catch (t: Throwable) {
            _appUsages.value = emptyList()
            emptyList()
        } finally {
            _appUsagesLoading.value = false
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