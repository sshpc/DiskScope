package com.example.storageanalyzer.viewmodel

import androidx.lifecycle.ViewModel
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.util.DefaultSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 目录列表排序方式 */
enum class SortMode(val label: String) {
    SIZE_DESC("大小 从大到小"),
    SIZE_ASC("大小 从小到大"),
    NAME_ASC("名称 A-Z"),
    NAME_DESC("名称 Z-A"),
    FILES_DESC("文件数 最多"),
    FILES_ASC("文件数 最少"),
}

/**
 * 目录浏览页 ViewModel：持有当前路径与排序状态。
 * 数据来自共享的 HomeViewModel（目录树），本类只管理浏览态。
 */
class BrowserViewModel(
    private val homeViewModel: HomeViewModel,
    startPath: String,
) : ViewModel() {

    private val _path = MutableStateFlow(startPath)
    val path: StateFlow<String> = _path.asStateFlow()

    // 初始排序取用户在设置里选择的默认值
    private val _sortMode = MutableStateFlow(
        when (homeViewModel.settings.value.defaultSort) {
            DefaultSort.SIZE -> SortMode.SIZE_DESC
            DefaultSort.NAME -> SortMode.NAME_ASC
        }
    )
    val sortMode: StateFlow<SortMode> = _sortMode.asStateFlow()

    val node: FileNode?
        get() = homeViewModel.nodeForPath(_path.value)

    fun navigateTo(newPath: String) {
        _path.value = newPath
    }

    fun setSortMode(mode: SortMode) {
        _sortMode.value = mode
    }

    /** 排序后的子节点（目录在前，其次按当前排序） */
    fun sortedChildren(node: FileNode): List<FileNode> {
        val children = node.children
        val dirs = children.filter { it.isDirectory }
        val files = children.filter { !it.isDirectory }
        val comparator = when (sortMode.value) {
            SortMode.SIZE_DESC -> compareByDescending<FileNode> { it.size }
            SortMode.SIZE_ASC -> compareBy { it.size }
            SortMode.NAME_ASC -> compareBy { it.name.lowercase() }
            SortMode.NAME_DESC -> compareByDescending { it.name.lowercase() }
            SortMode.FILES_DESC -> compareByDescending<FileNode> { if (it.isDirectory) it.fileCount else 1L }
            SortMode.FILES_ASC -> compareBy<FileNode> { if (it.isDirectory) it.fileCount else 1L }
        }
        return dirs.sortedWith(comparator) + files.sortedWith(comparator)
    }
}
