package com.example.storageanalyzer.scanner

import com.example.storageanalyzer.data.ScanProgress
import com.example.storageanalyzer.data.ScanResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** 扫描状态 */
sealed class ScanState {
    /** 尚未扫描 */
    data object Idle : ScanState()

    /** 扫描进行中 */
    data class Scanning(val progress: ScanProgress) : ScanState()

    /** 扫描完成 */
    data class Completed(val result: ScanResult) : ScanState()

    /** 用户取消（保留已扫描的部分结果供浏览） */
    data class Cancelled(val result: ScanResult) : ScanState()

    /** 扫描出错 */
    data class Error(val message: String) : ScanState()
}

/**
 * 扫描任务管理：负责启动、取消扫描，并对外暴露唯一的 ScanState 流。
 */
class ScanManager(private val scanner: StorageScanner) {

    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var job: Job? = null

    val isScanning: Boolean
        get() = _state.value is ScanState.Scanning

    fun startScan(
        scope: CoroutineScope,
        rootFile: File,
        rootLabel: String,
        onComplete: (ScanResult) -> Unit,
    ) {
        cancelScan(join = false)
        job = scope.launch {
            _state.value = ScanState.Scanning(
                ScanProgress(0, 0, 0, rootFile.absolutePath, 0)
            )
            try {
                val result = scanner.scan(
                    rootFile = rootFile,
                    rootLabel = rootLabel,
                    onProgress = { progress ->
                        _state.value = ScanState.Scanning(progress)
                    },
                    onCancel = { partial ->
                        _state.value = ScanState.Cancelled(partial)
                        onComplete(partial)
                    },
                )
                _state.value = ScanState.Completed(result)
                onComplete(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = ScanState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** 取消扫描。join=false 时立即返回（不等待协程真正退出）。 */
    fun cancelScan(join: Boolean = true) {
        val j = job
        job = null
        j?.cancel()
        if (join && j != null) {
            // 由调用方自行决定是否等待；这里不阻塞
        }
    }
}
