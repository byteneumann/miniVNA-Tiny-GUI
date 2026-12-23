package com.minivna.tiny.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.protocol.TinyProtocol
import com.minivna.tiny.storage.DEFAULT_GEN_PRESETS
import com.minivna.tiny.storage.findHamBandPreset
import com.minivna.tiny.ui.components.VnaSectionCard
import com.minivna.tiny.ui.components.rememberSelectAllTextFieldState
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.VnaUiState
import java.util.Locale
import kotlin.math.abs

internal val GEN_MINUS_STEPS = listOf(
    "-10M" to -10_000_000L,
    "-1M" to -1_000_000L,
    "-100k" to -100_000L,
    "-10k" to -10_000L,
    "-1k" to -1_000L,
)

internal val GEN_PLUS_STEPS = listOf(
    "+10M" to 10_000_000L,
    "+1M" to 1_000_000L,
    "+100k" to 100_000L,
    "+10k" to 10_000L,
    "+1k" to 1_000L,
)

internal val GEN_NUDGE_ROWS = listOf(GEN_PLUS_STEPS, GEN_MINUS_STEPS)

private fun formatPresetMhz(freqMhz: Double): String =
    String.format(Locale.US, "%.3f", freqMhz).trimEnd('0').trimEnd('.')

@Composable
fun GeneratorScreen(
    state: VnaUiState,
    isLandscape: Boolean,
    onFreqTextChange: (String) -> Unit,
    onTuneOn: () -> Unit,
    onStopOff: () -> Unit,
    onNudge: (Long) -> Unit,
    onSelectPreset: (Double) -> Unit,
    onAddPreset: () -> Unit,
    onRemovePreset: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val currentMhz = state.genFreqMhz.toDoubleOrNull()
    val typedHz = currentMhz?.let { TinyProtocol.clampFrequencyHz(it * 1e6) }
    val pendingRetune = state.genActive && typedHz != null && typedHz != state.genActiveFreqHz
    val canOperateRf = !state.isScanning && state.continuousMode == null && !state.isMultiBandRunning

    val mainCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(
            title = "CW Signal Generator (TX)",
            headerTrailing = {
                Text(
                    text = "1–3000 MHz",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                )
            },
            modifier = mod,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val freqBinding = rememberSelectAllTextFieldState(
                    value = state.genFreqMhz,
                    onValueChange = onFreqTextChange,
                    selectAllOnFocus = true,
                )
                OutlinedTextField(
                    value = freqBinding.textFieldValue,
                    onValueChange = freqBinding.onTextFieldValueChange,
                    label = { Text("Frequency (MHz)", fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.genActive) colors.secondaryAccent else colors.primaryAccent,
                    ),
                    suffix = {
                        Text(
                            text = "MHz",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = colors.textMuted,
                        )
                    },
                    trailingIcon = if (pendingRetune) {
                        {
                            TextButton(
                                onClick = onTuneOn,
                                enabled = canOperateRf,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "Set",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primaryAccent,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (state.genActive) onTuneOn()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { freqBinding.onFocusChanged(it.isFocused) },
                )

                Button(
                    onClick = if (state.genActive) onStopOff else onTuneOn,
                    enabled = canOperateRf,
                    shape = RoundedCornerShape(10.dp),
                    colors = if (state.genActive) {
                        ButtonDefaults.buttonColors(
                            containerColor = colors.actionPositive,
                            contentColor = colors.onActionPositive,
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = colors.badgeErr.bg,
                            contentColor = colors.badgeErr.fg,
                        )
                    },
                    border = if (state.genActive) {
                        null
                    } else {
                        BorderStroke(1.5.dp, colors.badgeErr.border)
                    },
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .width(96.dp)
                        .height(56.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (state.genActive) "RF ON" else "RF OFF",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // 2 aligned 5-button nudge rows (+1k directly above -1k)
            GEN_NUDGE_ROWS.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    rowItems.forEach { (label, deltaHz) ->
                        OutlinedButton(
                            onClick = { onNudge(deltaHz) },
                            shape = VnaButtonShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp),
                            contentPadding = PaddingValues(horizontal = 1.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    val presetsCard: @Composable (Modifier) -> Unit = { mod ->
        VnaSectionCard(
            title = "Ham Bands & Presets",
            headerTrailing = {
                OutlinedButton(
                    onClick = onAddPreset,
                    shape = VnaButtonShape,
                    modifier = Modifier.height(30.dp),
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("+ Save Current", fontSize = 12.sp, maxLines = 1)
                }
            },
            modifier = mod,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.genPresetsMhz.forEach { fMhz ->
                        val band = findHamBandPreset(fMhz)
                        val isSelected = currentMhz != null && abs(currentMhz - fMhz) < 1e-6
                        val freqText = formatPresetMhz(fMhz)
                        Surface(
                            color = if (isSelected) colors.primaryAccent.copy(alpha = 0.14f) else colors.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.4.dp else 1.dp,
                                color = if (isSelected) colors.primaryAccent else colors.surfaceBorder,
                            ),
                        ) {
                            if (band != null) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clickable { onSelectPreset(fMhz) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = band.bandLabel,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) colors.primaryAccent else colors.textPrimary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = freqText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        color = colors.textMuted,
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "$freqText MHz",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) colors.primaryAccent else colors.textPrimary,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clickable { onSelectPreset(fMhz) }
                                            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { onRemovePreset(fMhz) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove $freqText MHz preset",
                                            tint = colors.errorRed,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presetsCard(Modifier.weight(0.95f).fillMaxHeight())
            mainCard(Modifier.weight(1.05f).fillMaxHeight())
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            mainCard(Modifier)
            presetsCard(Modifier)
            Spacer(Modifier.weight(1f))
        }
    }
}

@Preview(name = "CW Generator Portrait (RF OFF)", device = Devices.PHONE, showSystemUi = true)
@Composable
private fun GeneratorPortraitPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            GeneratorScreen(
                state = VnaUiState(
                    genFreqMhz = "145.500",
                    genActive = false,
                    genPresetsMhz = (DEFAULT_GEN_PRESETS + 144.3).sorted(),
                ),
                isLandscape = false,
                onFreqTextChange = {},
                onTuneOn = {},
                onStopOff = {},
                onNudge = {},
                onSelectPreset = {},
                onAddPreset = {},
                onRemovePreset = {},
            )
        }
    }
}

@Preview(name = "CW Generator Landscape (RF ON)", device = "spec:width=800dp,height=380dp,dpi=320")
@Composable
private fun GeneratorLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.background) {
            GeneratorScreen(
                state = VnaUiState(
                    genFreqMhz = "145.500",
                    genActive = true,
                    genActiveFreqHz = 145_500_000L,
                    genPresetsMhz = (DEFAULT_GEN_PRESETS + 144.3).sorted(),
                ),
                isLandscape = true,
                onFreqTextChange = {},
                onTuneOn = {},
                onStopOff = {},
                onNudge = {},
                onSelectPreset = {},
                onAddPreset = {},
                onRemovePreset = {},
            )
        }
    }
}
