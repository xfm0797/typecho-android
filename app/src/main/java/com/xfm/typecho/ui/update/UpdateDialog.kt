package com.xfm.typecho.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xfm.typecho.BuildConfig
import com.xfm.typecho.util.Formats

@Composable
fun UpdateDialog(vm: UpdateViewModel, onOpenInstallSettings: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val info = state.info ?: return

    AlertDialog(
        onDismissRequest = { if (!state.downloading) vm.dismiss() },
        title = { Text("发现新版本 ${info.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "当前 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}） → " +
                        "${info.versionName}（${info.versionCode}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (info.releaseNotes.isNotBlank()) {
                    Text(
                        text = Formats.plainSummary(info.releaseNotes, maxLength = 240),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "安装包 ${Formats.formatBytes(info.apkSize)} · 下载后校验 SHA-256",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                if (state.downloading) {
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "正在下载 ${state.progress}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.errorMessage?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (state.needInstallPermission) {
                    Text(
                        text = "需允许本应用安装未知应用后才能继续，请前往系统设置开启。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            when {
                state.needInstallPermission -> TextButton(onClick = onOpenInstallSettings) {
                    Text("前往授权")
                }
                state.downloading -> TextButton(enabled = false, onClick = {}) {
                    Text("下载中 ${state.progress}%")
                }
                state.errorMessage != null -> TextButton(onClick = { vm.download() }) {
                    Text("重试下载")
                }
                else -> TextButton(onClick = { vm.download() }) {
                    Text("立即更新")
                }
            }
        },
        dismissButton = {
            if (state.needInstallPermission) {
                TextButton(onClick = { vm.installDownloaded() }) { Text("已授权，安装") }
            } else if (!state.downloading) {
                TextButton(onClick = { vm.skipThisVersion() }) { Text("稍后") }
            }
        }
    )
}
