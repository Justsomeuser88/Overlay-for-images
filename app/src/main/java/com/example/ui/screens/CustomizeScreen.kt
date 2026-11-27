package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.OverlayPosition
import com.example.ui.MainUiState
import com.example.ui.components.OverlayPreviewMockup
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomizeScreen(
    uiState: MainUiState,
    onSetScheduledEnabled: (Boolean) -> Unit,
    onSetIntervalMinutes: (Int) -> Unit,
    onSetDurationSeconds: (Int) -> Unit,
    onSetImageSize: (Float) -> Unit,
    onSetImageOpacity: (Float) -> Unit,
    onSetImagePosition: (OverlayPosition) -> Unit,
    onSetVerticalOffset: (Float) -> Unit,
    onSetCornerRadius: (Int) -> Unit,
    onSetShowCountdownBadge: (Boolean) -> Unit,
    onTriggerPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.settings
    var showSocialPreview by rememberSaveable { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            SectionHeader(
                title = "Overlay Studio",
                subtitle = "Fine-tune pop-up timing, image size, position & transparency"
            )
        }

        // Interactive Live Preview
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OverlayPreviewMockup(
                    settings = settings,
                    showSocialBackdrop = showSocialPreview
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = showSocialPreview,
                            onClick = { showSocialPreview = true },
                            label = { Text("Social Video") },
                            modifier = Modifier.testTag("preview_mode_social")
                        )
                        FilterChip(
                            selected = !showSocialPreview,
                            onClick = { showSocialPreview = false },
                            label = { Text("Pop-up") },
                            modifier = Modifier.testTag("preview_mode_popup")
                        )
                    }

                    OutlinedButton(
                        onClick = onTriggerPreview,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("studio_test_overlay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Test On Screen")
                    }
                }
            }
        }

        // Scheduled Pop-up Timing Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Scheduled Pop-up Timer",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Default: every 10 minutes for 10 seconds",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = settings.scheduledPopupEnabled,
                            onCheckedChange = onSetScheduledEnabled,
                            modifier = Modifier.testTag("switch_scheduled_popup")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Display Interval
                    SliderHeaderRow(
                        label = "Display Interval",
                        valueText = "${settings.intervalMinutes} min"
                    )
                    Slider(
                        value = settings.intervalMinutes.toFloat(),
                        onValueChange = { onSetIntervalMinutes(it.roundToInt()) },
                        valueRange = 1f..60f,
                        enabled = settings.scheduledPopupEnabled,
                        modifier = Modifier.testTag("slider_interval_minutes")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(1, 5, 10, 15, 30, 60).forEach { preset ->
                            FilterChip(
                                selected = settings.intervalMinutes == preset,
                                onClick = { onSetIntervalMinutes(preset) },
                                enabled = settings.scheduledPopupEnabled,
                                label = { Text("${preset}m") },
                                modifier = Modifier.testTag("interval_preset_${preset}m")
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Display Duration
                    SliderHeaderRow(
                        label = "Display Duration",
                        valueText = "${settings.durationSeconds} sec"
                    )
                    Slider(
                        value = settings.durationSeconds.toFloat(),
                        onValueChange = { onSetDurationSeconds(it.roundToInt()) },
                        valueRange = 3f..60f,
                        enabled = settings.scheduledPopupEnabled,
                        modifier = Modifier.testTag("slider_duration_seconds")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(5, 10, 15, 20, 30).forEach { preset ->
                            FilterChip(
                                selected = settings.durationSeconds == preset,
                                onClick = { onSetDurationSeconds(preset) },
                                enabled = settings.scheduledPopupEnabled,
                                label = { Text("${preset}s") },
                                modifier = Modifier.testTag("duration_preset_${preset}s")
                            )
                        }
                    }
                }
            }
        }

        // Visual Appearance & Positioning Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Appearance & Placement",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Align cleanly over Reels, Shorts, video players & thumbnails",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Image Size
                    SliderHeaderRow(
                        label = "Image Size",
                        valueText = "${(settings.imageSizeFraction * 100).roundToInt()}%"
                    )
                    Slider(
                        value = settings.imageSizeFraction,
                        onValueChange = onSetImageSize,
                        valueRange = 0.25f..0.95f,
                        modifier = Modifier.testTag("slider_image_size")
                    )

                    // Image Opacity
                    SliderHeaderRow(
                        label = "Image Opacity",
                        valueText = "${(settings.imageOpacity * 100).roundToInt()}%"
                    )
                    Slider(
                        value = settings.imageOpacity,
                        onValueChange = onSetImageOpacity,
                        valueRange = 0.15f..1.0f,
                        modifier = Modifier.testTag("slider_image_opacity")
                    )

                    // Position Presets
                    Text(
                        text = "Image Position",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OverlayPosition.entries.forEach { pos ->
                            FilterChip(
                                selected = settings.imagePosition == pos,
                                onClick = { onSetImagePosition(pos) },
                                label = { Text(pos.label) },
                                modifier = Modifier.testTag("position_${pos.name.lowercase()}")
                            )
                        }
                    }
                    Text(
                        text = settings.imagePosition.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Fine Vertical Offset
                    val offsetPercent = (settings.verticalOffsetFraction * 100).roundToInt()
                    SliderHeaderRow(
                        label = "Vertical Fine-Tune",
                        valueText = if (offsetPercent > 0) "+$offsetPercent%" else "$offsetPercent%"
                    )
                    Slider(
                        value = settings.verticalOffsetFraction,
                        onValueChange = onSetVerticalOffset,
                        valueRange = -0.35f..0.35f,
                        modifier = Modifier.testTag("slider_vertical_offset")
                    )

                    // Corner Roundness
                    SliderHeaderRow(
                        label = "Corner Roundness",
                        valueText = "${settings.cornerRadiusDp} dp"
                    )
                    Slider(
                        value = settings.cornerRadiusDp.toFloat(),
                        onValueChange = { onSetCornerRadius(it.roundToInt()) },
                        valueRange = 0f..32f,
                        modifier = Modifier.testTag("slider_corner_radius")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Countdown Pill toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show Status Badge on Overlay",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Displays subtle remaining seconds or active app pill",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showCountdownBadge,
                            onCheckedChange = onSetShowCountdownBadge,
                            modifier = Modifier.testTag("switch_countdown_badge")
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SliderHeaderRow(
    label: String,
    valueText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.primary
        )
    }
}
