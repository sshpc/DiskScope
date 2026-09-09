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
}
