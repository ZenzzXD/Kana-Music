package zen.kana.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt
import zen.kana.app.R
import zen.kana.app.data.audio.EqualizerEngineHolder
import zen.kana.app.data.audio.EqualizerSettings
import zen.kana.app.data.audio.EqPreset
import zen.kana.app.ui.design.CupertinoSwitch
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = KanaAppTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val engine = remember { runCatching { EqualizerEngineHolder.get(context) }.getOrNull() }
    val available = engine?.isAvailable == true
    val bandCount = engine?.bandCount?.takeIf { it > 0 } ?: 5
    val frequencies = remember(engine) {
        val fromDevice = engine?.bandFrequencies
        if (fromDevice != null && fromDevice.size == bandCount && fromDevice.any { it > 0 }) {
            fromDevice.map { it / 1000 }
        } else {
            listOf(60, 230, 910, 3600, 14000)
        }
    }
    val levelRange = remember(engine) { engine?.getBandLevelRange() ?: intArrayOf(-1500, 1500) }
    val saved = remember { EqualizerSettings.load(context) }
    var enabled by remember { mutableStateOf(saved.enabled) }
    var levels by remember { mutableStateOf(List(bandCount) { i -> saved.levels.getOrNull(i) ?: 0 }) }
    var bass by remember { mutableIntStateOf(saved.bassBoost) }
    var surround by remember { mutableIntStateOf(saved.virtualizer) }
    var presetLabel by remember { mutableStateOf(saved.preset) }

    fun persist() {
        EqualizerSettings.save(
            context,
            EqualizerSettings.State(enabled, levels, bass, surround, presetLabel)
        )
    }

    fun applyBand(index: Int, value: Int) {
        val eq = engine ?: return
        if (index < eq.bandCount) eq.setBandLevel(index, value)
    }

    fun applyPreset(preset: EqPreset) {
        presetLabel = preset.name
        engine?.applyPreset(preset)
        if (engine != null && engine.bandCount > 0) {
            levels = engine.getAllBandLevels()
            bass = engine.getBassBoost()
            surround = engine.getVirtualizer()
        } else {
            levels = preset.bandGains.map { gain ->
                ((gain / 12.0) * levelRange[1]).toInt().coerceIn(levelRange[0], levelRange[1])
            }
            bass = preset.bassBoost
            surround = preset.virtualizer
        }
        persist()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface.copy(alpha = 0.97f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.eq_title),
                    style = Typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                CupertinoSwitch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        engine?.setEnabled(it)
                        persist()
                    }
                )
            }
            Text(
                text = if (available) {
                    stringResource(R.string.eq_desc)
                } else {
                    stringResource(R.string.eq_unavailable)
                },
                style = Typography.bodySmall.copy(fontSize = 12.sp),
                color = colors.textMuted
            )

            Spacer(modifier = Modifier.height(14.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(EqPreset.entries.toList()) { preset ->
                    val selected = presetLabel.equals(preset.name, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) colors.accent.copy(alpha = 0.16f) else colors.card)
                            .border(
                                1.dp,
                                if (selected) colors.accent else colors.border,
                                CircleShape
                            )
                            .clickable { applyPreset(preset) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = preset.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) colors.accent else colors.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            levels.forEachIndexed { index, level ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatEqFreq(frequencies.getOrNull(index) ?: 0),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = colors.textMuted,
                        modifier = Modifier.width(58.dp)
                    )
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { raw ->
                            val value = raw.roundToInt()
                            if (value != levels[index]) {
                                levels = levels.toMutableList().also { it[index] = value }
                                applyBand(index, value)
                                persist()
                            }
                        },
                        valueRange = levelRange[0].toFloat()..levelRange[1].toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accent,
                            activeTrackColor = colors.accent.copy(alpha = 0.7f),
                            inactiveTrackColor = colors.border
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatEqGain(level),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = colors.textSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(52.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(4.dp))

            EqEffectRow(
                label = stringResource(R.string.eq_bass),
                value = bass,
                onChange = {
                    bass = it
                    engine?.setBassBoost(it)
                    persist()
                }
            )
            EqEffectRow(
                label = stringResource(R.string.eq_surround),
                value = surround,
                onChange = {
                    surround = it
                    engine?.setVirtualizer(it)
                    persist()
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable { applyPreset(EqPreset.FLAT) }
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.width(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.eq_reset),
                    style = Typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textMuted
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun EqEffectRow(label: String, value: Int, onChange: (Int) -> Unit) {
    val colors = KanaAppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = Typography.bodySmall.copy(fontSize = 11.sp),
            color = colors.textMuted,
            modifier = Modifier.width(110.dp)
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = 0f..1000f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent.copy(alpha = 0.7f),
                inactiveTrackColor = colors.border
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = (value / 10).toString(),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(30.dp)
        )
    }
}

private fun formatEqFreq(hz: Int): String =
    if (hz >= 1000) String.format(Locale.US, "%.1fk", hz / 1000f) else "${hz}Hz"

private fun formatEqGain(millibels: Int): String =
    String.format(Locale.US, "%+.1f dB", millibels / 100f)
