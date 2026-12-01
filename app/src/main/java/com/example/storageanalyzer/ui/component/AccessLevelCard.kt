package com.example.storageanalyzer.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.storageanalyzer.access.AccessLevel

/**
 * 访问级别卡片：展示当前权限状态，并提供升级入口。
 *
 * 权限能力从弱到强：普通 → Shizuku → Root。
 * 三档都展示出来，让用户知道「想扫 Android/data 需要做什么」。
 */
@Composable
fun AccessLevelCard(
    level: AccessLevel,
    rootAvailable: Boolean,
    shizukuInstalled: Boolean,
    shizukuGranted: Boolean,
    onRequestStorage: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenShizukuHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isFull = level == AccessLevel.ROOT
    val container = when {
        isFull -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        level == AccessLevel.SHIZUKU -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        level == AccessLevel.DIRECT -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isFull) Icons.Filled.Shield else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = if (isFull) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "访问级别：${level.label}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = level.description,
                style = MaterialTheme.typography.bodyMedium,
            )

            if (!isFull) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = buildString {
                        if (level.atLeast(AccessLevel.DIRECT)) {
                            append("Android/data、/data 等目录需要更高权限。")
                        } else {
                            append("尚未授权，无法扫描任何目录。")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(14.dp))

            // 普通存储权限
            if (!level.atLeast(AccessLevel.DIRECT)) {
                Button(
                    onClick = onRequestStorage,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("授予存储权限")
                }
                Spacer(Modifier.height(8.dp))
            }

            // Shizuku：已授权会直接体现为 SHIZUKU/ROOT，此处只在缺失时提示
            if (!shizukuGranted) {
                if (shizukuInstalled) {
                    OutlinedButton(
                        onClick = onRequestShizuku,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("通过 Shizuku 授权（免 Root）")
                    }
                } else if (!rootAvailable) {
                    OutlinedButton(
                        onClick = onOpenShizukuHelp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("如何读取 Android/data？")
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // 能力清单
            Spacer(Modifier.height(4.dp))
            CapabilityRow("共享存储（照片、下载、文档）", level.atLeast(AccessLevel.DIRECT))
            CapabilityRow("Android/data、Android/obb", level.atLeast(AccessLevel.SHIZUKU))
            CapabilityRow("应用私有数据、系统分区", level == AccessLevel.ROOT)
        }
    }
}

@Composable
private fun CapabilityRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = if (granted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (granted) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
