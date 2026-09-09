package com.example.storageanalyzer.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.ui.component.FileRow
import com.example.storageanalyzer.ui.component.LabeledTreemapView
import com.example.storageanalyzer.ui.component.ScanProgressCard
import com.example.storageanalyzer.ui.component.StorageOverview
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.util.PermissionUtils
import com.example.storageanalyzer.viewmodel.HomeViewModel

/** 首页：存储概览 + 权限 + 扫描 + 最大目录 + Treemap */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onBrowseDir: (String) -> Unit,
    onOpenFileDetail: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val permissionGranted by viewModel.permissionGranted.collectAsStateWithLifecycle()
    val treeVersion by viewModel.treeVersion.collectAsStateWithLifecycle()

    var selectedVolumeIndex by remember { mutableStateOf(0) }

    // 从系统设置页返回时刷新权限状态
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionState()
            }
        })
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> viewModel.refreshPermissionState() }

    // 当前扫描结果与最大目录（删除后随 treeVersion 刷新）
    val result = (scanState as? ScanState.Completed)?.result
        ?: (scanState as? ScanState.Cancelled)?.result
    val topDirs = remember(result, treeVersion) {
        if (result != null) viewModel.topDirectories(10) else emptyList()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    text = "存储空间分析器",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.IconButton(onClick = onOpenSettings) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (!permissionGranted) {
                    PermissionCard(
                        onRequest = {
                            if (PermissionUtils.needsRuntimePermission()) {
                                permissionLauncher.launch(PermissionUtils.runtimePermission())
                            } else {
                                context.startActivity(PermissionUtils.allFilesAccessIntent(context))
                            }
                        }
                    )
                    Spacer(Modifier.height(12.dp))
                } else if (volumes.isEmpty()) {
                    Text(
                        text = "未检测到可访问的存储卷",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // 多个存储卷（内部 + SD 卡）切换
                    if (volumes.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            volumes.forEachIndexed { index, volume ->
                                FilterChip(
                                    selected = selectedVolumeIndex == index,
                                    onClick = { selectedVolumeIndex = index },
                                    label = { Text(volume.label) },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    val volume = volumes[selectedVolumeIndex.coerceIn(volumes.indices)]
                    StorageOverview(volume = volume)
                    Spacer(Modifier.height(12.dp))

                    when (val state = scanState) {
                        is ScanState.Idle -> {
                            Button(
                                onClick = { viewModel.startScan(volume) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("开始扫描")
                            }
                        }

                        is ScanState.Scanning -> {
                            ScanProgressCard(
                                progress = state.progress,
                                onCancel = { viewModel.cancelScan() },
                            )
                        }

                        is ScanState.Completed, is ScanState.Cancelled -> {
                            val result = when (state) {
                                is ScanState.Completed -> state.result
                                is ScanState.Cancelled -> state.result
                                else -> null
                            }
                            if (result != null && result.rootPath == volume.rootPath) {
                                ScanResultSummary(
                                    result.fileCount,
                                    result.dirCount,
                                    result.totalBytes,
                                    result.durationMs,
                                    cancelled = result.cancelled,
                                    onRescan = { viewModel.startScan(volume) },
                                )
                                if (result.hasInaccessible) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "部分目录受 Android 系统权限限制，扫描结果可能不是完整磁盘统计。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { viewModel.startScan(volume) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("开始扫描")
                                }
                            }
                        }

                        is ScanState.Error -> {
                            Text(
                                text = "扫描出错：${state.message}",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }

        // 最大目录
        if (result != null && topDirs.isNotEmpty()) {
            item {
                SectionHeader("最大的目录")
            }
            items(topDirs, key = { it.path }) { dir ->
                FileRow(
                    node = dir,
                    onClick = { onBrowseDir(dir.path) },
                )
            }

            // Treemap
            item {
                SectionHeader("空间占用图")
                androidx.compose.runtime.key(treeVersion) {
                    LabeledTreemapView(
                        node = result.root,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(260.dp),
                        onNodeClick = { node ->
                            if (node.isDirectory) {
                                onBrowseDir(node.path)
                            } else {
                                onOpenFileDetail(node.path)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun ScanResultSummary(
    fileCount: Long,
    dirCount: Long,
    totalBytes: Long,
    durationMs: Long,
    cancelled: Boolean,
    onRescan: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = if (cancelled) "扫描已取消（部分结果）" else "扫描完成",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            SummaryRow("文件", FormatUtils.formatCount(fileCount))
            SummaryRow("目录", FormatUtils.formatCount(dirCount))
            SummaryRow("占用", FormatUtils.formatSize(totalBytes))
            SummaryRow("耗时", FormatUtils.formatDuration(durationMs))
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onRescan,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("重新扫描")
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PermissionCard(onRequest: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = "需要存储访问权限",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "为了分析手机中的文件和目录，需要允许 App 访问设备存储。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRequest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("授权访问")
            }
        }
    }
}
