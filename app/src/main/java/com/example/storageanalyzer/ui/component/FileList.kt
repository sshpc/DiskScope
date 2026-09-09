package com.example.storageanalyzer.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.storageanalyzer.data.FileNode
import com.example.storageanalyzer.util.FileType
import com.example.storageanalyzer.util.FileUtils
import com.example.storageanalyzer.util.FormatUtils

/** 文件类型 → 图标 */
fun FileType.icon(): ImageVector = when (this) {
    FileType.VIDEO -> Icons.Filled.VideoLibrary
    FileType.IMAGE -> Icons.Filled.Image
    FileType.AUDIO -> Icons.Filled.MusicNote
    FileType.DOCUMENT -> Icons.Filled.Description
    FileType.ARCHIVE -> Icons.Filled.Archive
    FileType.APK -> Icons.Filled.Android
    FileType.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
}

/** 文件类型 → 颜色（浅淡专业风格） */
fun FileType.color(): Color = when (this) {
    FileType.VIDEO -> Color(0xFFD84A4A)
    FileType.IMAGE -> Color(0xFF8E5BC7)
    FileType.AUDIO -> Color(0xFFE08A2E)
    FileType.DOCUMENT -> Color(0xFF3D7BD4)
    FileType.ARCHIVE -> Color(0xFF8A6D3B)
    FileType.APK -> Color(0xFF4CAF6D)
    FileType.OTHER -> Color(0xFF8D9199)
}

@Composable
fun FileTypeIcon(node: FileNode, modifier: Modifier = Modifier) {
    if (node.isDirectory) {
        Icon(
            imageVector = Icons.Filled.Folder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = modifier,
        )
    } else {
        val type = FileUtils.fileTypeOf(node)
        Icon(
            imageVector = type.icon(),
            contentDescription = null,
            tint = type.color(),
            modifier = modifier,
        )
    }
}

/** 单行文件/目录条目 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(
    node: FileNode,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showType: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeIcon(node, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = when {
                node.isDirectory && node.inaccessible -> "无法访问"
                node.isDirectory -> buildString {
                    append(FormatUtils.formatCount(node.fileCount))
                    append(" 个文件")
                    if (node.dirCount > 0) {
                        append(" · ")
                        append(FormatUtils.formatCount(node.dirCount))
                        append(" 个目录")
                    }
                }
                showType -> FileUtils.typeDescription(node) + " · " +
                    FormatUtils.formatDate(node.lastModified)
                else -> FormatUtils.formatDateTime(node.lastModified)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (node.inaccessible) "—" else FormatUtils.formatSize(node.size),
            style = MaterialTheme.typography.titleMedium,
            color = if (node.inaccessible) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/** 可复用文件列表（LazyColumn，支持长按） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileList(
    nodes: List<FileNode>,
    onNodeClick: (FileNode) -> Unit,
    onNodeLongClick: ((FileNode) -> Unit)? = null,
    showType: Boolean = false,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        items(nodes, key = { it.path }) { node ->
            FileRow(
                node = node,
                onClick = { onNodeClick(node) },
                onLongClick = onNodeLongClick?.let { cb -> { cb(node) } },
                showType = showType,
            )
        }
    }
}

/** 大小占比条（在行内显示相对父目录的比例） */
@Composable
fun SizeBar(ratio: Float, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(1.dp),
            )
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxWidth(ratio.coerceIn(0.02f, 1f))
                .height(2.dp)
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(1.dp),
                )
        )
    }
}
