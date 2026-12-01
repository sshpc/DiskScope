package com.example.storageanalyzer.access

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.UserHandle
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 一个应用的存储占用（由系统统计服务给出，不是我们扫目录算出来的）。
 *
 * @param appBytes 应用本体：APK + 解压出来的原生库 + `Android/obb/<pkg>` 下的扩展包
 * @param dataBytes 应用数据：内部私有目录 + `Android/data/<pkg>` 下的外部文件
 * @param cacheBytes 缓存：内部 cache + `Android/data/<pkg>/cache`
 * @param isSystem 是否预装应用（用于列表过滤）
 */
data class AppUsage(
    val packageName: String,
    val label: String,
    val uid: Int,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
    val isSystem: Boolean,
) {
    /** 该应用占用的总字节数 */
    val totalBytes: Long get() = appBytes + dataBytes + cacheBytes

    /** 数据部分占比（用于画分段条），无数据时为 0 */
    fun dataRatio(): Float = ratioOf(dataBytes)

    fun appRatio(): Float = ratioOf(appBytes)

    fun cacheRatio(): Float = ratioOf(cacheBytes)

    private fun ratioOf(part: Long): Float {
        val total = totalBytes
        return if (total <= 0L) 0f else part.toFloat() / total
    }
}

/**
 * 通过系统的 [StorageStatsManager] 读取「每个应用占了多少空间」。
 *
 * ## 为什么需要这条通道
 *
 * Android 11 起，`Android/data` 和 `Android/obb` 被系统在**文件 API 层**屏蔽：
 *
 * - `MANAGE_EXTERNAL_STORAGE`（所有文件访问）**不覆盖**这两个目录；
 * - SAF 的目录选择器会直接禁用「使用此文件夹」按钮（提示「为了保护隐私…」），
 *   用户连点都点不了，这不是权限被拒，是入口被封。
 *
 * 于是「不 Root、不装 Shizuku」的情况下，**唯一**能知道 Android/data 里到底占了
 * 多少空间的官方途径，就是让用户授予「使用情况访问」（`PACKAGE_USAGE_STATS`），
 * 再向系统查询每个应用的聚合统计。
 *
 * ## 代价与边界
 *
 * 拿到的是**聚合值**，不是文件树：能回答「微信占了 8 GB」，不能回答
 * 「微信里哪个文件最大」。要文件级明细仍然只能靠 Shizuku 或 Root。
 * 这是系统设计使然，不是实现取巧。
 *
 * ## 权限
 *
 * `PACKAGE_USAGE_STATS` 是 appop 类型，用户可以在
 * 设置 → 应用 → 特殊应用权限 → 使用情况访问 里手动开启，无需 Root。
 * 未授权时所有查询都会抛 `SecurityException`，此处统一捕获为「跳过」。
 */
class AppStorageStats(private val context: Context) {

    private val statsManager: StorageStatsManager? = try {
        context.getSystemService(StorageStatsManager::class.java)
    } catch (t: Throwable) {
        null
    }

    /**
     * 枚举所有已安装应用并查询其占用。
     *
     * 逐个包调用是必要的：系统没有提供「一次拿全部应用统计」的公开 API
     * （`queryExternalStatsForUser` 只给总量，不拆分到应用）。
     * 每个包一次 Binder 调用，300 个应用大约需要 1-3 秒。
     *
     * @param onProgress 进度回调（已完成数, 总数），用于驱动进度条
     */
    suspend fun load(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<AppUsage> = withContext(Dispatchers.IO) {
        val sm = statsManager ?: return@withContext emptyList()
        val pm = context.packageManager
        val apps = try {
            pm.getInstalledApplications(0)
        } catch (t: Throwable) {
            emptyList<ApplicationInfo>()
        }
        if (apps.isEmpty()) return@withContext emptyList()

        val out = ArrayList<AppUsage>(apps.size)
        var done = 0
        for (info in apps) {
            currentCoroutineContext().ensureActive()
            done++
            // 每 8 个报一次，避免进度更新本身成为开销
            if (done % 8 == 0) onProgress(done, apps.size)
            val usage = queryOne(sm, info) ?: continue
            // 完全没占用的包（多见于刚卸载残留的占位项）不进列表
            if (usage.totalBytes <= 0L) continue
            out.add(usage)
        }
        onProgress(apps.size, apps.size)
        out.sortWith(compareByDescending<AppUsage> { it.totalBytes }.thenBy { it.label })
        out
    }

    private fun queryOne(sm: StorageStatsManager, info: ApplicationInfo): AppUsage? = try {
        val user = UserHandle.getUserHandleForUid(info.uid)
        val stats = sm.queryStatsForPackage(
            StorageManager.UUID_DEFAULT,
            info.packageName,
            user,
        )
        AppUsage(
            packageName = info.packageName,
            label = labelOf(info),
            uid = info.uid,
            appBytes = stats.appBytes,
            dataBytes = stats.dataBytes,
            cacheBytes = stats.cacheBytes,
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
        )
    } catch (t: Throwable) {
        // NameNotFoundException：该包对当前用户不可见
        // SecurityException：没有「使用情况访问」权限
        // IOException：存储卷暂时不可用
        // 三种情况都只跳过这一个包，不能让整次枚举失败
        null
    }

    private fun labelOf(info: ApplicationInfo): String = try {
        info.loadLabel(context.packageManager).toString().ifBlank { info.packageName }
    } catch (t: Throwable) {
        info.packageName
    }
}
