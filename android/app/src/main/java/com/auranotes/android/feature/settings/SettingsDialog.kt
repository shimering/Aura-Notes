package com.auranotes.android.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.model.AppThemeMode
import com.auranotes.android.core.model.EraserMode
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.core.ui.components.LiquidGlassSurface
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.SETTINGS_QUICK_INK
import com.auranotes.android.core.ui.theme.parseComposeColor
import kotlin.math.roundToInt

/**
 * Settings dialog mirroring `src/components/SettingsModal.tsx`.
 */
@Composable
fun SettingsDialog(
    settings: AppSettings,
    menuOpacity: Float,
    writingOptions: WritingOptions,
    onSetTheme: (AppThemeMode) -> Unit,
    onSetMenuOpacity: (Float) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onUpdateWritingOptions: ((WritingOptions) -> WritingOptions) -> Unit,
    syncStatusSummary: String,
    geminiApiKey: String = "",
    onSetGeminiApiKey: (String) -> Unit = {},
    onOpenSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(28.dp),
            thick = true,
            solid = true,
            elevation = 20.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Settings", style = MaterialTheme.typography.headlineSmall, color = palette.uiText)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close settings", tint = palette.uiMuted)
                    }
                }

                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Section 1: Appearance
                    SectionTitle("Appearance")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AppThemeMode.LIGHT to "Light", AppThemeMode.DARK to "Dark").forEach { (mode, label) ->
                            val active = settings.theme == mode
                            ChoicePill(
                                label = label,
                                active = active,
                                modifier = Modifier.weight(1f),
                                onClick = { onSetTheme(mode) }
                            )
                        }
                    }
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Menu & bar opacity", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                            Text("${(menuOpacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
                        }
                        Slider(
                            value = menuOpacity,
                            onValueChange = onSetMenuOpacity,
                            valueRange = 0.10f..1.0f
                        )
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // Section 2: Stylus Defaults
                    SectionTitle("Stylus Defaults")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            PenTool.FOUNTAIN to "Fountain",
                            PenTool.PEN to "Ballpoint",
                            PenTool.HIGHLIGHTER to "Highlighter"
                        ).forEach { (tool, label) ->
                            ChoicePill(
                                label = label,
                                active = settings.defaultPenTool == tool,
                                modifier = Modifier.weight(1f),
                                onClick = { onUpdateSettings { it.copy(defaultPenTool = tool) } }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SETTINGS_QUICK_INK.forEach { sw ->
                            val hex = sw.hex ?: return@forEach
                            val active = settings.defaultPenColor.equals(hex, true)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(parseComposeColor(hex))
                                    .border(
                                        width = if (active) 2.5.dp else 1.dp,
                                        color = if (active) palette.uiAccent else palette.uiLine,
                                        shape = CircleShape
                                    )
                                    .clickable { onUpdateSettings { it.copy(defaultPenColor = hex) } },
                                contentAlignment = Alignment.Center
                            ) {
                                if (active) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = if (hex.equals("#ffffff", true)) Color(0xFF1E293B) else Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Default stroke width", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                            Text("${settings.defaultPenWidth.roundToInt()} px", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
                        }
                        Slider(
                            value = settings.defaultPenWidth.toFloat(),
                            onValueChange = { v -> onUpdateSettings { it.copy(defaultPenWidth = v.roundToInt().toDouble()) } },
                            valueRange = 1f..16f
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoicePill(
                            label = "Object eraser",
                            active = settings.defaultEraserMode == EraserMode.OBJECT,
                            modifier = Modifier.weight(1f),
                            onClick = { onUpdateSettings { it.copy(defaultEraserMode = EraserMode.OBJECT) } }
                        )
                        ChoicePill(
                            label = "Pixel eraser",
                            active = settings.defaultEraserMode == EraserMode.PIXEL,
                            modifier = Modifier.weight(1f),
                            onClick = { onUpdateSettings { it.copy(defaultEraserMode = EraserMode.PIXEL) } }
                        )
                    }

                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("S-Pen hold to erase", style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
                            Text("${settings.spenHoldEraseMs} ms", style = MaterialTheme.typography.labelMedium, color = palette.uiMuted)
                        }
                        Slider(
                            value = settings.spenHoldEraseMs.toFloat(),
                            onValueChange = { v ->
                                val stepped = ((v / 10f).roundToInt() * 10).coerceIn(120, 600)
                                onUpdateSettings { it.copy(spenHoldEraseMs = stepped.toLong()) }
                            },
                            valueRange = 120f..600f
                        )
                    }

                    SettingsSwitchRow(
                        label = "Double-press opens Quick Palette",
                        checked = settings.spenDoublePressOpensMenu,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(spenDoublePressOpensMenu = v) } }
                    )
                    SettingsSwitchRow(
                        label = "Stylus-only palm shield",
                        checked = settings.stylusOnly,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(stylusOnly = v) } }
                    )
                    SettingsSwitchRow(
                        label = "Pen pressure sensitivity",
                        checked = writingOptions.pressure,
                        onCheckedChange = { v -> onUpdateWritingOptions { it.copy(pressure = v) } }
                    )
                    SettingsSwitchRow(
                        label = "Smooth strokes on lift",
                        checked = writingOptions.smoothing,
                        onCheckedChange = { v -> onUpdateWritingOptions { it.copy(smoothing = v) } }
                    )
                    SettingsSwitchRow(
                        label = "Snap geometric shapes",
                        checked = writingOptions.shapes,
                        onCheckedChange = { v -> onUpdateWritingOptions { it.copy(shapes = v) } }
                    )

                    HorizontalDivider(color = palette.uiLine)

                    // Section 3: Cross-Device Sync
                    SectionTitle("Cross-Device Sync")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.uiActive)
                            .clickable(onClick = onOpenSync)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = palette.uiAccent)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = syncStatusSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.uiText
                            )
                            Text(
                                text = "Tap to manage Aura Account, Sync Vault Key, or local JSON/Markdown backups.",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.uiMuted
                            )
                        }
                    }

                    HorizontalDivider(color = palette.uiLine)

                    // Section 4: Optional Gemini AI Summary Key (device-local only)
                    SectionTitle("AI Summary (Optional)")
                    var keyDraft by remember(geminiApiKey) { mutableStateOf(geminiApiKey) }
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = {
                            keyDraft = it
                            onSetGeminiApiKey(it)
                        },
                        label = { Text("Gemini API Key (stored locally only)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Never synced to the cloud. Enables Gemini summaries in Note Tools; offline Highlights & ML Kit handwriting OCR work without a key.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.uiMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    val palette = LocalAuraPalette.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = palette.uiAccent
    )
}

@Composable
private fun ChoicePill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) palette.uiActive else Color.Transparent)
            .border(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) palette.uiAccent else palette.uiLine,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) palette.uiAccent else palette.uiText
        )
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalAuraPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.uiText)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
