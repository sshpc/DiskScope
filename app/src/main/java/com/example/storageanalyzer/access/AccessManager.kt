package com.example.storageanalyzer.access

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import com.example.storageanalyzer.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 一个可扫描的存储卷 */
data class Volume(
    val label: String,
    /** 真实根路径，如 /storage/emulated/0、/data、/ */
    val rootPath: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val kind: VolumeKind,
    /** 扫描该卷应使用的通道 */
    val requiredLevel: AccessLevel,
    /** 当前是否可扫描（权限不足或不存在时为 false） */
    val available: Boolean,
    /** 无法扫描的原因 */
    val unavailableReason: String? = null,
    /** SAF 卷对应的授权树；非 SAF 卷为 null */
    val safTree: SafTree? = null,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedRatio: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f

    /** 是否是 SAF 授权出来的卷 */
    val isSaf: Boolean get() = requiredLevel == AccessLevel.SAF
}

enum class VolumeKind {
    /** 共享存储 /storage/emulated/0 */
    SHARED,

    /** 应用数据 /data */
    APP_DATA,

    /** 外置 SD 卡 */
    REMOVABLE,

    /** 整个文件系统 / */
    SYSTEM,

    /** 通过 SAF 授权的目录（如 Android/data） */
    SAF_DIR,

    /**
     * 系统封禁但可绕过直读的目录（Android/data、Android/obb）。
     *
     * 枚举与统计大小不需要任何权限，只有读取文件内容需要「所有文件访问」。
     * 具体原理见 [RestrictedPath]。
     */
    RESTRICTED,
}

/**
 * 统一管理「当前能用什么权限扫描什么范围」。
 *
 * 通道探测：Root → Shizuku → 普通权限，三者取最高可用作为 [current]。
 * SAF 是**独立通道**，不参与这个排序——它由用户逐目录授权，
 * 因此单独记录在 [safTrees] 里，并按卷分别调度。
 *
 * Root 和 Shizuku 都要起子进程验证（`id`），避免「su 存在但不会响应」导致扫描卡住。
 */
class AccessManager(private val context: Context) {

    /** 当前探测到的最高特权级别（不含 SAF） */
    @Volatile
    var current: AccessLevel = AccessLevel.NONE
        private set

    /** 各通道可用性（用于 UI 展示，即使不是当前 level 也保留结果） */
    @Volatile
    var rootAvailable: Boolean = false
        private set

    @Volatile
    var shizukuAvailable: Boolean = false
        private set

    @Volatile
    var shizukuGranted: Boolean = false
        private set

    @Volatile
    var directAvailable: Boolean = false
        private set

    /** 已授权的 SAF 目录树（系统持久化，跨重启有效） */
    @Volatile
    var safTrees: List<SafTree> = emptyList()
        private set

    private val safStore = SafGrantStore(context)

    /** 上次尝试拉起 root shell 的时刻，用于冷却，避免每次回前台都弹 su 授权框 */
    @Volatile
    private var lastRootProbeAt: Long = 0L

    /** 当前级别对应的 Lister（惰性创建，Closeable） */
    @Volatile
    private var activeLister: Lister? = null

    /** 探测结果的快照，供 UI 响应式订阅 */
    data class Snapshot(
        val level: AccessLevel,
        val rootAvailable: Boolean,
        val shizukuInstalled: Boolean,
        val shizukuGranted: Boolean,
        val directAvailable: Boolean,
        val safTreeCount: Int,
    )

    fun snapshot(): Snapshot = Snapshot(
        level = current,
        rootAvailable = rootAvailable,
        shizukuInstalled = shizukuAvailable,
        shizukuGranted = shizukuGranted,
        directAvailable = directAvailable,
        safTreeCount = safTrees.size,
    )

    /**
     * 探测所有访问通道。
     * 注意：可能会启动子进程（su / Shizuku），应在 IO 线程调用。
     *
     * 复用策略：如果已有存活的 shell 会话，且权限状态没有变化，直接复用，
     * 避免每次回到前台都重新拉起一个 su 进程（Root 设备上会反复弹授权框）。
     */
    suspend fun detect(): AccessLevel = withContext(Dispatchers.IO) {
        val existing = activeLister

        directAvailable = PermissionUtils.hasStoragePermission(context)
        shizukuAvailable = ShizukuSupport.isAvailable()
        shizukuGranted = ShizukuSupport.hasPermission()
        // SAF 授权由系统持久化，每次探测都重新读一遍（用户可能刚授权或撤销）
        safTrees = safStore.grantedTrees()

        // 已有存活会话且身份没变 → 复用，只刷新卷列表
        if (existing is ShellLister) {
            val alive = existing.isAlive
            if (alive) {
                // 以 root 后端运行的 Shizuku 会话等价于 ROOT，必须按 current 而不是 lister.level 判断，
                // 否则下一次回到前台会把 ROOT 误降级成 SHIZUKU
                val effective = if (ShizukuSupport.serverUid() == 0) AccessLevel.ROOT else existing.level
                if (effective == AccessLevel.ROOT) {
                    rootAvailable = true
                    current = AccessLevel.ROOT
                    return@withContext AccessLevel.ROOT
                }
                shizukuAvailable = true
                shizukuGranted = true
                current = AccessLevel.SHIZUKU
                return@withContext AccessLevel.SHIZUKU
            }
            closeActive()
        }

        if (existing is DirectLister && directAvailable && current == AccessLevel.DIRECT) {
            return@withContext AccessLevel.DIRECT
        }

        closeActive()

        // Root 优先：能力最强
        val rootSession = try {
            // 冷却期内且上次没拿到 root → 不再重复起 su 进程
            // （每次回到前台都拉一次 su，在「装了 root 但拒绝授权」的设备上会反复弹框）
            if (!rootAvailable && SystemClock.elapsedRealtime() - lastRootProbeAt < ROOT_PROBE_COOLDOWN_MS) {
                null
            } else {
                lastRootProbeAt = SystemClock.elapsedRealtime()
                RootSupport.newShellSession()
            }
        } catch (t: Throwable) {
            null
        }
        if (rootSession != null) {
            rootAvailable = true
            activeLister = ShellLister(rootSession)
            current = AccessLevel.ROOT
            return@withContext AccessLevel.ROOT
        }
        rootAvailable = false

        // Shizuku：已安装 + 已授权
        if (shizukuAvailable && shizukuGranted) {
            val session = ShizukuSupport.newShellSession()
            if (session != null) {
                activeLister = ShellLister(session)
                // Shizuku 以 root 后端运行时，实际就是 root 能力
                current = if (ShizukuSupport.serverUid() == 0) AccessLevel.ROOT else AccessLevel.SHIZUKU
                return@withContext current
            }
        }

        if (directAvailable) {
            activeLister = DirectLister()
            current = AccessLevel.DIRECT
        } else {
            activeLister = null
            current = AccessLevel.NONE
        }
        current
    }

    /** 取当前可用的 Lister；没有则返回 null */
    fun lister(): Lister? {
        val l = activeLister
        if (l is ShellLister && !l.isAlive) return null
        return l
    }

    /**
     * 为某个卷选择列举通道。
     *
     * 规则：
     * - SAF 卷 → 用 [SafLister]，走它自己的授权树（与 shell 无关）
     * - 有存活的特权会话 → 用 shell，它是普通权限的超集，
     *   能顺带读到 `/storage/emulated/0/Android/data`
     * - 否则 → 普通 [DirectLister]
     *
     * 代价：shell 通道比 File API 慢一些（文本解析 + 管道），
     * 但换来的是「完整」——这正是本工具存在的意义。
     */
    fun listerFor(volume: Volume): Lister? {
        volume.safTree?.let { tree ->
            return SafLister(context, tree)
        }
        val privileged = lister()
        if (privileged != null && current.isPrivileged) return privileged
        return when (volume.requiredLevel) {
            AccessLevel.DIRECT -> DirectLister()
            else -> privileged
        }
    }

    /** 该卷当前能否扫描 */
    fun canScan(volume: Volume): Boolean = when {
        volume.safTree != null -> true
        // 受限目录的路径改写不受任何权限限制
        volume.kind == VolumeKind.RESTRICTED -> true
        volume.requiredLevel == AccessLevel.DIRECT -> directAvailable
        else -> current.isPrivileged
    }

    /** 授权一个新的 SAF 目录树，并立刻刷新列表 */
    fun persistSafTree(uri: android.net.Uri): SafTree? {
        val tree = safStore.persist(uri) ?: return null
        safTrees = safStore.grantedTrees()
        return tree
    }

    /** 撤销一个 SAF 授权 */
    fun releaseSafTree(tree: SafTree) {
        safStore.release(tree)
        safTrees = safStore.grantedTrees()
    }

    fun refreshSafTrees() {
        safTrees = safStore.grantedTrees()
    }

    /** 关闭当前会话（Activity 销毁或重新探测前调用，避免残留 shell 进程） */
    fun closeActive() {
        (activeLister as? java.io.Closeable)?.let {
            try {
                it.close()
            } catch (_: Throwable) {
            }
        }
        activeLister = null
    }

    fun release() {
        closeActive()
    }

    /**
     * 枚举可扫描的卷。
     *
     * 共享存储总是列出（权限不足时标记 available=false，UI 展示为「需要授权」）；
     * /data 与 / 仅在特权可用时列出，避免普通权限用户点进去看到空结果。
     * 用户通过 SAF 授权过的目录树，各自成为一个独立卷。
     */
    suspend fun listVolumes(): List<Volume> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Volume>()

        // 1. 共享存储（内部）
        val shared = Environment.getExternalStorageDirectory()
        val sharedStat = statFs(shared.absolutePath)
        val sharedAvailable = PermissionUtils.hasStoragePermission(context) ||
            canReadPath(shared.absolutePath) ||
            current.isPrivileged
        out.add(
            Volume(
                label = "内部存储",
                rootPath = shared.absolutePath,
                totalBytes = sharedStat?.first ?: 0L,
                availableBytes = sharedStat?.second ?: 0L,
                kind = VolumeKind.SHARED,
                requiredLevel = if (current.isPrivileged) current else AccessLevel.DIRECT,
                available = sharedAvailable,
                unavailableReason = "需要存储访问权限",
            )
        )

        // 2. Android/data 与 Android/obb
        //
        // 系统在 FUSE 层按路径字符串封禁这两个目录，插入零宽空格即可直读，
        // 不需要 Root、Shizuku 或「所有文件访问」。这类卷永远可扫描，
        // 只是「能不能打开文件」取决于是否持有「所有文件访问」权限。
        val sharedRoot = shared.absolutePath.trimEnd('/')
        listOf(
            "应用数据（Android/data）" to "$sharedRoot/Android/data",
            "应用外部数据（Android/obb）" to "$sharedRoot/Android/obb",
        ).forEach { (label, path) ->
            if (restrictedDirExists(path)) {
                out.add(
                    Volume(
                        label = label,
                        rootPath = path,
                        totalBytes = 0L,
                        availableBytes = 0L,
                        kind = VolumeKind.RESTRICTED,
                        requiredLevel = AccessLevel.DIRECT,
                        available = true,
                        unavailableReason = null,
                    )
                )
            }
        }

        // 3. SD 卡 /storage/XXXX-XXXX 与 /mnt/media_rw/XXXX-XXXX
        for (dir in removableRoots()) {
            val stat = statFs(dir.absolutePath) ?: continue
            out.add(
                Volume(
                    label = "SD 卡（${dir.name}）",
                    rootPath = dir.absolutePath,
                    totalBytes = stat.first,
                    availableBytes = stat.second,
                    kind = VolumeKind.REMOVABLE,
                    requiredLevel = if (current.isPrivileged) current else AccessLevel.DIRECT,
                    available = true,
                )
            )
        }

        // 4. 应用数据 /data
        //
        // 只有 Root 才列出来：Shizuku 的 shell 身份对 /data/data/<pkg> 一律 Permission denied，
        // 扫出来会是一大片「无法访问」，既慢又没有信息量。
        // Shell 身份真正能补的是 Android/data —— 那已经由「内部存储」卷覆盖了。
        if (current == AccessLevel.ROOT) {
            val dataDir = File("/data")
            if (dataDir.exists()) {
                val stat = statFsPrivileged("/data")
                out.add(
                    Volume(
                        label = "应用数据 (/data)",
                        rootPath = "/data",
                        totalBytes = stat?.first ?: 0L,
                        availableBytes = stat?.second ?: 0L,
                        kind = VolumeKind.APP_DATA,
                        requiredLevel = AccessLevel.ROOT,
                        available = true,
                    )
                )
            }
        }

        // 5. 整个文件系统（仅 root）
        if (current == AccessLevel.ROOT) {
            val stat = statFsPrivileged("/")
            out.add(
                Volume(
                    label = "整个系统 (/)",
                    rootPath = "/",
                    totalBytes = stat?.first ?: 0L,
                    availableBytes = stat?.second ?: 0L,
                    kind = VolumeKind.SYSTEM,
                    requiredLevel = AccessLevel.ROOT,
                    available = true,
                )
            )
        }

        // 6. 用户通过 SAF 授权的目录树
        //
        // 同一份数据可能既被特权通道覆盖、又有 SAF 授权。
        // 这里仍然独立列出：SAF 卷的意义是「不依赖任何特权」，
        // 用户可能只想在无 Root 环境下单独扫某几个应用的数据。
        for (tree in safTrees) {
            // 已经被前面的特权卷完整覆盖时，仍然展示（用户可以对比两条通道的结果），
            // 但标注出来，避免误以为是两份不同的数据。
            val coveredByPrivileged = current.isPrivileged &&
                tree.rootPath.startsWith(shared.absolutePath)
            out.add(
                Volume(
                    label = tree.label,
                    rootPath = tree.rootPath,
                    totalBytes = 0L,
                    availableBytes = 0L,
                    kind = VolumeKind.SAF_DIR,
                    requiredLevel = AccessLevel.SAF,
                    available = true,
                    unavailableReason = if (coveredByPrivileged) {
                        "该目录也被特权通道覆盖；SAF 卷用于无特权时的访问"
                    } else {
                        null
                    },
                    safTree = tree,
                )
            )
        }

        out
    }

    private fun removableRoots(): List<File> {
        val candidates = mutableListOf<File>()
        val sdPattern = Regex("^[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}$")

        listOf("/storage", "/mnt/media_rw").forEach { base ->
            val dirs = try {
                File(base).listFiles()
            } catch (t: Throwable) {
                null
            }
            dirs?.forEach { f ->
                val nameOk = sdPattern.matches(f.name) || f.name.startsWith("public:")
                if (f.isDirectory && nameOk && f.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
                    candidates.add(f)
                }
            }
        }

        // Android 11+ 的公开 API（可能为空，作为补充）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val sm = context.getSystemService(Context.STORAGE_SERVICE)
                if (sm is android.os.storage.StorageManager) {
                    sm.storageVolumes.forEach { v ->
                        val dir = try {
                            if (Build.VERSION.SDK_INT >= 30) v.directory else null
                        } catch (t: Throwable) {
                            null
                        }
                        if (dir != null && dir.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
                            candidates.add(dir)
                        }
                    }
                }
            } catch (t: Throwable) {
                // 忽略：拿不到就用 /storage 扫描结果
            }
        }

        return candidates.distinctBy { it.absolutePath }.filter { !ScanPrune.shouldSkip(it.absolutePath) }
    }

    /**
     * 受限目录是否存在。
     *
     * 直接 `exists()` 在 Android 11+ 上会被 FUSE 判为不可访问，
     * 所以这里连同改写后的路径一起判断；两者都不成立才认为设备上没有这个目录。
     */
    private fun restrictedDirExists(path: String): Boolean {
        if (canReadPath(path)) return true
        val encoded = RestrictedPath.encode(path) ?: return false
        return File(encoded).exists()
    }

    private fun canReadPath(path: String): Boolean = try {
        File(path).canRead()
    } catch (t: Throwable) {
        false
    }

    private fun statFs(path: String): Pair<Long, Long>? = try {
        val stat = StatFs(path)
        stat.totalBytes to stat.availableBytes
    } catch (t: Throwable) {
        null
    }

    /** 特权通道下取容量：普通 StatFs 对 /data、/ 通常也能用，失败再退回 df */
    private fun statFsPrivileged(path: String): Pair<Long, Long>? = statFs(path)

    private companion object {
        /**
         * Root 探测冷却时间。
         *
         * 场景：设备装了 su 但用户在弹窗里点了「拒绝」。
         * 此时每次 ON_RESUME 都重新起 su 会把授权框刷屏，所以冷却一段时间。
         * 用户点了「授予存储权限 / Shizuku 授权」等主动操作时走的是 refreshAccess()，
         * 同样受冷却影响——但那种情况下 root 不是必要条件，Shizuku/普通权限会先顶上。
         */
        const val ROOT_PROBE_COOLDOWN_MS = 15_000L
    }
}
