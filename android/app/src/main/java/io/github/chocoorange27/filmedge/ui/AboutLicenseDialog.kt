package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors

/** The four documents the about dialog can show, keyed as the view model loads them. */
private val LICENSE_TABS = listOf(
    "LICENSE" to "GPL-3.0",
    "NOTICE.md" to "致谢",
    "fonts/spektra/LICENSE" to "Nimbus 许可",
    "fonts/spektra/COPYING" to "COPYING",
)

/**
 * The about and open-source licence dialog. It asks the view model for the
 * texts the first time it opens, and shows them in a monospaced scroll pane.
 */
@Composable
fun AboutLicenseDialog(state: StudioUiState, viewModel: StudioViewModel, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(LICENSE_TABS.first().first) }

    LaunchedEffect(Unit) {
        if (state.licenseTexts.isEmpty()) viewModel.loadLicenseTexts()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .clip(StudioWidgets.PanelShape)
                .background(FilmEdgeColors.Panel)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Film Edge Android", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "版本 0.4.0-android · GPL-3.0-or-later",
                        style = MaterialTheme.typography.labelSmall,
                        color = FilmEdgeColors.Muted,
                    )
                }
                IconAction(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(10.dp))

            Text(
                "基于 Film Edge 与上游 SpektraLab 的片边几何与着色器，字体使用 URW Nimbus。" +
                    "本应用不含任何网络访问，全部渲染在本机完成。",
                style = MaterialTheme.typography.bodySmall,
                color = FilmEdgeColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                LICENSE_TABS.forEach { (key, label) ->
                    StudioChip(
                        label = label,
                        selected = tab == key,
                        onClick = { tab = key },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            val text = state.licenseTexts[tab]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 360.dp)
                    .clip(StudioWidgets.ControlShape)
                    .background(FilmEdgeColors.InputBg)
                    .padding(10.dp),
            ) {
                if (text.isNullOrBlank()) {
                    Text(
                        if (state.licenseTexts.isEmpty()) "正在读取许可文本…" else "未找到该文档",
                        style = MaterialTheme.typography.bodySmall,
                        color = FilmEdgeColors.Muted,
                    )
                } else {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = FilmEdgeColors.TextSecondary,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            StudioButton(
                text = "关闭",
                onClick = onDismiss,
                kind = StudioButtonKind.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
