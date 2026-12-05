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
import androidx.compose.material.icons.filled.Android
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

            // ---- 受限目录（Android 11+ 免权限直读）----
            SectionCard(
                title = "Android/data 与 Android/obb（免权限直读）",
                subtitle = "不需要 Root、Shizuku 或其他软件即可进入并浏览目录结构；文件与大小需要「所有文件访问」。",
            ) {
                Text(
                    text = "Android 11 起，系统会在文件层拦截 Android/data 与 Android/obb：" +
                        "普通应用打开这两个路径会得到「拒绝访问」，SAF 选择器也把它们置灰。\n\n" +
                        "但这个拦截是按路径字符串匹配的，内核本身把路径当普通名字处理。" +
                        "本应用在路径中插入一个不可见的零宽空格后访问，实际落到同一个目录上，" +
                        "因此不需要任何权限就能进入这两个目录、浏览完整的目录结构。\n\n" +
                        "差异在于文件：没有「所有文件访问」权限时，系统还会对读目录做一次按 uid 过滤，" +
                        "其他应用的文件不会出现在结果里，统计接近 0。授予该权限后，" +
                        "文件与大小都能读到，也能打开、分享、删除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "在首页的存储卷里选择「应用数据（Android/data）」即可开始扫描。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(Modifier.height(12.dp))

            // ---- 应用占用（按应用聚合的定量视图）----
            SectionCard(
                title = "应用占用（按应用汇总）",
                subtitle = "系统统计接口给出的每个应用准确占用，含 Android/data 部分。",
            ) {
                Text(
                    text = "想按应用看「谁占了多少」时用这里：数字由系统 UsageStats 直接给出，" +
                        "不需要任何存储权限，也不受文件层拦截影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { navController.navigate("apps") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Android, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("查看应用占用")
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- SAF ----
            SectionCard(
                title = "SAF 授权（Android 10 及以下可用）",
                subtitle = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    "你的系统版本上选择器会拒绝 Android/data；" +
                        "该目录已由上面的直读通道覆盖，SAF 仍可用于其他目录。"
                } else {
                    "用系统文件选择器亲手授权目录，授权后重启 App 依然有效。"
                },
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
                    Text("为什么 Android/data 授权不了？")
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
 * 「为什么 Android/data 授权不了」说明。
 *
 * 这段文字是踩坑记录：最初以为 SAF 能读到 Android/data，
 * 实测发现系统选择器直接禁用「使用此文件夹」，提示「为了保护隐私，请选择其他文件夹」。
 * 该提示来自 DocumentsUI 的 `directory_blocked_header_subtitle` 字符串，
 * 是系统硬编码的拦截，任何 App 都绕不过。
 */
@Composable
private fun SafExplanationDialog(onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("为什么授权不了 Android/data") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "你在系统文件选择器里点「使用此文件夹」时，如果看到" +
                        "「无法使用此文件夹 / 为了保护隐私，请选择其他文件夹」，" +
                        "那不是权限被拒，也不是本 App 的问题——那是 DocumentsUI 的硬编码拦截。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text("系统做了什么", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Android 11 起，系统的文件选择器（DocumentsUI）对 Android/data 与 " +
                        "Android/obb 做了硬编码拦截：按钮直接置灰，App 连发起请求的机会都没有。\n\n" +
                        "同一个版本里，「所有文件访问」（MANAGE_EXTERNAL_STORAGE）也明确不覆盖" +
                        "这两个目录。也就是说，Google 有意让普通应用看不到别的应用的数据。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text("那还有什么办法", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1. 受限目录直读（默认开启，零门槛）\n" +
                        "   首页的「应用数据（Android/data）」「应用外部数据（Android/obb）」两个卷，" +
                        "不需要任何权限即可浏览并统计大小。\n" +
                        "   代价：读取文件内容需要「所有文件访问」权限。\n\n" +
                        "2. 应用占用统计\n" +
                        "   开启「使用情况访问」后，能按应用读到准确占用，包含 Android/data 部分。\n\n" +
                        "3. Shizuku / Root（可选）\n" +
                        "   拿到 shell 身份后可完整读写，Root 还能扫 /data 与系统分区。\n\n" +
                        "SAF 在 Android 10 及以下仍然可以授权 Android/data，" +
                        "所以这个入口保留了——换台旧设备或用旧系统时它依然有效。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "顺带说明：SAF 的权限是沿目录树**向下**的。" +
                        "授权一个目录只能访问它自己和它的子孙，子目录的授权不会反推给父目录，" +
                        "所以不存在「授权 data 顺带打通 obb」这回事，每个目录都要单独授权。",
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
