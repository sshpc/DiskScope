package com.example.storageanalyzer.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.storageanalyzer.access.AppUsage
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.util.PermissionUtils
import com.example.storageanalyzer.viewmodel.HomeViewModel

/**
 * 应用占用：按应用列出内部数据、外部数据与缓存的占用。
 *
 * 这个页面的存在意义：`Android/data` 虽然有直读通道（见 RestrictedPath），
 * 但没有「所有文件访问」权限时只能看到目录骨架、看不到文件与大小。
 * 系统统计接口不需要任何权限就能给出「每个应用占了多少」，
 * 正好补上这一块定量信息。
 *
 * 页面里刻意写清「能看到什么、看不到什么」，避免用户误以为是本 App 偷懒。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppStorageScreen(
    navController: NavController,
    viewModel: HomeViewModel,
) {
    val context = LocalContext.current
    val usages by viewModel.appUsages.collectAsStateWithLifecycle()
    val loading by viewModel.appUsagesLoading.collectAsStateWithLifecycle()

    var granted by remember { mutableStateOf(viewModel.hasUsageStatsAccess()) }
    var showHelp by remember { mutableStateOf(false) }
    var onlyUserApps by remember { mutableStateOf(true) }
    var sortByTotal by remember { mutableStateOf(true) }

    // 从系统设置返回时重新判断权限，并自动加载一次
    LaunchedEffect(Unit) {
        granted = viewModel.hasUsageStatsAccess()
        if (granted && usages.isEmpty()) viewModel.loadAppUsages()
    }

    val visible = remember(usages, onlyUserApps, sortByTotal) {
        val base = if (onlyUserApps) usages.filter { !it.isSystem } else usages
        if (sortByTotal) base.sortedByDescending { it.totalBytes }
        else base.sortedByDescending { it.dataBytes }
    }

    val totalBytes = remember(usages) { usages.sumOf { it.totalBytes } }
    val totalData = remember(usages) { usages.sumOf { it.dataBytes } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("应用占用") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (granted) {
                        IconButton(
                            onClick = { viewModel.loadAppUsages() },
                            enabled = !loading,
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            if (!granted) {
                item {
                    PermissionPrompt(
                        onGrant = {
                            context.startActivity(PermissionUtils.usageAccessIntent(context))
                        },
                        onWhy = { showHelp = true },
                    )
                }
                return@LazyColumn
            }

            if (loading) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "正在向系统查询 ${usages.size} 个应用…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (usages.isNotEmpty()) {
                item {
                    SummaryCard(
                        appCount = usages.size,
                        totalBytes = totalBytes,
                        dataBytes = totalData,
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = onlyUserApps,
                            onClick = { onlyUserApps = !onlyUserApps },
                            label = { Text(if (onlyUserApps) "仅第三方应用" else "含系统应用") },
                        )
                        FilterChip(
                            selected = sortByTotal,
                            onClick = { sortByTotal = !sortByTotal },
                            label = { Text(if (sortByTotal) "按总占用" else "按数据占用") },
                        )
                    }
                }
                items(visible, key = { it.packageName }) { usage ->
                    AppUsageRow(usage = usage)
                }
            } else if (!loading) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "没有读到应用统计。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "可能「使用情况访问」权限刚开启还未生效，点右上角刷新重试。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showHelp) {
        UsageAccessDialog(onDismiss = { showHelp = false })
    }
}

/** 未授权时的引导卡 */
@Composable
private fun PermissionPrompt(onGrant: () -> Unit, onWhy: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Android,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "需要「使用情况访问」权限",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Android 11 起，系统不再允许任何应用直接读取 Android/data 目录，" +
                    "连「所有文件访问」权限也不覆盖它，SAF 的目录选择器更是直接禁用了" +
                    "「使用此文件夹」按钮。\n\n" +
                    "开启「使用情况访问」后，可以读到每个应用（含 Android/data 部分）" +
                    "的准确占用。这不是 Root，也不是破解，是系统提供的官方统计接口。",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                Text("去开启使用情况访问")
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onWhy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("这个权限能做什么、不能做什么")
            }
        }
    }
}

/** 顶部汇总 */
@Composable
private fun SummaryCard(appCount: Int, totalBytes: Long, dataBytes: Long) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = "$appCount 个应用共占用 ${FormatUtils.formatSize(totalBytes)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "其中数据部分 ${FormatUtils.formatSize(dataBytes)}" +
                    "（含 Android/data 与内部私有目录）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Legend()
        }
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LegendItem(APP_COLOR, "应用本体")
        LegendItem(DATA_COLOR, "数据")
        LegendItem(CACHE_COLOR, "缓存")
    }
}

@Composable
private fun LegendItem(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val APP_COLOR = androidx.compose.ui.graphics.Color(0xFF3D7BD4)
private val DATA_COLOR = androidx.compose.ui.graphics.Color(0xFFE08A2E)
private val CACHE_COLOR = androidx.compose.ui.graphics.Color(0xFF8D9199)

/** 单个应用：名称 + 包名 + 三段占比条 + 总大小 */
@Composable
private fun AppUsageRow(usage: AppUsage) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = usage.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = usage.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = FormatUtils.formatSize(usage.totalBytes),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(6.dp))
        SegmentedBar(
            appRatio = usage.appRatio(),
            dataRatio = usage.dataRatio(),
            cacheRatio = usage.cacheRatio(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "数据 ${FormatUtils.formatSize(usage.dataBytes)}" +
                " · 缓存 ${FormatUtils.formatSize(usage.cacheBytes)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 三段占比条。
 *
 * 用 Row + weight 而不是 Canvas：占比之和恒为 1（totalBytes 为三者之和），
 * weight 分配天然无缝隙；有值为 0 的段直接不渲染，避免画出 0 宽的线。
 */
@Composable
private fun SegmentedBar(appRatio: Float, dataRatio: Float, cacheRatio: Float) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp),
    ) {
        if (appRatio > 0f) {
            Box(
                Modifier
                    .weight(appRatio)
                    .fillMaxSize()
                    .background(APP_COLOR)
            )
        }
        if (dataRatio > 0f) {
            Box(
                Modifier
                    .weight(dataRatio)
                    .fillMaxSize()
                    .background(DATA_COLOR)
            )
        }
        if (cacheRatio > 0f) {
            Box(
                Modifier
                    .weight(cacheRatio)
                    .fillMaxSize()
                    .background(CACHE_COLOR)
            )
        }
    }
}

/** 原理说明 */
@Composable
private fun UsageAccessDialog(onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("关于「使用情况访问」") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "能做什么",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "· 读出每个应用占用的空间，按「应用本体 / 数据 / 缓存」拆分\n" +
                        "· 数据部分包含 Android/data/<包名> 与内部私有目录\n" +
                        "· 可以按占用排序，找出最占地方的应用\n" +
                        "· 不需要 Root，不需要装 Shizuku，不需要电脑",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "不能做什么",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "· 看不到 Android/data 里的具体文件（系统只给聚合值）\n" +
                        "· 不能删除别的应用的数据\n" +
                        "· 不能进入目录逐层浏览\n\n" +
                        "想要文件级明细，只能靠 Shizuku 或 Root。这不是本 App 的限制，" +
                        "是 Android 11 之后系统层面的设计。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "怎么开启",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "设置 → 应用 → 特殊应用权限 → 使用情况访问 → 找到「存储空间分析器」→ 允许。\n\n" +
                        "不同厂商的路径名称略有差异（有的叫「有权查看使用情况的应用」）。" +
                        "开启后回到本页会自动刷新。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}
