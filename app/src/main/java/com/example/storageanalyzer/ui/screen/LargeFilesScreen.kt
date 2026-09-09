package com.example.storageanalyzer.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import com.example.storageanalyzer.scanner.ScanState
import com.example.storageanalyzer.ui.component.FileRow
import com.example.storageanalyzer.util.FormatUtils
import com.example.storageanalyzer.viewmodel.HomeViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val THRESHOLDS = listOf(
    100L * 1024 * 1024 to "100 MB",
    500L * 1024 * 1024 to "500 MB",
    1024L * 1024 * 1024 to "1 GB",
    5L * 1024 * 1024 * 1024 to "5 GB",
    10L * 1024 * 1024 * 1024 to "10 GB",
)

/** 大文件列表：阈值筛选 + 排序（按大小降序） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LargeFilesScreen(
    viewModel: HomeViewModel,
    onOpenFileDetail: (String) -> Unit,
) {
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    var thresholdIndex by remember { mutableStateOf(1) } // 默认 500 MB

    val hasResult = scanState is ScanState.Completed || scanState is ScanState.Cancelled

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("最大的文件") },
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
            if (!hasResult) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "请先在首页完成扫描",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    THRESHOLDS.forEachIndexed { index, (_, label) ->
                        FilterChip(
                            selected = thresholdIndex == index,
                            onClick = { thresholdIndex = index },
                            label = { Text(label) },
                        )
                    }
                }

                val files = remember(thresholdIndex, scanState) {
                    viewModel.topFiles(THRESHOLDS[thresholdIndex].first, 200)
                }

                if (files.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "没有大于 ${THRESHOLDS[thresholdIndex].second} 的文件",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn {
                        itemsIndexed(files, key = { _, node -> node.path }) { index, node ->
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, top = 10.dp),
                                ) {
                                    Text(
                                        text = "${index + 1}.",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                FileRow(
                                    node = node,
                                    onClick = { onOpenFileDetail(node.path) },
                                    showType = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
