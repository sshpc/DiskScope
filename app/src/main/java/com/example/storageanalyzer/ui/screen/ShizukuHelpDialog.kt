package com.example.storageanalyzer.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 「如何读取 Android/data」说明。
 *
 * Android 11+ 起，Android/data 与 Android/obb 被系统从普通文件 API 中屏蔽
 * （MANAGE_EXTERNAL_STORAGE 也不覆盖）。业界通行做法有两条：
 * 1. Shizuku：免 Root，用 ADB 身份执行命令；
 * 2. Root：直接以 uid=0 执行。
 */
@Composable
fun ShizukuHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("读取 Android/data 的两种方式") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Android 11 起，系统禁止普通应用直接读取 Android/data 与 Android/obb，" +
                        "「所有文件访问权限」也不包含它们。可用以下任一方式获取完整视图：",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Spacer(Modifier.height(14.dp))
                Text("① Shizuku（推荐，无需 Root）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1. 从应用商店或 shizuku.rikka.app 安装 Shizuku\n" +
                        "2. 按 Shizuku 提示通过「无线调试」启动它\n" +
                        "3. 回到本应用，点击「通过 Shizuku 授权」并允许\n\n" +
                        "之后 Android/data、Android/obb 即可正常扫描。",
                    style = MaterialTheme.typography.bodySmall,
                )

                Spacer(Modifier.height(14.dp))
                Text("② Root", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "设备已 Root 并授予本应用超级用户权限时，可扫描整个 /data 与系统分区，" +
                        "获得与 WizTree 最接近的完整统计。",
                    style = MaterialTheme.typography.bodySmall,
                )

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "提示：授权后无需重装，回到首页会自动重新检测权限。",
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
