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
 * 第一档是应用内置的路径改写通道（见 RestrictedPath），默认就能用；
 * 下面列的两档是可选的增强：
 * 1. Shizuku：免 Root，用 ADB 身份执行命令；
 * 2. Root：直接以 uid=0 执行。
 */
@Composable
fun ShizukuHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("读取 Android/data 的三种方式") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Android 11 起，系统会拦截普通应用对 Android/data 与 Android/obb 的访问。" +
                        "「所有文件访问」能让其中的文件可见可读，但绕不开目录本身的拦截。",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Spacer(Modifier.height(14.dp))
                Text("① 内置直读（默认可用，零配置）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "本应用在访问这两个目录时会改写路径，绕过系统的字符串拦截，" +
                        "不需要 Root、Shizuku 或任何授权即可进入并浏览目录结构。" +
                        "在首页选择「应用数据（Android/data）」或「应用外部数据（Android/obb）」即可。\n\n" +
                        "系统还会按 uid 过滤读目录结果：没有「所有文件访问」权限时，" +
                        "其他应用的文件不会显示，因此看不到大小；开启该权限后文件与大小都正常。" +
                        "打开或删除其他应用的文件同样需要该权限。",
                    style = MaterialTheme.typography.bodySmall,
                )

                Spacer(Modifier.height(14.dp))
                Text("② Shizuku（可选，无需 Root）", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1. 从应用商店或 shizuku.rikka.app 安装 Shizuku\n" +
                        "2. 按 Shizuku 提示通过「无线调试」启动它\n" +
                        "3. 回到本应用，点击「通过 Shizuku 授权」并允许\n\n" +
                        "之后 Android/data、Android/obb 即可正常扫描。",
                    style = MaterialTheme.typography.bodySmall,
                )

                Spacer(Modifier.height(14.dp))
                Text("③ Root（可选）", style = MaterialTheme.typography.titleSmall)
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
