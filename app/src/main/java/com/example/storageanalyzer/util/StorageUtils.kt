package com.example.storageanalyzer.util

import android.os.Environment
import android.os.StatFs
import java.io.File

/** 一个可扫描的存储卷（内部存储 / SD 卡） */
data class StorageVolumeInfo(
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val isRemovable: Boolean,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0)
    val usedRatio: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

/** 存储卷发现与容量统计 */
object StorageUtils {

    /**
     * 枚举当前可访问的存储卷：
     * - 内部共享存储 /storage/emulated/0
     * - SD 卡 /storage/XXXX-XXXX（如果存在且可读）
     */
    fun getVolumes(): List<StorageVolumeInfo> {
        val volumes = mutableListOf<StorageVolumeInfo>()

        val internal = Environment.getExternalStorageDirectory()
        statFs(internal.absolutePath)?.let { stat ->
            volumes.add(
                StorageVolumeInfo(
                    label = "内部存储",
                    rootPath = internal.absolutePath,
                    totalBytes = stat.totalBytes,
                    availableBytes = stat.availableBytes,
                    isRemovable = false,
                )
            )
        }

        // SD 卡目录形如 /storage/XXXX-XXXX
        val storageRoot = File("/storage")
        val sdDirs = try {
            storageRoot.listFiles()
                ?.filter { f ->
                    f.isDirectory && f.name.matches(Regex("^[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}$"))
                }
        } catch (e: SecurityException) {
            null
        }
        sdDirs?.forEach { dir ->
            if (!dir.canRead()) return@forEach
            statFs(dir.absolutePath)?.let { stat ->
                volumes.add(
                    StorageVolumeInfo(
                        label = "SD 卡（${dir.name}）",
                        rootPath = dir.absolutePath,
                        totalBytes = stat.totalBytes,
                        availableBytes = stat.availableBytes,
                        isRemovable = true,
                    )
                )
            }
        }
        return volumes
    }

    private fun statFs(path: String): StatFs? = try {
        StatFs(path)
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: SecurityException) {
        null
    }
}
