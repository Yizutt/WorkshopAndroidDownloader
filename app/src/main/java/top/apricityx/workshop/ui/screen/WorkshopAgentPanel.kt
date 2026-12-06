package top.apricityx.workshop.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.apricityx.workshop.GameWorkshopUiState
import top.apricityx.workshop.ui.component.WorkshopButton
import top.apricityx.workshop.ui.component.WorkshopOutlinedButton
import top.apricityx.workshop.ui.component.WorkshopOutlinedTextField
import top.apricityx.workshop.ui.component.WorkshopPanelCard

@Composable
fun WorkshopAgentPanel(
    state: GameWorkshopUiState,
    onQueryChange: (String) -> Unit,
    onRun: () -> Unit,
    onOpenPick: (ULong) -> Unit,
    onDismiss: () -> Unit,
) {
    WorkshopPanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Agent 智能筛选", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                WorkshopOutlinedButton(onClick = onDismiss) { Text("关闭") }
            }
            Text("描述你的需求，Agent 会从当前工坊列表挑出最相关的（最多30个，按相关度排序）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            WorkshopOutlinedTextField(
                value = state.agentQuery,
                onValueChange = onQueryChange,
                label = { Text("例如：缺氧里提升 AI 效果的模组") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
            )
            WorkshopButton(onClick = onRun, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.agentRunning) "筛选…" else "筛选")
            }
            state.agentMessage?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (state.agentRecommendation.isNotBlank()) {
                Text("推荐：" + state.agentRecommendation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.agentPicks.forEach { pick ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenPick(pick.publishedFileId) }
                        .padding(vertical = 6.dp),
                ) {
                    Text(pick.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (pick.reason.isNotBlank()) {
                        Text(pick.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
