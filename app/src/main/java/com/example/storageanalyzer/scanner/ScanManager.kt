package com.example.storageanalyzer.scanner

import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.Lister
import com.example.storageanalyzer.data.ScanProgress
import com.example.storageanalyzer.data.ScanResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
        rootPath: String,
        rootLabel: String,
        lister: Lister,
        level: AccessLevel,
        prunePath: (String) -> Boolean = { false },
        onComplete: (ScanResult) -> Unit,
    ) {
        cancelScan()
        job = scope.launch {
            _state.value = ScanState.Scanning(
                ScanProgress(0, 0, 0, rootPath, 0)
            )
            try {
                val result = scanner.scan(
                    rootPath = rootPath,
                    rootLabel = rootLabel,
                    lister = lister,
                    level = level,
                    prunePath = prunePath,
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

    /** 取消扫描。 */
    fun cancelScan() {
        val j = job
        job = null
        j?.cancel()
    }

    /** 直接进入错误态（例如特权通道在建会话时失效） */
    fun failWith(message: String) {
        cancelScan()
        _state.value = ScanState.Error(message)
    }
}
