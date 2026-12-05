package com.example.storageanalyzer.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.Volume
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.ui.component.AccessLevelCard
import com.example.storageanalyzer.ui.component.FileRow
import com.example.storageanalyzer.ui.component.LabeledTreemapView
import com.example.storageanalyzer.ui.component.ScanProgressCard
import com.example.storageanalyzer.ui.component.StorageOverview
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.util.PermissionUtils
import com.example.storageanalyzer.viewmodel.HomeViewModel

/** 首页：访问级别 + 存储概览 + 扫描范围 + 最大目录 + Treemap */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onBrowseDir: (String) -> Unit,
    onOpenFileDetail: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenAccess: () -> Unit = {},
    onOpenAppStorage: () -> Unit = {},
) {
    val context = LocalContext.current
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val accessLevel by viewModel.accessLevel.collectAsStateWithLifecycle()
    val detecting by viewModel.detecting.collectAsStateWithLifecycle()
    val treeVersion by viewModel.treeVersion.collectAsStateWithLifecycle()

    var selectedRoot by remember { mutableStateOf<String?>(null) }

    // 从系统设置页 / Shizuku 授权页返回时重新探测权限
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResumeRefresh()
            }
        })
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> viewModel.refreshAccess() }

    val snapshot by viewModel.accessSnapshot.collectAsStateWithLifecycle()

    val result = (scanState as? ScanState.Completed)?.result
        ?: (scanState as? ScanState.Cancelled)?.result
    val topDirs = remember(result, treeVersion) {
        if (result != null) viewModel.topDirectories(10) else emptyList()
    }

    // 默认选中「内部存储」；特权卷在列表尾部，需要用户主动选择
    val selected = volumes.firstOrNull { it.rootPath == selectedRoot }
        ?: volumes.firstOrNull { it.kind == com.example.storageanalyzer.access.VolumeKind.SHARED }
        ?: volumes.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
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
                AccessLevelCard(
                    level = accessLevel,
                    rootAvailable = snapshot.rootAvailable,
                    shizukuInstalled = snapshot.shizukuInstalled,
                    shizukuGranted = snapshot.shizukuGranted,
                    safTreeCount = snapshot.safTreeCount,
                    allFilesAccess = snapshot.directAvailable,
                    onRequestStorage = {
                        if (PermissionUtils.needsRuntimePermission()) {
                            permissionLauncher.launch(PermissionUtils.runtimePermission())
                        } else {
                            context.startActivity(PermissionUtils.allFilesAccessIntent(context))
                        }
                    },
                    onRequestShizuku = { viewModel.requestShizukuPermission() },
                    onOpenShizukuHelp = { onOpenAccess() },
                )

                Spacer(Modifier.height(10.dp))

                // 按应用汇总的定量视图：不需要任何权限，
                // 与受限目录的文件树互补
                AppStorageEntry(onClick = onOpenAppStorage)

                Spacer(Modifier.height(12.dp))

                if (detecting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "正在检测可用权限…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (selected == null) {
                    Text(
                        text = "未检测到可访问的存储卷",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.refreshAccess() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新检测权限")
                    }
                } else {
                    VolumeChips(
                        volumes = volumes,
                        selected = selected,
                        onSelect = { selectedRoot = it.rootPath },
                    )
                    Spacer(Modifier.height(12.dp))

                    // SAF 卷与受限目录拿不到 StatFs 容量，显示说明卡而不是空的容量环
                    if (selected.kind == com.example.storageanalyzer.access.VolumeKind.SAF_DIR) {
                        SafVolumeCard(volume = selected)
                    } else if (selected.kind == com.example.storageanalyzer.access.VolumeKind.RESTRICTED) {
                        RestrictedVolumeCard(volume = selected)
                    } else {
                        StorageOverview(volume = selected)
                    }
                    Spacer(Modifier.height(12.dp))

                    if (!selected.available) {
                        Text(
                            text = selected.unavailableReason ?: "该存储卷当前不可扫描",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    ScanAction(
                        viewModel = viewModel,
                        volume = selected,
                        scanState = scanState,
                        allFilesAccess = snapshot.directAvailable,
                    )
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

/**
 * 「应用占用」入口卡。
 *
 * 放在首页而不是藏进设置里：Android 11+ 的用户点开 Android/data 发现是空的，
 * 第一反应是「这软件没用」。这里直接给出替代路径，避免误解。
 */
@Composable
private fun AppStorageEntry(onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.Filled.Android,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "查看应用占用（Android/data）",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "按应用查看占用，含系统统计接口给出的准确数值",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 存储卷切换（内部存储 / SD 卡 / 应用数据 / 整个系统 / SAF 授权目录） */
@Composable
private fun VolumeChips(
    volumes: List<Volume>,
    selected: Volume,
    onSelect: (Volume) -> Unit,
) {
    if (volumes.size <= 1) return
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        volumes.forEach { volume ->
            FilterChip(
                selected = volume.rootPath == selected.rootPath,
                onClick = { onSelect(volume) },
                label = { Text(volume.label) },
                enabled = volume.available,
                colors = FilterChipDefaults.filterChipColors(
                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                ),
            )
        }
    }
}

/**
 * 受限目录缺少「所有文件访问」时的解释条。
 *
 * 这种情况下 FUSE 会按 uid 过滤 readdir 结果：目录还在，别人的文件直接消失，
 * 于是「扫描完成，占用 0 B」。不解释的话用户只会觉得应用坏了。
 */
@Composable
private fun MissingAllFilesHint() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "只看到了目录骨架",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "没有「所有文件访问」权限时，系统会把其他应用的文件从读取结果里过滤掉，" +
                    "所以这里的目录、文件数偏少，占用接近 0。" +
                    "这不是扫描出错；开启该权限后重新扫描即可看到真实大小。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * 受限目录（Android/data、Android/obb）的说明卡。
 *
 * 这类目录没有独立的 StatFs 容量，而且「能列目录」与「能读文件」是两件事：
 * 前者无需任何权限，后者需要「所有文件访问」。卡里必须把这点讲清楚，
 * 否则用户会以为扫描出来的结果是坏的。
 */
@Composable
private fun RestrictedVolumeCard(volume: Volume) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = volume.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = volume.rootPath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "系统从 Android 11 起会拦截这两个目录，但拦截只看路径字符串。" +
                    "本应用改写路径后即可直接进入，不需要 Root、Shizuku 或其他软件。\n\n" +
                    "有无「所有文件访问」权限，看到的内容不同：\n" +
                    "· 没有该权限：可以浏览完整的目录结构，但其他应用的文件会被系统隐藏，" +
                    "统计结果接近 0；\n" +
                    "· 有该权限：文件与大小都能统计，也能打开、分享、删除。\n\n" +
                    "想在系统设置里开启，点上方的「授予存储权限」。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * SAF 卷的说明卡。
 *
 * SAF 目录拿不到 StatFs 容量（它只是一棵授权出来的子树），
 * 所以这里不画容量环，改为说明这条通道的性质和扫描代价。
 */
@Composable
private fun SafVolumeCard(volume: Volume) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = volume.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = volume.rootPath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "该目录由你通过系统文件选择器授权，不需要 Root 或其他软件。" +
                    "扫描走 SAF 接口，每个目录都要单独查询，速度比普通权限慢，请耐心等待。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** 「开始扫描 / 扫描中 / 结果摘要」三态 */
@Composable
private fun ScanAction(
    viewModel: HomeViewModel,
    volume: Volume,
    scanState: ScanState,
    allFilesAccess: Boolean,
) {
    when (scanState) {
        is ScanState.Scanning -> {
            ScanProgressCard(
                progress = scanState.progress,
                onCancel = { viewModel.cancelScan() },
            )
        }

        is ScanState.Completed, is ScanState.Cancelled -> {
            val result = when (scanState) {
                is ScanState.Completed -> scanState.result
                is ScanState.Cancelled -> scanState.result
                else -> null
            }
            // 用规范化比较，避免 "/" 与 "//" 之类的差异导致误判为「不是本次扫描」
            val sameVolume = result != null &&
                result.rootPath.trimEnd('/').ifEmpty { "/" } ==
                volume.rootPath.trimEnd('/').ifEmpty { "/" }
            if (result != null && sameVolume) {
                ScanResultSummary(
                    fileCount = result.fileCount,
                    dirCount = result.dirCount,
                    totalBytes = result.totalBytes,
                    durationMs = result.durationMs,
                    cancelled = result.cancelled,
                    accessLevel = result.accessLevel,
                    inaccessibleCount = result.inaccessibleCount,
                    onRescan = { viewModel.startScan(volume) },
                )
                // 受限目录在缺权限时只会扫到目录骨架，必须解释，否则用户以为是统计错误
                if (!allFilesAccess &&
                    volume.kind == com.example.storageanalyzer.access.VolumeKind.RESTRICTED
                ) {
                    Spacer(Modifier.height(10.dp))
                    MissingAllFilesHint()
                }
            } else {
                ScanButton(volume = volume, onScan = { viewModel.startScan(volume) })
            }
        }

        is ScanState.Error -> {
            Text(
                text = "扫描出错：${scanState.message}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        is ScanState.Idle -> {
            ScanButton(volume = volume, onScan = { viewModel.startScan(volume) })
        }
    }
}

@Composable
private fun ScanButton(volume: Volume, onScan: () -> Unit) {
    Button(
        onClick = onScan,
        modifier = Modifier.fillMaxWidth(),
        enabled = volume.available,
    ) {
        Text(if (volume.rootPath == "/") "扫描整个系统" else "开始扫描")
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
    accessLevel: AccessLevel,
    inaccessibleCount: Long,
    onRescan: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (cancelled) "扫描已取消（部分结果）" else "扫描完成",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = accessLevel.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(10.dp))
            SummaryRow("文件", FormatUtils.formatCount(fileCount))
            SummaryRow("目录", FormatUtils.formatCount(dirCount))
            SummaryRow("占用", FormatUtils.formatSize(totalBytes))
            SummaryRow("耗时", FormatUtils.formatDuration(durationMs))
            if (inaccessibleCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = buildString {
                        append("有 ")
                        append(FormatUtils.formatCount(inaccessibleCount))
                        append(" 个目录无法访问")
                        if (accessLevel == AccessLevel.DIRECT) {
                            append("，它们多半属于其他应用，读取内容需要「所有文件访问」权限。")
                        } else {
                            append("。")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
