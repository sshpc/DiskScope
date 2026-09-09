package com.example.storageanalyzer.util

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 主题模式 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** 默认排序 */
enum class DefaultSort { SIZE, NAME }

/** 扫描完成后默认展示 */
enum class PostScanView { OVERVIEW, DIRS }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultSort: DefaultSort = DefaultSort.SIZE,
    val postScanView: PostScanView = PostScanView.OVERVIEW,
)

/**
 * 应用设置（SharedPreferences 轻量持久化，无需引入数据库）。
 * 通过 StateFlow 暴露，UI 可响应式收集。
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings = AppSettings(
        themeMode = ThemeMode.entries.getOrElse(prefs.getInt(KEY_THEME, 0)) { ThemeMode.SYSTEM },
        defaultSort = DefaultSort.entries.getOrElse(prefs.getInt(KEY_SORT, 0)) { DefaultSort.SIZE },
        postScanView = PostScanView.entries.getOrElse(prefs.getInt(KEY_POST_SCAN, 0)) { PostScanView.OVERVIEW },
    )

    private fun persist(update: (SharedPreferences.Editor) -> Unit) {
        prefs.edit().also(update).apply()
        _settings.value = read()
    }

    fun setThemeMode(mode: ThemeMode) = persist { it.putInt(KEY_THEME, mode.ordinal) }

    fun setDefaultSort(sort: DefaultSort) = persist { it.putInt(KEY_SORT, sort.ordinal) }

    fun setPostScanView(view: PostScanView) = persist { it.putInt(KEY_POST_SCAN, view.ordinal) }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_SORT = "default_sort"
        private const val KEY_POST_SCAN = "post_scan_view"
    }
}
