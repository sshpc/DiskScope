package com.example.storageanalyzer.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.AccessManager
import com.example.storageanalyzer.access.AppUsage
import com.example.storageanalyzer.access.SafTree
import com.example.storageanalyzer.access.Volume
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.data.ScanResult
import com.example.storageanalyzer.repository.StorageRepository
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.util.AppSettings
import com.example.storageanalyzer.util.DefaultSort
import com.example.storageanalyzer.util.PostScanView
import com.example.storageanalyzer.util.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 应用级 ViewModel（Activity 作用域，各页面共享）。
 * 持有扫描状态、访问级别、存储卷、设置与目录树查询能力。
 */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = StorageRepository(app, viewModelScope)

    val scanState: StateFlow<ScanState> = repository.scanState
    val volumes: StateFlow<List<Volume>> = repository.volumes
    val settings: StateFlow<AppSettings> = repository.settings
    val treeVersion: StateFlow<Long> = repository.treeVersion
    val accessLevel: StateFlow<AccessLevel> = repository.accessLevel
    val accessSnapshot: StateFlow<AccessManager.Snapshot> = repository.accessSnapshot
    val detecting: StateFlow<Boolean> = repository.detecting

    val accessManager get() = repository.accessManager

    /** 已授权的 SAF 目录树 */
    val safTrees: List<SafTree> get() = repository.safTrees

    /** 是否拥有任何可用权限 */
    val hasAnyAccess: Boolean get() = accessLevel.value != AccessLevel.NONE

    fun refreshAccess() {
        viewModelScope.launch { repository.refreshAccess() }
    }

    /** 从系统设置页 / Shizuku 授权页 / SAF 选择器返回时调用 */
    fun onResumeRefresh() {
        viewModelScope.launch {
            repository.refreshAccess()
        }
    }

    fun requestShizukuPermission() = repository.requestShizukuPermission()

    // ---- SAF ----

    /** 用户在系统文件选择器里授权了某个目录（取消时 uri 为 null） */
    fun onSafTreePicked(uri: android.net.Uri?, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = repository.onSafTreePicked(uri)
            onResult(ok)
        }
    }

    fun releaseSafTree(tree: SafTree) = repository.releaseSafTree(tree)

    fun safTreeFor(path: String): SafTree? = repository.safTreeFor(path)

    // ---- 应用占用统计 ----

    val appUsages: StateFlow<List<AppUsage>> = repository.appUsages
    val appUsagesLoading: StateFlow<Boolean> = repository.appUsagesLoading

    fun loadAppUsages(onDone: (List<AppUsage>) -> Unit = {}) {
        viewModelScope.launch {
            onDone(repository.loadAppUsages())
        }
    }

    fun hasUsageStatsAccess(): Boolean =
        com.example.storageanalyzer.util.PermissionUtils.hasUsageStatsAccess(getApplication())

    // ---- 扫描 ----

    fun startScan(volume: Volume) = repository.startScan(volume)

    fun cancelScan() = repository.cancelScan()

    val currentResult: ScanResult? get() = repository.currentResult

    fun nodeForPath(path: String): FileNode? = repository.findNodeByPath(path)

    fun topDirectories(limit: Int = 10): List<FileNode> = repository.topDirectories(limit)

    fun topFiles(thresholdBytes: Long, limit: Int = 200): List<FileNode> =
        repository.topFiles(thresholdBytes, limit)

    fun search(query: String, onResult: (List<FileNode>) -> Unit) {
        viewModelScope.launch {
            onResult(repository.search(query))
        }
    }

    fun deleteNode(node: FileNode, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(repository.deleteNode(node))
        }
    }

    fun setThemeMode(mode: ThemeMode) = repository.setThemeMode(mode)

    fun setDefaultSort(sort: DefaultSort) = repository.setDefaultSort(sort)

    fun setPostScanView(view: PostScanView) = repository.setPostScanView(view)

    override fun onCleared() {
        super.onCleared()
        // 关闭特权 shell，避免 App 退出后残留一个 su / sh 子进程
        repository.release()
    }
}
