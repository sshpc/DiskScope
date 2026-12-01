package com.example.storageanalyzer.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.ui.component.DeleteConfirmDialog
import com.example.storageanalyzer.ui.component.FileList
import com.example.storageanalyzer.ui.component.LabeledTreemapView
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.viewmodel.BrowserViewModel
import com.example.storageanalyzer.viewmodel.HomeViewModel
import com.example.storageanalyzer.viewmodel.SortMode
import java.net.URLDecoder
import java.net.URLEncoder

/** 目录浏览：列表 + Treemap 切换 + 排序 + 下钻/返回 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    encodedPath: String,
    navController: NavController,
    homeViewModel: HomeViewModel,
) {
    // "__root__" 占位符：指向当前扫描结果的根目录
    val rootPath = homeViewModel.currentResult?.root?.path
    val path = remember(encodedPath, rootPath) {
        when {
            encodedPath == "__root__" && rootPath != null -> rootPath
            encodedPath == "__root__" -> "__root__"
            else -> URLDecoder.decode(encodedPath, "UTF-8")
        }
    }
    val viewModel: BrowserViewModel = viewModel(
        key = "browser_${if (path == "__root__") encodedPath else path}"
    ) {
        BrowserViewModel(homeViewModel, path)
    }

    val sortMode by viewModel.sortMode.collectAsStateWithLifecycle()
    val treeVersion by homeViewModel.treeVersion.collectAsStateWithLifecycle()
    var showTreemap by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<FileNode?>(null) }

    val node = remember(path, homeViewModel.scanState.value, treeVersion) {
        if (path == "__root__") null else homeViewModel.nodeForPath(path)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = node?.name ?: "目录",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showTreemap = !showTreemap }) {
                        // 两个分支之前用的是同一个图标，看不出当前处于哪种视图
                        Icon(
                            imageVector = if (showTreemap) {
                                Icons.AutoMirrored.Filled.ViewList
                            } else {
                                Icons.Filled.GridView
                            },
                            contentDescription = if (showTreemap) "列表视图" else "可视化视图",
                            tint = if (showTreemap) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(onClick = { sortMenuOpen = true }) {
                        val asc = sortMode in listOf(
                            SortMode.SIZE_ASC, SortMode.NAME_ASC, SortMode.FILES_ASC
                        )
                        Icon(
                            imageVector = if (asc) {
                                Icons.Filled.ArrowUpward
                            } else {
                                Icons.Filled.ArrowDownward
                            },
                            contentDescription = "排序",
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                    ) {
                        SortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (mode == sortMode) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                },
                                onClick = {
                                    viewModel.setSortMode(mode)
                                    sortMenuOpen = false
                                },
                            )
                        }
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
        ) {
            if (node == null) {
                NotFoundContent()
            } else {
                // 目录概要
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    if (node.inaccessible) {
                        Text(
                            text = "无法访问此目录（Android 权限限制）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(
                            text = "${FormatUtils.formatSize(node.size)} · " +
                                "${FormatUtils.formatCount(node.fileCount)} 个文件 · " +
                                "${FormatUtils.formatCount(node.dirCount)} 个目录",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (showTreemap) {
                    androidx.compose.runtime.key(treeVersion) {
                        LabeledTreemapView(
                            node = node,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            onNodeClick = { clicked ->
                                if (clicked.isDirectory) {
                                    navController.navigate("browser/" + URLEncoder.encode(clicked.path, "UTF-8"))
                                } else {
                                    navController.navigate("detail/" + URLEncoder.encode(clicked.path, "UTF-8"))
                                }
                            },
                        )
                    }
                } else {
                    val sorted = remember(node, sortMode, treeVersion) {
                        node?.let { viewModel.sortedChildren(it) } ?: emptyList()
                    }
                    FileList(
                        nodes = sorted,
                        onNodeClick = { clicked ->
                            if (clicked.isDirectory) {
                                navController.navigate("browser/" + URLEncoder.encode(clicked.path, "UTF-8"))
                            } else {
                                navController.navigate("detail/" + URLEncoder.encode(clicked.path, "UTF-8"))
                            }
                        },
                        onNodeLongClick = { clicked ->
                            pendingDelete = clicked
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        DeleteConfirmDialog(
            node = target,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                val t = target
                pendingDelete = null
                homeViewModel.deleteNode(t) { }
            },
        )
    }
}

@Composable
private fun NotFoundContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        Text(
            text = "尚未扫描，请先在首页开始扫描",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
