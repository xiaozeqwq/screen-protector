package com.screenprotector.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screenprotector.R
import com.screenprotector.domain.model.DelayValidation
import com.screenprotector.domain.model.SaverStyle
import com.screenprotector.domain.model.ScreenSaverConfig
import kotlin.math.roundToInt

@Composable
fun ScreenSaverScreen(
    viewModel: ScreenSaverViewModel,
    onRequestOverlayPermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ScreenSaverContent(
        state = state,
        onDelayInputChange = viewModel::onDelayInputChange,
        onStyleChange = viewModel::onStyleChange,
        onLineCountChange = viewModel::onLineCountChange,
        onSpeedChange = viewModel::onSpeedChange,
        onHueChange = viewModel::onHueChange,
        onLineWidthChange = viewModel::onLineWidthChange,
        onStartClick = viewModel::onStartClicked,
        onCancelCountdown = viewModel::onCancelCountdown,
        onRequestOverlayPermission = onRequestOverlayPermission
    )
}

@Composable
private fun ScreenSaverContent(
    state: ScreenSaverUiState,
    onDelayInputChange: (String) -> Unit,
    onStyleChange: (SaverStyle) -> Unit,
    onLineCountChange: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onHueChange: (Float) -> Unit,
    onLineWidthChange: (Float) -> Unit,
    onStartClick: () -> Unit,
    onCancelCountdown: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!state.overlayPermissionGranted) {
                PermissionCard(onRequestOverlayPermission = onRequestOverlayPermission)
            }

            DelayField(state = state, onDelayInputChange = onDelayInputChange)

            StyleCard(style = state.style, onStyleChange = onStyleChange)

            CurveSettingsCard(
                state = state,
                onLineCountChange = onLineCountChange,
                onSpeedChange = onSpeedChange,
                onHueChange = onHueChange,
                onLineWidthChange = onLineWidthChange
            )

            StatusCard(state = state)

            Button(
                onClick = onStartClick,
                enabled = state.canStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(text = stringResource(R.string.start))
            }

            if (state.isCountingDown) {
                OutlinedButton(
                    onClick = onCancelCountdown,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(text = stringResource(R.string.cancel_countdown))
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(onRequestOverlayPermission: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.permission_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.permission_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onRequestOverlayPermission) {
                Text(text = stringResource(R.string.permission_grant))
            }
        }
    }
}

@Composable
private fun DelayField(
    state: ScreenSaverUiState,
    onDelayInputChange: (String) -> Unit
) {
    val errorText = when (val validation = state.delayValidation) {
        is DelayValidation.Valid -> null
        DelayValidation.Empty -> stringResource(R.string.delay_error_empty)
        DelayValidation.NotANumber -> stringResource(R.string.delay_error_number)
        is DelayValidation.OutOfRange -> stringResource(
            R.string.delay_error_range,
            validation.min,
            validation.max
        )
    }
    val supporting: (@Composable () -> Unit)? = if (errorText != null) {
        { Text(text = errorText) }
    } else {
        null
    }

    OutlinedTextField(
        value = state.delayInput,
        onValueChange = onDelayInputChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(text = stringResource(R.string.delay_label)) },
        singleLine = true,
        isError = errorText != null,
        supportingText = supporting,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}

@Composable
private fun StyleCard(
    style: SaverStyle,
    onStyleChange: (SaverStyle) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.style_label),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SaverStyle.entries.forEach { item ->
                    StyleChip(
                        label = stringResource(item.labelRes()),
                        selected = item == style,
                        onClick = { onStyleChange(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StyleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val background = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = background,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = foreground
        )
    }
}

private fun SaverStyle.labelRes(): Int = when (this) {
    SaverStyle.CURVES -> R.string.style_curves
    SaverStyle.MYSTIFY -> R.string.style_mystify
    SaverStyle.STARFIELD -> R.string.style_starfield
}

@Composable
private fun CurveSettingsCard(
    state: ScreenSaverUiState,
    onLineCountChange: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onHueChange: (Float) -> Unit,
    onLineWidthChange: (Float) -> Unit
) {
    val countLabel = when (state.style) {
        SaverStyle.CURVES -> stringResource(R.string.line_count_label)
        SaverStyle.MYSTIFY -> stringResource(R.string.wire_count_label)
        SaverStyle.STARFIELD -> stringResource(R.string.star_count_label)
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.section_curves),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            SettingSlider(
                label = countLabel,
                valueText = state.lineCount.toString(),
                value = state.lineCount.toFloat(),
                valueRange = ScreenSaverConfig.MIN_LINE_COUNT.toFloat()..ScreenSaverConfig.MAX_LINE_COUNT.toFloat(),
                steps = ScreenSaverConfig.MAX_LINE_COUNT - ScreenSaverConfig.MIN_LINE_COUNT - 1,
                onValueChange = { onLineCountChange(it.roundToInt()) }
            )

            SettingSlider(
                label = stringResource(R.string.speed_label),
                valueText = stringResource(R.string.value_multiplier, state.speed),
                value = state.speed,
                valueRange = ScreenSaverConfig.MIN_SPEED..ScreenSaverConfig.MAX_SPEED,
                steps = 0,
                onValueChange = onSpeedChange
            )

            SettingSlider(
                label = stringResource(R.string.hue_label),
                valueText = stringResource(R.string.value_degree, state.hue.roundToInt()),
                value = state.hue,
                valueRange = ScreenSaverConfig.MIN_HUE..ScreenSaverConfig.MAX_HUE,
                steps = 0,
                onValueChange = onHueChange,
                accent = Color.hsv(state.hue, 0.72f, 1f)
            )

            SettingSlider(
                label = stringResource(R.string.line_width_label),
                valueText = stringResource(R.string.value_dp, state.lineWidth),
                value = state.lineWidth,
                valueRange = ScreenSaverConfig.MIN_LINE_WIDTH..ScreenSaverConfig.MAX_LINE_WIDTH,
                steps = 10,
                onValueChange = onLineWidthChange
            )
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
private fun StatusCard(state: ScreenSaverUiState) {
    val statusText = when {
        state.error == UiError.OVERLAY_ADD_FAILED -> stringResource(R.string.error_overlay_failed)
        state.isOverlayShowing -> stringResource(R.string.status_running)
        state.countdownRemaining != null -> stringResource(
            R.string.status_countdown,
            state.countdownRemaining
        )
        !state.overlayPermissionGranted -> stringResource(R.string.status_no_permission)
        !state.delayValid -> stringResource(R.string.status_invalid_delay)
        else -> stringResource(R.string.status_idle)
    }
    val isError = state.error != null || !state.overlayPermissionGranted || !state.delayValid

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = statusText,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}
