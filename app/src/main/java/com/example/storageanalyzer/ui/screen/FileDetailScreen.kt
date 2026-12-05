package com.example.storageanalyzer.ui.screen

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.navigation.NavController
import com.example.storageanalyzer.access.RestrictedPath
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.ui.component.DeleteConfirmDialog
import com.example.storageanalyzer.util.FileUtils
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.viewmodel.HomeViewModel
import java.net.URLDecoder

/** 文件/目录详情：信息展示 + 打开/分享/删除 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileDetailScreen(
    encodedPath: String,
    navController: NavController,
    viewModel: HomeViewModel,
) {
    val context = LocalContext.current
    val path = remember(encodedPath) { URLDecoder.decode(encodedPath, "UTF-8") }
    val node = remember(path, viewModel.scanState.value) {
        viewModel.nodeForPath(path)
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // 打开/分享特权路径需要先把文件复制到应用缓存
    val lister = viewModel.accessManager.lister()
    // SAF 授权的目录本进程也读不到，必须走 ContentResolver 复制
    val safTree = node?.let { viewModel.safTreeFor(it.path) }
    val cachesLocally = node != null && !node.isDirectory &&
        FileUtils.isLocallyReadable(node.path)
    // Android/data、Android/obb 里的文件：路径改写后能否读，取决于「所有文件访问」权限
    val restricted = node != null && RestrictedPath.isRestricted(node.path)
    val restrictedReadable = node != null && restricted && !node.isDirectory &&
        FileUtils.isRestrictedReadable(node.path)
    val readableNow = cachesLocally || restrictedReadable

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("文件详情") },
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
        if (node == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "文件不存在或已被删除",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    ),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(16.dp))
                        DetailRow("路径", node.path)
                        DetailRow(
                            "大小",
                            if (node.inaccessible) "无法访问" else FormatUtils.formatSize(node.size),
                        )
                        DetailRow("类型", FileUtils.typeDescription(node))
                        DetailRow("修改时间", FormatUtils.formatDateTime(node.lastModified))
                        if (node.isDirectory) {
                            DetailRow("文件数", FormatUtils.formatCount(node.fileCount))
                            DetailRow("目录数", FormatUtils.formatCount(node.dirCount))
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                if (!node.isDirectory) {
                    if (!readableNow) {
                        Text(
                            text = if (restricted) {
                                "该文件属于其他应用。列出目录与统计大小不需要权限，" +
                                    "但读取内容需要在系统设置里开启「所有文件访问」。"
                            } else {
                                "该文件位于受保护目录，打开/分享时会先复制到应用缓存。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = {
                                val ok = FileUtils.openFile(context, node, lister, safTree)
                                if (!ok) {
                                    Toast.makeText(
                                        context,
                                        when {
                                            readableNow -> "没有找到可以打开此文件的应用。"
                                            restricted ->
                                                "无法读取该文件：请在系统设置中开启「所有文件访问」权限。"
                                            else -> "无法读取该文件，请确认已授予 Root 或 Shizuku 权限。"
                                        },
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("打开")
                        }
                        OutlinedButton(
                            onClick = {
                                if (!FileUtils.shareFile(context, node, lister, safTree)) {
                                    Toast.makeText(
                                        context,
                                        if (restricted) {
                                            "无法读取该文件：请在系统设置中开启「所有文件访问」权限。"
                                        } else {
                                            "无法读取该文件，请确认已授予 Root 或 Shizuku 权限。"
                                        },
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Text(" 分享")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = " 删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && node != null) {
        DeleteConfirmDialog(
            node = node,
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteNode(node) { ok ->
                    if (ok) {
                        Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                        navController.popBackStack()
                    } else {
                        Toast.makeText(
                            context,
                            if (restricted) {
                                "删除失败：Android/data 等受限目录需要「所有文件访问」权限才能修改。"
                            } else {
                                "删除失败，可能没有对应权限"
                            },
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
