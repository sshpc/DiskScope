package com.example.storageanalyzer.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 存储权限工具：
 * - API 30+：MANAGE_EXTERNAL_STORAGE（所有文件访问）
 * - API 29 及以下：READ_EXTERNAL_STORAGE 运行时权限
 */
object PermissionUtils {

    /** 当前是否具备扫描所需的存储权限 */
    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /** 是否需要运行时弹窗授权（API < 30） */
    fun needsRuntimePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R

    fun runtimePermission(): String = Manifest.permission.READ_EXTERNAL_STORAGE

    /** API 30+ 跳转「所有文件访问」系统设置页的 Intent */
    fun allFilesAccessIntent(context: Context): Intent {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        }
        return intent
    }

    // ---- 使用情况访问（PACKAGE_USAGE_STATS）----
    //
    // 这是 appop 类型权限，无法通过 requestPermissions 弹出，
    // 只能引导用户到系统设置里手动开关。Settings.ACTION_USAGE_ACCESS_SETTINGS
    // 从 API 21 起存在，可以直接落到「使用情况访问」列表页。

    /**
     * 是否已获得「使用情况访问」权限。
     *
     * 用 AppOpsManager 判断而不是 checkSelfPermission：
     * 该权限在 manifest 里声明后 checkSelfPermission 可能返回 GRANTED，
     * 但实际 appop 仍是 MODE_DEFAULT（未开启），查询统计会抛 SecurityException。
     * 只有 checkOpNoThrow 的结果才是真实可用的状态。
     */
    fun hasUsageStatsAccess(context: Context): Boolean = try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val uid = android.os.Process.myUid()
        // unsafeCheckOpNoThrow 是 API 29+ 引入、API 36 标记为 deprecated 的只读查询；
        // 替代品 checkOpNoThrow 在 API 29+ 也已 deprecated，两者都需要放宽警告。
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                uid,
                context.packageName,
            )
        } else {
            appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                uid,
                context.packageName,
            )
        }
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (t: Throwable) {
        false
    }

    /**
     * 跳转「使用情况访问」设置页。
     *
     * 优先用带包名的 `ACTION_USAGE_ACCESS_SETTINGS`（部分 ROM 支持直接定位到本应用），
     * 失败则退回不带参数的列表页；再失败退回应用详情页——
     * 三条路总有一条能到，不能让用户卡在死按钮上。
     */
    fun usageAccessIntent(context: Context): Intent {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (direct.resolveActivity(context.packageManager) != null) return direct
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
