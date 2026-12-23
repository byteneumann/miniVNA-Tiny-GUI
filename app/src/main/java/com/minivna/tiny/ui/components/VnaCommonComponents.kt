package com.minivna.tiny.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.delay
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.StorageSettings
import com.minivna.tiny.ui.theme.VnaBadgeShape
import com.minivna.tiny.ui.theme.VnaButtonShape
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.PlotViewMode
import com.minivna.tiny.viewmodel.VnaBandPresets
import io.github.byteneumann.minivnatinygui.R

enum class BadgeTone {
    OK,
    WARN,
    OFF,
    ERR,
}

@Composable
fun VnaAppIcon(
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius)),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = 1.45f, scaleY = 1.45f),
        )
    }
}

@Composable
internal fun CompactIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    onClick: () -> Unit,
) {
    val bg = if (enabled) containerColor else containerColor.copy(alpha = 0.35f)
    val fg = if (enabled) contentColor else contentColor.copy(alpha = 0.5f)
    Surface(
        color = bg,
        shape = RoundedCornerShape(7.dp),
        border = borderColor?.let { BorderStroke(1.2.dp, if (enabled) it else it.copy(alpha = 0.35f)) },
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(enabled = enabled) { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun StatusBadge(
    text: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    val palette = when (tone) {
        BadgeTone.OK -> colors.badgeOk
        BadgeTone.WARN -> colors.badgeWarn
        BadgeTone.ERR -> colors.badgeErr
        BadgeTone.OFF -> colors.badgeOff
    }
    Surface(
        modifier = modifier,
        color = palette.bg,
        shape = VnaBadgeShape,
        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.7f)),
    ) {
        Text(
            text = text,
            color = palette.fg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun VnaSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (title != null || headerTrailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    headerTrailing?.invoke()
                }
            }
            content()
        }
    }
}

internal data class SelectAllFieldState(
    val text: String,
    val selectionStart: Int = text.length,
    val selectionEnd: Int = text.length,
    val pendingSelectAll: Boolean = false,
)

internal fun onSelectAllFocusChanged(
    current: SelectAllFieldState,
    isFocused: Boolean,
    selectAllOnFocus: Boolean,
): SelectAllFieldState {
    return if (isFocused && selectAllOnFocus) {
        current.copy(
            selectionStart = 0,
            selectionEnd = current.text.length,
            pendingSelectAll = true,
        )
    } else {
        current.copy(pendingSelectAll = false)
    }
}

internal fun onSelectAllValueChange(
    current: SelectAllFieldState,
    newText: String,
    newSelectionStart: Int,
    newSelectionEnd: Int,
): SelectAllFieldState {
    if (current.pendingSelectAll && newText == current.text) {
        return current.copy(
            selectionStart = 0,
            selectionEnd = newText.length,
            pendingSelectAll = false,
        )
    }
    return SelectAllFieldState(
        text = newText,
        selectionStart = newSelectionStart.coerceIn(0, newText.length),
        selectionEnd = newSelectionEnd.coerceIn(0, newText.length),
        pendingSelectAll = false,
    )
}

internal fun syncExternalText(
    current: SelectAllFieldState,
    externalText: String,
): SelectAllFieldState {
    if (current.text == externalText) return current
    return SelectAllFieldState(
        text = externalText,
        selectionStart = externalText.length,
        selectionEnd = externalText.length,
        pendingSelectAll = false,
    )
}

internal class SelectAllTextFieldBinding(
    val textFieldValue: TextFieldValue,
    val onTextFieldValueChange: (TextFieldValue) -> Unit,
    val onFocusChanged: (Boolean) -> Unit,
    val isFocused: Boolean,
)

@Composable
internal fun rememberSelectAllTextFieldState(
    value: String,
    onValueChange: (String) -> Unit,
    selectAllOnFocus: Boolean = true,
): SelectAllTextFieldBinding {
    var fieldState by remember {
        mutableStateOf(
            SelectAllFieldState(
                text = value,
                selectionStart = value.length,
                selectionEnd = value.length,
                pendingSelectAll = false,
            ),
        )
    }
    var focused by remember { mutableStateOf(false) }
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    val effective = syncExternalText(fieldState, value)
    val latestEffective by rememberUpdatedState(effective)
    SideEffect {
        if (effective != fieldState) {
            fieldState = effective
        }
    }

    LaunchedEffect(focused, selectAllOnFocus) {
        if (focused && selectAllOnFocus) {
            delay(180L)
            if (fieldState.pendingSelectAll) {
                fieldState = fieldState.copy(pendingSelectAll = false)
            }
        }
    }

    return SelectAllTextFieldBinding(
        textFieldValue = TextFieldValue(
            text = effective.text,
            selection = TextRange(effective.selectionStart, effective.selectionEnd),
        ),
        onTextFieldValueChange = { incoming ->
            val current = latestEffective
            val next = onSelectAllValueChange(
                current = current,
                newText = incoming.text,
                newSelectionStart = incoming.selection.start,
                newSelectionEnd = incoming.selection.end,
            )
            val textChanged = next.text != current.text
            fieldState = next
            if (textChanged) {
                latestOnValueChange(next.text)
            }
        },
        onFocusChanged = { isNowFocused ->
            if (isNowFocused != focused) {
                focused = isNowFocused
                fieldState = onSelectAllFocusChanged(latestEffective, isNowFocused, selectAllOnFocus)
            }
        },
        isFocused = focused,
    )
}

@Composable
fun CompactNumericField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    decimal: Boolean = true,
    selectAllOnFocus: Boolean = true,
) {
    val colors = VnaTheme.colors
    val binding = rememberSelectAllTextFieldState(
        value = value,
        onValueChange = onValueChange,
        selectAllOnFocus = selectAllOnFocus,
    )

    Column(
        modifier = modifier.widthIn(min = 56.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (binding.isFocused) colors.primaryAccent else colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            color = colors.background,
            shape = RoundedCornerShape(7.dp),
            border = BorderStroke(
                width = if (binding.isFocused) 1.5.dp else 1.dp,
                color = if (binding.isFocused) colors.primaryAccent else colors.surfaceBorder,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp),
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp),
            ) {
                BasicTextField(
                    value = binding.textFieldValue,
                    onValueChange = binding.onTextFieldValueChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
                    ),
                    cursorBrush = SolidColor(colors.primaryAccent),
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { binding.onFocusChanged(it.isFocused) },
                )
            }
        }
    }
}

@Composable
fun CompactCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun CollapsibleExpertSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 34.dp)
                    .clickable { onToggle() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = colors.primaryAccent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!summary.isNullOrBlank() && !expanded) {
                    Text(
                        text = summary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (expanded) {
                HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.6f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun VnaConfigDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String = "Apply",
    onConfirm: () -> Unit,
    dismissLabel: String = "Cancel",
    onDismissAction: (() -> Unit)? = null,
    dismissActionEnabled: Boolean = true,
    isDestructiveConfirm: Boolean = false,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        VnaConfigDialogSurface(
            title = title,
            onDismiss = onDismiss,
            confirmLabel = confirmLabel,
            onConfirm = onConfirm,
            dismissLabel = dismissLabel,
            onDismissAction = onDismissAction,
            dismissActionEnabled = dismissActionEnabled,
            isDestructiveConfirm = isDestructiveConfirm,
            secondaryLabel = secondaryLabel,
            onSecondaryAction = onSecondaryAction,
            content = content,
        )
    }
}

@Composable
fun VnaConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel",
    isDestructiveConfirm: Boolean = false,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    VnaConfigDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = confirmLabel,
        onConfirm = onConfirm,
        dismissLabel = dismissLabel,
        isDestructiveConfirm = isDestructiveConfirm,
        secondaryLabel = secondaryLabel,
        onSecondaryAction = onSecondaryAction,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = VnaTheme.colors.textMuted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VnaConfigDialogSurface(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String = "Apply",
    onConfirm: () -> Unit,
    dismissLabel: String = "Cancel",
    onDismissAction: (() -> Unit)? = null,
    dismissActionEnabled: Boolean = true,
    isDestructiveConfirm: Boolean = false,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = VnaTheme.colors
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val widthDp = with(density) { windowSize.width.toDp() }
    val heightDp = with(density) { windowSize.height.toDp() }
    val isLandscape = widthDp > heightDp
    val maxDialogWidth = if (isLandscape) 520.dp else 400.dp
    val maxDialogHeight = heightDp * 0.90f

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .widthIn(max = maxDialogWidth)
            .fillMaxWidth()
            .heightIn(max = maxDialogHeight),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
            HorizontalDivider(color = colors.surfaceBorder.copy(alpha = 0.6f))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (dismissLabel.isNotEmpty()) {
                    TextButton(
                        onClick = { onDismissAction?.invoke() ?: onDismiss() },
                        enabled = dismissActionEnabled,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(dismissLabel, fontSize = 12.5.sp)
                    }
                }
                if (secondaryLabel != null && onSecondaryAction != null) {
                    OutlinedButton(
                        shape = VnaButtonShape,
                        onClick = onSecondaryAction,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Text(secondaryLabel, fontSize = 12.5.sp, maxLines = 1)
                    }
                }
                Button(
                    shape = VnaButtonShape,
                    onClick = onConfirm,
                    colors = if (isDestructiveConfirm) {
                        ButtonDefaults.buttonColors(
                            containerColor = colors.errorRed,
                            contentColor = colors.onErrorRed,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                ) {
                    Text(confirmLabel, fontSize = 12.5.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun <T> PresetDropdownButton(
    label: String,
    options: List<Pair<String, T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    selectedValue: T? = null,
    fillButtonWidth: Boolean = false,
) {
    val colors = VnaTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            shape = VnaButtonShape,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            modifier = if (fillButtonWidth) {
                Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            } else {
                Modifier.height(34.dp)
            },
        ) {
            Text(
                text = label,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { (text, value) ->
                val isSelected = selectedValue != null && value == selectedValue
                DropdownMenuItem(
                    text = {
                        Text(
                            text = text,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) colors.primaryAccent else colors.textPrimary,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = colors.primaryAccent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
fun SweepConfigDialog(
    title: String,
    startMhz: String,
    stopMhz: String,
    steps: String,
    overscans: String,
    isCalibration: Boolean = false,
    onDismiss: () -> Unit,
    onApply: (startMhz: String, stopMhz: String, steps: String, overscans: String) -> Unit,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
    expertContent: (@Composable ColumnScope.() -> Unit)? = null,
    expertSummaryHint: String? = null,
    initialExpertExpanded: Boolean = false,
) {
    var editStart by remember(startMhz) { mutableStateOf(startMhz) }
    var editStop by remember(stopMhz) { mutableStateOf(stopMhz) }
    var editSteps by remember(steps) { mutableStateOf(steps) }
    var editOverscans by remember(overscans) { mutableStateOf(overscans) }
    var expertExpanded by remember(initialExpertExpanded) { mutableStateOf(initialExpertExpanded) }

    val expertSummary = buildList {
        add("×${editOverscans.ifBlank { "1" }} avg")
        if (!expertSummaryHint.isNullOrBlank()) add(expertSummaryHint)
    }.joinToString(" · ")

    VnaConfigDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = "Apply",
        onConfirm = {
            onApply(editStart, editStop, editSteps, editOverscans)
            onDismiss()
        },
    ) {
        SweepConfigDialogBody(
            editStart = editStart,
            onStartChange = { editStart = it },
            editStop = editStop,
            onStopChange = { editStop = it },
            editSteps = editSteps,
            onStepsChange = { editSteps = it },
            editOverscans = editOverscans,
            onOverscansChange = { editOverscans = it },
            isCalibration = isCalibration,
            expertExpanded = expertExpanded,
            onToggleExpert = { expertExpanded = !expertExpanded },
            expertSummary = expertSummary,
            extraContent = extraContent,
            expertContent = expertContent,
        )
    }
}

@Composable
private fun ColumnScope.SweepConfigDialogBody(
    editStart: String,
    onStartChange: (String) -> Unit,
    editStop: String,
    onStopChange: (String) -> Unit,
    editSteps: String,
    onStepsChange: (String) -> Unit,
    editOverscans: String,
    onOverscansChange: (String) -> Unit,
    isCalibration: Boolean,
    expertExpanded: Boolean,
    onToggleExpert: () -> Unit,
    expertSummary: String,
    extraContent: (@Composable ColumnScope.() -> Unit)?,
    expertContent: (@Composable ColumnScope.() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        VnaBandPresets.STANDARD_BANDS.forEach { preset ->
            OutlinedButton(
                onClick = {
                    onStartChange(preset.startMhz)
                    onStopChange(preset.stopMhz)
                    onStepsChange(if (isCalibration) preset.calSteps else preset.sweepSteps)
                },
                shape = VnaButtonShape,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp),
            ) {
                Text(preset.shortLabel, fontSize = 12.sp, maxLines = 1)
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CompactNumericField(
            label = "Start (MHz)",
            value = editStart,
            onValueChange = onStartChange,
            modifier = Modifier.weight(1f),
        )
        CompactNumericField(
            label = "Stop (MHz)",
            value = editStop,
            onValueChange = onStopChange,
            modifier = Modifier.weight(1f),
        )
    }

    CompactNumericField(
        label = "Steps (pts)",
        value = editSteps,
        onValueChange = onStepsChange,
        decimal = false,
        modifier = Modifier.fillMaxWidth(),
    )

    extraContent?.invoke(this)

    CollapsibleExpertSection(
        title = "Expert settings",
        summary = expertSummary,
        expanded = expertExpanded,
        onToggle = onToggleExpert,
    ) {
        CompactNumericField(
            label = "Overscans (1–16)",
            value = editOverscans,
            onValueChange = onOverscansChange,
            decimal = false,
            modifier = Modifier.fillMaxWidth(),
        )
        expertContent?.invoke(this)
    }
}

@Composable
fun ViewModeToggle(
    selectedMode: PlotViewMode,
    onSelectMode: (PlotViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier,
        color = colors.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlotViewMode.entries.forEach { mode ->
                val selected = mode == selectedMode
                Surface(
                    color = if (selected) colors.primaryAccent else Color.Transparent,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onSelectMode(mode) },
                ) {
                    Text(
                        text = mode.label,
                        color = if (selected) colors.onPrimaryAccent else colors.textMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

data class MarkerMetricSegment(
    val text: String,
    val color: Color? = null,
)

data class MarkerDisplayEntry(
    val id: Int,
    val color: Color,
    val summaryText: String,
    val segments: List<MarkerMetricSegment> = emptyList(),
    val isTrackingMinSwr: Boolean = false,
)

@Composable
fun MultiMarkerBar(
    markers: List<MarkerDisplayEntry>,
    activeMarkerId: Int,
    onSelectMarker: (Int) -> Unit,
    onAddMarker: (() -> Unit)?,
    onRemoveMarker: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
    deltaText: String? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
    extraActionEnabled: Boolean = true,
    extraActionActive: Boolean = false,
    statusBadgeText: String? = null,
    statusBadgeTone: BadgeTone = BadgeTone.OFF,
) {
    val colors = VnaTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.surfaceBorder),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isCompactWidth = maxWidth < 560.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Controls row: scrollable marker chips/actions on left, non-compressible badge on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        markers.forEach { entry ->
                            val isActive = entry.id == activeMarkerId
                            Surface(
                                color = if (isActive) entry.color.copy(alpha = 0.24f) else colors.surfaceVariant,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(
                                    width = if (isActive) 1.6.dp else 1.dp,
                                    color = if (isActive) entry.color else colors.surfaceBorder,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onSelectMarker(entry.id) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(entry.color),
                                    )
                                    Text(
                                        text = if (entry.isTrackingMinSwr) "M${entry.id}↓" else "M${entry.id}",
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        if (markers.size < 4 && onAddMarker != null) {
                            Surface(
                                color = colors.surfaceVariant,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, colors.surfaceBorder),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onAddMarker() },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Add Marker",
                                        tint = colors.primaryAccent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    if (!isCompactWidth) {
                                        Text(
                                            text = "M",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primaryAccent,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        if (markers.size > 1 && onRemoveMarker != null) {
                            Surface(
                                color = colors.surfaceVariant,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, colors.surfaceBorder),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onRemoveMarker(activeMarkerId) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = "Remove Active Marker M$activeMarkerId",
                                        tint = colors.errorRed,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    if (!isCompactWidth) {
                                        Text(
                                            text = "M",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.errorRed,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        if (extraActionLabel != null && onExtraAction != null) {
                            val pillBg = when {
                                !extraActionEnabled -> colors.surfaceVariant.copy(alpha = 0.4f)
                                extraActionActive -> colors.primaryAccent
                                else -> colors.surfaceVariant
                            }
                            val pillBorder = when {
                                extraActionActive && extraActionEnabled -> colors.primaryAccent
                                else -> colors.surfaceBorder
                            }
                            val pillTextColor = when {
                                !extraActionEnabled -> colors.textSubtle
                                extraActionActive -> colors.onPrimaryAccent
                                else -> colors.textPrimary
                            }
                            Surface(
                                color = pillBg,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = extraActionEnabled) { onExtraAction() },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = extraActionLabel,
                                        fontSize = 12.sp,
                                        fontWeight = if (extraActionActive) FontWeight.Bold else FontWeight.SemiBold,
                                        color = pillTextColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (!isCompactWidth && !deltaText.isNullOrBlank()) {
                        Text(
                            text = deltaText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!statusBadgeText.isNullOrBlank()) {
                        StatusBadge(text = statusBadgeText, tone = statusBadgeTone)
                    }
                }

                if (isCompactWidth && !deltaText.isNullOrBlank()) {
                    Text(
                        text = deltaText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                // Readout rows: full-width rows on compact screens so SWR/values stay readable even with 4 markers
                if (isCompactWidth || markers.size <= 2) {
                    val readoutFontSize = if (markers.size <= 2) 13.5.sp else 12.5.sp
                    val rowVertPad = if (markers.size <= 2) 1.dp else 0.5.dp
                    markers.forEach { entry ->
                        val isActive = entry.id == activeMarkerId
                        val renderedSummary = remember(entry.summaryText, entry.segments, colors.textPrimary, readoutFontSize) {
                            if (entry.segments.isNotEmpty()) {
                                buildColoredHalfSpaceText(entry.segments, colors.textPrimary, readoutFontSize)
                            } else {
                                buildHalfSpaceText(entry.summaryText, readoutFontSize)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isActive) entry.color.copy(alpha = 0.09f) else Color.Transparent)
                                .clickable { onSelectMarker(entry.id) }
                                .padding(horizontal = 4.dp, vertical = rowVertPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "M${entry.id}",
                                fontSize = readoutFontSize,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = entry.color,
                            )
                            Text(
                                text = renderedSummary,
                                fontSize = readoutFontSize,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    val rows = markers.chunked(2)
                    val readoutFontSize = 12.5.sp
                    rows.forEach { rowPair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowPair.forEach { entry ->
                                val isActive = entry.id == activeMarkerId
                                val renderedSummary = remember(entry.summaryText, entry.segments, colors.textPrimary, readoutFontSize) {
                                    if (entry.segments.isNotEmpty()) {
                                        buildColoredHalfSpaceText(entry.segments, colors.textPrimary, readoutFontSize)
                                    } else {
                                        buildHalfSpaceText(entry.summaryText, readoutFontSize)
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (isActive) entry.color.copy(alpha = 0.09f) else Color.Transparent)
                                        .clickable { onSelectMarker(entry.id) }
                                        .padding(horizontal = 3.dp, vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "M${entry.id}",
                                        fontSize = readoutFontSize,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = entry.color,
                                    )
                                    Text(
                                        text = renderedSummary,
                                        fontSize = readoutFontSize,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (rowPair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildColoredHalfSpaceText(
    segments: List<MarkerMetricSegment>,
    defaultColor: Color,
    baseFontSize: TextUnit,
): AnnotatedString {
    val halfChar = RfFormatters.HALF_SPACE[0]
    val halfSpanStyle = SpanStyle(fontSize = baseFontSize * 0.5f)
    return buildAnnotatedString {
        segments.forEachIndexed { idx, seg ->
            if (idx > 0) append(' ')
            withStyle(SpanStyle(color = seg.color ?: defaultColor)) {
                for (ch in seg.text) {
                    if (ch == halfChar) {
                        withStyle(halfSpanStyle) { append(' ') }
                    } else {
                        append(ch)
                    }
                }
            }
        }
    }
}

private fun buildHalfSpaceText(
    text: String,
    baseFontSize: TextUnit,
): AnnotatedString {
    if (RfFormatters.HALF_SPACE !in text) return AnnotatedString(text)
    val halfChar = RfFormatters.HALF_SPACE[0]
    val halfSpanStyle = SpanStyle(fontSize = baseFontSize * 0.5f)
    return buildAnnotatedString {
        for (ch in text) {
            if (ch == halfChar) {
                withStyle(halfSpanStyle) { append(' ') }
            } else {
                append(ch)
            }
        }
    }
}

@Composable
fun NavQuickAccessButtons(
    onScreenshot: () -> Unit,
    exportActions: List<Pair<String, () -> Unit>>,
    modifier: Modifier = Modifier,
    onOpenStorageSettings: (() -> Unit)? = null,
    isVertical: Boolean = false,
    onLoadSweepFile: (() -> Unit)? = null,
) {
    val colors = VnaTheme.colors
    var exportMenuOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            color = colors.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, colors.surfaceBorder),
        ) {
            if (isVertical) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 2.dp, horizontal = 4.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onScreenshot() },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Save Screenshot",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(1.dp)
                            .background(colors.surfaceBorder),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { exportMenuOpen = true },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = "Export Menu",
                            tint = colors.secondaryAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(40.dp)
                        .padding(horizontal = 2.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onScreenshot() },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Save Screenshot",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(colors.surfaceBorder),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { exportMenuOpen = true },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = "Export Menu",
                            tint = colors.secondaryAccent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        DropdownMenu(
            expanded = exportMenuOpen,
            onDismissRequest = { exportMenuOpen = false },
        ) {
            DropdownMenuItem(
                text = { Text("Save Screenshot (PNG)") },
                leadingIcon = {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    exportMenuOpen = false
                    onScreenshot()
                },
            )
            exportActions.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        exportMenuOpen = false
                        action()
                    },
                )
            }
            if (onLoadSweepFile != null) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Load S1P / CSV…") },
                    leadingIcon = {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        exportMenuOpen = false
                        onLoadSweepFile()
                    },
                )
            }
            if (onOpenStorageSettings != null) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Storage Folders…") },
                    leadingIcon = {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    onClick = {
                        exportMenuOpen = false
                        onOpenStorageSettings()
                    },
                )
            }
        }
    }
}

@Composable
fun StorageLocationDialog(
    settings: StorageSettings,
    onDismiss: () -> Unit,
    onPickFolder: (StorageMediaType) -> Unit,
    onResetFolder: (StorageMediaType) -> Unit,
    onResetAll: () -> Unit,
) {
    VnaConfigDialog(
        title = "Storage Folders",
        onDismiss = onDismiss,
        confirmLabel = "Done",
        onConfirm = onDismiss,
        dismissLabel = "Reset All",
        onDismissAction = onResetAll,
        dismissActionEnabled = settings.hasAnyCustom(),
    ) {
        StorageLocationDialogBody(
            settings = settings,
            onPickFolder = onPickFolder,
            onResetFolder = onResetFolder,
        )
    }
}

@Composable
private fun StorageLocationDialogBody(
    settings: StorageSettings,
    onPickFolder: (StorageMediaType) -> Unit,
    onResetFolder: (StorageMediaType) -> Unit,
) {
    val colors = VnaTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StorageMediaType.entries.forEach { type ->
            val isCustom = settings.isCustom(type)
            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(
                    width = if (isCustom) 1.2.dp else 1.dp,
                    color = if (isCustom) colors.primaryAccent else colors.surfaceBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${type.label} (${type.extensionsHint})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        StatusBadge(
                            text = if (isCustom) "Custom" else "Default",
                            tone = if (isCustom) BadgeTone.OK else BadgeTone.OFF,
                        )
                    }
                    Text(
                        text = settings.pathFor(type, isScopedStorage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = { onPickFolder(type) },
                            shape = VnaButtonShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Text("  Select Folder…", fontSize = 12.5.sp, maxLines = 1)
                        }
                        if (isCustom) {
                            OutlinedButton(
                                onClick = { onResetFolder(type) },
                                shape = VnaButtonShape,
                                modifier = Modifier.height(34.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Default", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = "Active calibration auto-saves internally; Export JSON writes to Calibration Exports.",
            fontSize = 11.5.sp,
            color = colors.textMuted,
        )
    }
}

@Preview(name = "Storage Dialog (All Defaults)", device = Devices.PHONE)
@Composable
private fun StorageDialogSharedPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.surface, modifier = Modifier.padding(16.dp)) {
            StorageLocationDialogBody(
                settings = StorageSettings(),
                onPickFolder = {},
                onResetFolder = {},
            )
        }
    }
}

@Preview(name = "Storage Dialog (Mixed Custom)", device = Devices.PHONE)
@Composable
private fun StorageDialogCustomPreview() {
    VnaTheme(darkTheme = true) {
        Surface(color = VnaTheme.colors.surface, modifier = Modifier.padding(16.dp)) {
            StorageLocationDialogBody(
                settings = StorageSettings(
                    screenshotsTreeUri = "content://com.android.externalstorage.documents/tree/primary%3APictures%2FVNA-Shots",
                    screenshotsFolderDisplay = "Internal Storage / Pictures / VNA-Shots",
                    calibrationTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FVNA-Cal",
                    calibrationFolderDisplay = "Internal Storage / Documents / VNA-Cal",
                ),
                onPickFolder = {},
                onResetFolder = {},
            )
        }
    }
}

@Preview(
    name = "Sweep Config Dialog (Landscape)",
    device = "spec:width=840dp,height=360dp,dpi=320",
)
@Composable
private fun SweepConfigDialogLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            VnaConfigDialogSurface(
                title = "S11 Sweep Setup",
                onDismiss = {},
                confirmLabel = "Apply",
                onConfirm = {},
            ) {
                SweepConfigDialogBody(
                    editStart = "1",
                    onStartChange = {},
                    editStop = "40",
                    onStopChange = {},
                    editSteps = "300",
                    onStepsChange = {},
                    editOverscans = "1",
                    onOverscansChange = {},
                    isCalibration = false,
                    expertExpanded = false,
                    onToggleExpert = {},
                    expertSummary = "×1 avg",
                    extraContent = {
                        CompactCheckboxRow(
                            checked = true,
                            onCheckedChange = {},
                            label = "Mark resonance points (◆)",
                        )
                    },
                    expertContent = {
                        CompactCheckboxRow(
                            checked = false,
                            onCheckedChange = {},
                            label = "Overlay Raw |I+jQ| trace",
                        )
                    },
                )
            }
        }
    }
}

@Preview(
    name = "Sweep Config Dialog Expert Expanded (Landscape)",
    device = "spec:width=840dp,height=360dp,dpi=320",
)
@Composable
private fun SweepConfigDialogExpertExpandedLandscapePreview() {
    VnaTheme(darkTheme = true) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            VnaConfigDialogSurface(
                title = "S11 Sweep Setup",
                onDismiss = {},
                confirmLabel = "Apply",
                onConfirm = {},
            ) {
                SweepConfigDialogBody(
                    editStart = "1",
                    onStartChange = {},
                    editStop = "40",
                    onStopChange = {},
                    editSteps = "300",
                    onStepsChange = {},
                    editOverscans = "2",
                    onOverscansChange = {},
                    isCalibration = false,
                    expertExpanded = true,
                    onToggleExpert = {},
                    expertSummary = "×2 avg · Raw ON",
                    extraContent = {
                        CompactCheckboxRow(
                            checked = true,
                            onCheckedChange = {},
                            label = "Mark resonance points (◆)",
                        )
                    },
                    expertContent = {
                        CompactCheckboxRow(
                            checked = true,
                            onCheckedChange = {},
                            label = "Overlay Raw |I+jQ| trace",
                        )
                    },
                )
            }
        }
    }
}
