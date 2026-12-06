package top.apricityx.workshop.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.apricityx.workshop.GameWorkshopUiState
import top.apricityx.workshop.ui.component.WorkshopOutlinedButton
import top.apricityx.workshop.ui.component.WorkshopPanelCard

/** 游戏信息/Depot 面板：buildid/DLC/各 depot（大小/os/gid/dlc/加密），可按 OS 过滤、逐 depot 下载。 */
@Composable
fun WorkshopDepotPanel(
    state: GameWorkshopUiState,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
    onDownload: (UInt, ULong) -> Unit,
    onOsFilterChange: (String) -> Unit,
) {
    WorkshopPanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("游戏信息 / Depot", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                WorkshopOutlinedButton(onClick = onDismiss) { Text("关闭") }
            }
            val info = state.depotInfo
            Text(
                text = "buildid=${info?.buildId?.ifBlank { "-" } ?: "-"}  DLC=${info?.dlcAppIds?.size ?: 0}  depot=${info?.depots?.size ?: 0}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.depotMessage?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OS_FILTERS.forEach { (key, label) ->
                    WorkshopOutlinedButton(onClick = { onOsFilterChange(key) }) {
                        Text(if (state.depotOsFilter == key) "• $label" else label)
                    }
                }
            }

            WorkshopOutlinedButton(onClick = onReload) { Text(if (state.depotLoading) "加载中…" else "重新加载") }

            val filter = state.depotOsFilter
            val visibleDepots = info?.depots?.filter { d ->
                filter == "all" || d.osList.isEmpty() || d.osList.any { it.equals(filter, ignoreCase = true) }
            }.orEmpty()
            visibleDepots.forEach { d ->
                val os = if (d.osList.isEmpty()) "all" else d.osList.joinToString("/")
                val zhName = d.dlcAppId?.let { state.depotNames[it] }
                val title = zhName ?: d.dlcAppId?.let { "DLC $it" } ?: "Depot #${d.depotId}"
                val manifest = d.manifestId
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (manifest != null && manifest > 0uL) {
                            WorkshopOutlinedButton(onClick = { onDownload(d.depotId, manifest) }) { Text("下载") }
                        }
                    }
                    Text(
                        text = "#${d.depotId} · 版本 v${d.manifestId?.toString() ?: "-"} · ${fmtSize(d.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "os=$os" + (if (d.encrypted) " · 加密" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val OS_FILTERS = listOf(
    "all" to "全部",
    "windows" to "Windows",
    "linux" to "Linux",
    "macos" to "macOS",
)

private fun fmtSize(bytes: Long): String = when {
    bytes <= 0 -> "-"
    bytes < 1024 -> "$bytes B"
    bytes < 1048576 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1073741824 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}
