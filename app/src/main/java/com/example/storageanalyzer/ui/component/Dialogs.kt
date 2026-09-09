package com.example.storageanalyzer.ui.component

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.util.FormatUtils

/** 删除前的二次确认对话框 */
@Composable
fun DeleteConfirmDialog(
    node: FileNode,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确定删除？") },
        text = {
            Text(
                text = buildString {
                    append(node.name)
                    append("\n\n")
                    if (node.isDirectory) {
                        append("包含 ")
                        append(FormatUtils.formatCount(node.fileCount))
                        append(" 个文件，共 ")
                    }
                    append(FormatUtils.formatSize(node.size))
                    append("\n\n删除后无法恢复。")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = "删除",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
