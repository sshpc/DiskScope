package com.example.storageanalyzer.ui.screen

import android.content.Intent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.storageanalyzer.access.AccessLevel
import com.example.storageanalyzer.access.SafGrantStore
import com.example.storageanalyzer.access.SafTree
import com.example.storageanalyzer.viewmodel.HomeViewModel

/**
 * 特权与 SAF：集中管理所有「非普通权限」的访问通道。
 *
 * 设计意图：用户不需要理解 Android 的权限体系，只需要在这个页面看到
 * 「现在能扫什么、还差什么、点哪个按钮能补上」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessScreen(
    navController: NavController,
    viewModel: HomeViewModel,
) {
    val context = LocalContext.current
    val level by viewModel.accessLevel.collectAsStateWithLifecycle()
    val snapshot by viewModel.accessSnapshot.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    var showSafHelp by remember { mutableStateOf(false) }
    var pendingRelease by remember { mutableStateOf<SafTree?>(null) }

    // SAF 选择器
    //
    // 关键实现细节（踩过的坑都写在这里，避免以后改坏）：
    // 1. ACTION_OPEN_DOCUMENT_TREE 从 API 21 起就有，是正规入口；
    // 2. EXTRA_INITIAL_URI 让选择器直接落在目标目录，减少用户翻找；
    // 3. 拿到 uri 后必须 takePersistableUriPermission，否则重启就失效；
    // 4. 读取权限必须显式带上 FLAG_GRANT_PERSISTABLE_URI_PERMISSION。
    val safLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafTreePicked(uri)
    }

    fun launchSafPicker(initial: android.net.Uri) {
        try {
            safLauncher.launch(initial)
        } catch (t: Throwable) {
            // 个别 ROM 不支持 EXTRA_INITIAL_URI，退回不带初始位置的选择器
            safLauncher.launch(null)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("特权与 SAF") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = "当前：${level.label}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = level.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(16.dp))

            // ---- SAF ----
            SectionCard(
                title = "SAF 授权（推荐，无需 Root / 无需装其他软件）",
                subtitle = "用系统文件选择器亲手授权目录，授权后重启 App 依然有效。",
            ) {
                Text(
                    text = "已授权 ${snapshot.safTreeCount} 个目录",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))

                Button(
                    onClick = { launchSafPicker(SafGrantStore.androidDataUri()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("授权 Android/data")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { launchSafPicker(SafGrantStore.androidObbUri()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("授权 Android/obb")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { launchSafPicker(SafGrantStore.sharedRootUri()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("授权共享存储根目录")
                }

                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { showSafHelp = true }) {
                    Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("为什么 Android/data 需要用这种方式授权？")
                }

                // 已授权列表
                val trees = viewModel.safTrees
                if (trees.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "已授权目录",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    trees.forEach { tree ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = tree.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = tree.rootPath,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { pendingRelease = tree }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "撤销授权",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- Shizuku ----
            SectionCard(
                title = "Shizuku（可选，速度更快）",
                subtitle = if (snapshot.shizukuInstalled) {
                    if (snapshot.shizukuGranted) "已授权" else "已安装，尚未授权"
                } else {
                    "未安装"
                },
            ) {
                Text(
                    text = "Shizuku 借 ADB 身份直接读文件系统，速度接近普通权限，" +
                        "适合需要频繁全盘扫描的场景。它与 SAF 是两条独立通道，可以只选其一。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                if (snapshot.shizukuInstalled && !snapshot.shizukuGranted) {
                    Button(
                        onClick = { viewModel.requestShizukuPermission() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("向 Shizuku 申请授权")
                    }
                } else if (!snapshot.shizukuInstalled) {
                    Text(
                        text = "未检测到 Shizuku。若不想安装任何软件，用上面的 SAF 授权即可。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- Root ----
            SectionCard(
                title = "Root（可选，能力最强）",
                subtitle = if (snapshot.rootAvailable) "已可用" else "未检测到",
            ) {
                Text(
                    text = "拥有 uid=0 后可扫描整个 /data 与系统分区，获得最完整的统计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))

            // ---- 可扫描范围 ----
            SectionCard(
                title = "当前可扫描范围",
                subtitle = "在首页选择对应卷即可开始扫描",
            ) {
                val scanVolumes = volumes.filter { it.kind != com.example.storageanalyzer.access.VolumeKind.SAF_DIR }
                scanVolumes.forEach { v ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(v.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (v.available) "可扫描" else "不可用",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (v.available) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                val safVolumes = volumes.filter { it.kind == com.example.storageanalyzer.access.VolumeKind.SAF_DIR }
                if (safVolumes.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "SAF 卷（${safVolumes.size} 个，扫描较慢）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    safVolumes.forEach { v ->
                        Text(
                            text = "· ${v.label}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    if (showSafHelp) {
        SafExplanationDialog(onDismiss = { showSafHelp = false })
    }

    pendingRelease?.let { tree ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRelease = null },
            title = { Text("撤销授权？") },
            text = { Text("撤销后，该目录将无法再被扫描，需要重新授权。\n\n${tree.rootPath}") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.releaseSafTree(tree)
                    pendingRelease = null
                }) {
                    Text("撤销", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRelease = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/**
 * SAF 原理说明。
 *
 * 这里刻意写得保守：不同 Android 版本、不同 ROM 的选择器行为有差异，
 * 不要把「一定能选中 Android/data」写成承诺，否则用户照着做失败会觉得是 App 的问题。
 */
@Composable
private fun SafExplanationDialog(onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SAF 是怎么读到 Android/data 的") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "SAF（Storage Access Framework）是 Android 官方的跨应用文件访问方案：" +
                        "由你亲手在系统文件选择器里点选目录，App 只拿到这个目录的访问权，" +
                        "不需要 MANAGE_EXTERNAL_STORAGE 这类敏感权限，也不需要 Root。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text("操作步骤", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1. 点上面的「授权 Android/data」\n" +
                        "2. 系统选择器会打开，定位到 Android/data\n" +
                        "3. 点底部的「使用此文件夹」并允许\n\n" +
                        "如果选择器没有自动定位，可以手动进入 内部存储 → Android → data。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text("几点需要提前知道", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "· Android 11 起，部分系统版本的选择器会隐藏 Android/data，" +
                        "导致这个目录根本点不到。这是系统限制，不是本 App 的问题。\n" +
                        "· 各版本对「能否选中 Android 下的子目录」行为不一致，" +
                        "如果授权失败，可以改为授权整个「内部存储」根目录，再从里面浏览。\n" +
                        "· SAF 每个目录都要单独查询一次，扫描明显比普通权限慢，这是它的固有代价。\n" +
                        "· 授权会被系统持久保存，重启 App 不需要重新授权；卸载 App 后失效。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "如果 Android/data 实在选不中，可以改用 Shizuku（免 Root，但需安装一次）" +
                        "或 Root。三条通道的效果一样，只是代价不同。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}
