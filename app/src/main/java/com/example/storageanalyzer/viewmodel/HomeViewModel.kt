package com.example.storageanalyzer.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.data.ScanResult
import com.example.storageanalyzer.repository.StorageRepository
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.util.AppSettings
import com.example.storageanalyzer.util.DefaultSort
import com.example.storageanalyzer.util.PermissionUtils
import com.example.storageanalyzer.util.PostScanView
import com.example.storageanalyzer.util.StorageVolumeInfo
import com.example.storageanalyzer.util.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 应用级 ViewModel（Activity 作用域，各页面共享）。
 * 持有扫描状态、存储卷、设置与目录树查询能力。
 */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = StorageRepository(app, viewModelScope)

    val scanState: StateFlow<ScanState> = repository.scanState
    val volumes: StateFlow<List<StorageVolumeInfo>> = repository.volumes
    val settings: StateFlow<AppSettings> = repository.settings
    val treeVersion: StateFlow<Long> = repository.treeVersion

    private val _permissionGranted = MutableStateFlow(PermissionUtils.hasStoragePermission(app))
    val permissionGranted: StateFlow<Boolean> = _permissionGranted.asStateFlow()

    fun refreshPermissionState() {
        _permissionGranted.value =
            PermissionUtils.hasStoragePermission(getApplication())
        if (_permissionGranted.value) {
            repository.refreshVolumes()
        }
    }

    fun startScan(volume: StorageVolumeInfo) = repository.startScan(volume)

    fun startScanFirstVolume() {
        volumes.value.firstOrNull()?.let { repository.startScan(it) }
    }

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
}
