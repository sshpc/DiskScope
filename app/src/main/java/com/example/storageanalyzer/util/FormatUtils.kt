package com.example.storageanalyzer.util

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 格式化工具：文件大小、数量、时间 */
object FormatUtils {

    /**
     * 人类可读的文件大小：
     * <10 → 保留 2 位小数（2.83 GB）
     * <100 → 1 位小数（18.7 GB）
     * 其余 → 整数（512 MB）
     */
    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "0 B"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return trim(kb) + " KB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return trim(mb) + " MB"
        val gb = mb / 1024.0
        if (gb < 1024.0) return trim(gb) + " GB"
        val tb = gb / 1024.0
        return trim(tb) + " TB"
    }

    private fun trim(value: Double): String = when {
        value < 10 -> String.format(Locale.US, "%.2f", value)
        value < 100 -> String.format(Locale.US, "%.1f", value)
        else -> String.format(Locale.US, "%.0f", value)
    }

    /** 千分位数字：12,384 */
    fun formatCount(count: Long): String = NumberFormat.getIntegerInstance().format(count)

    /** 扫描耗时：18.4 秒 / 2 分 13 秒 */
    fun formatDuration(ms: Long): String {
        val seconds = ms / 1000.0
        if (seconds < 60) return String.format(Locale.US, "%.1f 秒", seconds)
        val totalSec = (ms / 1000).toInt()
        val min = totalSec / 60
        val sec = totalSec % 60
        return "$min 分 $sec 秒"
    }

    /** 扫描速度 */
    fun formatSpeed(bytesPerSecond: Long): String = formatSize(bytesPerSecond) + "/秒"

    /** 2026-09-08 */
    fun formatDate(timestamp: Long): String {
        if (timestamp <= 0) return "-"
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(timestamp))
    }

    /** 2026-09-08 20:32 */
    fun formatDateTime(timestamp: Long): String {
        if (timestamp <= 0) return "-"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
    }

    /** 百分比（0-100，保留 1 位小数） */
    fun formatPercent(ratio: Float): String =
        String.format(Locale.US, "%.1f%%", ratio * 100f)
}
