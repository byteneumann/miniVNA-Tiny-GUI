package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.client.RawRxMode
import com.minivna.tiny.transport.WireLogDir
import com.minivna.tiny.ui.components.CompactNumericField
import com.minivna.tiny.ui.components.PresetDropdownButton
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.VnaUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val QUICK_RAW_PRESETS = listOf(
    "FW" to "fw",
    "Supply" to "supply",
    "Temp" to "temp",
    "S11 1pt" to "s11_1",
    "S21 1pt" to "s21_1",
    "Stop" to "gen_stop",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleScreen(
    state: VnaUiState,
    onQuickPreset: (String) -> Unit,
    onUpdateCmd: (lines: String?, rxMode: RawRxMode?, rxBytes: String?) -> Unit,
    onSendRaw: () -> Unit,
    onTogglePauseLog: () -> Unit,
    onClearLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VnaSectionCard(title = "Raw Command (Allow-Listed)") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QUICK_RAW_PRESETS.forEach { (label, key) ->
                    OutlinedButton(
                        onClick = { onQuickPreset(key) },
                        shape = VnaButtonShape,
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(label, fontSize = 11.5.sp)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.rawCmdLines,
                    onValueChange = { onUpdateCmd(it, null, null) },
                    label = { Text("Cmd lines (\\r)", fontSize = 12.sp) },
                    minLines = 1,
                    maxLines = 3,
                    textStyle = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PresetDropdownButton(
                        label = if (state.rawRxMode == RawRxMode.LINE) "RX: Line" else "RX: Bin",
                        options = listOf(
                            "ASCII Line (\\n)" to RawRxMode.LINE,
                            "Binary (bytes)" to RawRxMode.BINARY,
                        ),
                        onSelect = { onUpdateCmd(null, it, null) },
                    )
                    if (state.rawRxMode == RawRxMode.BINARY) {
                        CompactNumericField(
                            label = "Bytes",
                            value = state.rawRxBytes,
                            onValueChange = { onUpdateCmd(null, null, it) },
                            decimal = false,
                        )
                    }
                    Button(
                        onClick = onSendRaw,
                        enabled = !state.isScanning,
                        shape = VnaButtonShape,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text("Send", fontSize = 12.5.sp)
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.background,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, colors.surfaceBorder),
            ) {
                Text(
                    text = state.rawCmdOutput,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(6.dp),
                )
            }
        }

        VnaSectionCard(
            title = "Live Wire Log",
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.wireLogPaused,
                        onCheckedChange = { onTogglePauseLog() },
                    )
                    Text("Pause", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    onClick = onClearLog,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(32.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Clear", fontSize = 12.5.sp)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(colors.background, RoundedCornerShape(6.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (state.wireLog.isEmpty()) {
                    item {
                        Text(
                            text = "No TX/RX frames yet.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted,
                        )
                    }
                } else {
                    val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
                    items(state.wireLog) { entry ->
                        val dirColor = when (entry.dir) {
                            WireLogDir.TX -> colors.primaryAccent
                            WireLogDir.RX -> colors.secondaryAccent
                            WireLogDir.SYS -> colors.tertiaryAccent
                            WireLogDir.ERR -> colors.errorRed
                        }
                        val ts = fmt.format(Date(entry.timestampMs))
                        val hexPart = if (entry.hex.isNotEmpty()) " [${entry.hex}]" else ""
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "$ts ",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = colors.textMuted,
                            )
                            Text(
                                text = "${entry.dir.name} ",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = dirColor,
                            )
                            Text(
                                text = "(${entry.bytes}B) ${entry.text}$hexPart",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}
