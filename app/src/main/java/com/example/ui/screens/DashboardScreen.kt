package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.SocialApp
import com.example.ui.MainUiState
import com.example.ui.components.PermissionActionRow
import com.example.ui.components.SocialAppToggleRow
import com.example.ui.components.StatusPill
import com.example.ui.components.formatCountdownSeconds
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import java.io.File

@Composable
fun DashboardScreen(
    uiState: MainUiState,
    onToggleMaster: (Boolean) -> Unit,
    onToggleBackgroundRunning: (Boolean) -> Unit,
    onPickImage: () -> Unit,
    onPickFromFiles: () -> Unit,
    onTriggerPreview: () -> Unit,
    onToggleSocialApp: (SocialApp, Boolean) -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
    onNavigateToCustomize: () -> Unit,
    onCycleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.settings
    val runtime = uiState.runtime
    val permissions = uiState.permissions
    val isActive = settings.masterEnabled && runtime.isServiceRunning

    val statusText = when {
        runtime.isPreviewActive -> "PREVIEWING"
        runtime.isScheduledPopupActive -> "POP-UP LIVE"
        runtime.activeSocialApp != null -> "ON ${runtime.activeSocialApp.displayName.uppercase()}"
        isActive -> "RUNNING"
        !settings.hasUploadedImage -> "UPLOAD IMAGE"
        !permissions.canDrawOverlays -> "NEEDS OVERLAY"
        else -> "STANDBY"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(id = R.string.app_name),
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Scheduled Pop-up & Social Overlay",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        label = statusText,
                        isActive = isActive || runtime.isPreviewActive,
                        isWarning = !settings.hasUploadedImage || !permissions.canDrawOverlays
                    )
                    IconButton(
                        onClick = onCycleTheme,
                        modifier = Modifier.testTag("cycle_theme_button")
                    ) {
                        val icon = when (settings.themeMode) {
                            AppThemeMode.DARK -> Icons.Filled.DarkMode
                            AppThemeMode.LIGHT -> Icons.Filled.LightMode
                            AppThemeMode.SYSTEM -> Icons.Filled.SettingsBrightness
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Switch theme (${settings.themeMode.label})",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Hero Master Control Card
        item {
            MasterPowerCard(
                uiState = uiState,
                isActive = isActive,
                onToggleMaster = onToggleMaster,
                onToggleBackgroundRunning = onToggleBackgroundRunning,
                onNavigateToCustomize = onNavigateToCustomize
            )
        }

        // Uploaded Image Card
        item {
            UploadedImageCard(
                uiState = uiState,
                onPickImage = onPickImage,
                onPickFromFiles = onPickFromFiles,
                onTriggerPreview = onTriggerPreview
            )
        }

        // Social Media Overlays Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Social Media Overlays",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Automatically display image over video & thumbnail areas",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!permissions.hasUsageAccess) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = CircleShape,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onOpenUsageAccess)
                            ) {
                                Text(
                                    text = "Grant Usage",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    SocialApp.entries.forEachIndexed { idx, app ->
                        SocialAppToggleRow(
                            app = app,
                            enabled = settings.isSocialAppEnabled(app),
                            onToggle = { onToggleSocialApp(app, it) }
                        )
                        if (idx < SocialApp.entries.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Permissions Readiness Card
        item {
            PermissionsReadinessCard(
                uiState = uiState,
                onOpenOverlayPermission = onOpenOverlayPermission,
                onOpenUsageAccess = onOpenUsageAccess,
                onRequestNotifications = onRequestNotifications
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MasterPowerCard(
    uiState: MainUiState,
    isActive: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    onToggleBackgroundRunning: (Boolean) -> Unit,
    onNavigateToCustomize: () -> Unit
) {
    val settings = uiState.settings
    val runtime = uiState.runtime

    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.015f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "powerButtonScale"
    )
    val buttonBg by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(250),
        label = "powerButtonColor"
    )

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) StatusActiveEmerald.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = if (isActive) {
                            listOf(
                                StatusActiveEmerald.copy(alpha = 0.12f),
                                Color.Transparent
                            )
                        } else {
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                Color.Transparent
                            )
                        }
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Big tactile TURN ON / TURN OFF hero button
                Button(
                    onClick = { onToggleMaster(!settings.masterEnabled) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .scale(scale)
                        .testTag("master_toggle_button"),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = buttonBg,
                        contentColor = Color.White
                    ),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = if (isActive) 8.dp else 4.dp
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    AnimatedContent(
                        targetState = settings.masterEnabled,
                        label = "masterButtonText"
                    ) { enabled ->
                        Column(horizontalAlignment = Alignment.Start) {
                            Text(
                                text = if (enabled) "TURN OFF" else "TURN ON",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (enabled) {
                                    "Tap to stop pop-ups & social overlays immediately"
                                } else if (!settings.hasUploadedImage) {
                                    "Upload an image below to activate"
                                } else {
                                    "Every ${settings.intervalMinutes}m for ${settings.durationSeconds}s + Social Apps"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                        }
                    }
                }

                // Live Telemetry Strip when active
                AnimatedVisibility(visible = isActive || runtime.isPreviewActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = when {
                                            runtime.isPausedForSafety -> "Paused for safety"
                                            runtime.isScheduledPopupActive -> "Showing Pop-up Now"
                                            settings.scheduledPopupEnabled -> "Next Pop-up Countdown"
                                            else -> "Social Overlay Watcher"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = when {
                                            runtime.isPausedForSafety -> runtime.statusNote ?: "System dialog or call active"
                                            runtime.isScheduledPopupActive -> "${runtime.scheduledPopupRemainingSec}s remaining"
                                            settings.scheduledPopupEnabled -> formatCountdownSeconds(runtime.nextPopupRemainingSec)
                                            else -> "Active in background"
                                        },
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = MonoFontFamily
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            FilledTonalButton(
                                onClick = onNavigateToCustomize,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("quick_customize_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Adjust")
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Enable Background Running row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onToggleBackgroundRunning(!settings.backgroundRunningEnabled) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable Background Running",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Keep active while minimized & switching apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.backgroundRunningEnabled,
                        onCheckedChange = onToggleBackgroundRunning,
                        modifier = Modifier.testTag("dashboard_background_switch")
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadedImageCard(
    uiState: MainUiState,
    onPickImage: () -> Unit,
    onPickFromFiles: () -> Unit,
    onTriggerPreview: () -> Unit
) {
    val context = LocalContext.current
    val settings = uiState.settings

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Overlay Image",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Local Only",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Image Preview Window
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(184.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .clickable(onClick = onPickImage)
                    .testTag("image_preview_box"),
                contentAlignment = Alignment.Center
            ) {
                if (uiState.isImportingImage) {
                    CircularProgressIndicator()
                } else if (settings.hasUploadedImage && settings.imageFilePath != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(File(settings.imageFilePath))
                            .memoryCacheKey("${settings.imageFilePath}_${settings.imageUpdatedAt}")
                            .diskCacheKey("${settings.imageFilePath}_${settings.imageUpdatedAt}")
                            .crossfade(true)
                            .build(),
                        contentDescription = stringResource(id = R.string.overlay_preview_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color(0xB30F172A),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "${(settings.imageSizeFraction * 100).toInt()}% size • ${(settings.imageOpacity * 100).toInt()}% opacity • ${settings.imagePosition.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_overlay_placeholder_1795799942909),
                        contentDescription = stringResource(id = R.string.placeholder_art_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x66090E1A)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                                shape = CircleShape,
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Tap to Upload an Image",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Required before overlays can start",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickImage,
                    enabled = !uiState.isImportingImage,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("upload_image_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (settings.hasUploadedImage) "Change" else "Upload Image")
                }

                OutlinedButton(
                    onClick = onPickFromFiles,
                    enabled = !uiState.isImportingImage,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("upload_from_files_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = "Choose image from files",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Files")
                }

                if (settings.hasUploadedImage) {
                    OutlinedButton(
                        onClick = onTriggerPreview,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("preview_overlay_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayCircleOutline,
                            contentDescription = "Test overlay for 5 seconds",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Test")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsReadinessCard(
    uiState: MainUiState,
    onOpenOverlayPermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    val perms = uiState.permissions

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (perms.allCorePermissionsGranted) {
                StatusActiveEmerald.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "System Permissions",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (perms.allCorePermissionsGranted) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "All granted",
                            tint = StatusActiveEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "All Ready",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusActiveEmerald
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            PermissionActionRow(
                icon = Icons.Filled.Layers,
                title = "Display Over Other Apps",
                description = "Required to render floating pop-ups & social media overlays.",
                isGranted = perms.canDrawOverlays,
                actionLabel = "Allow",
                testTag = "perm_overlay_button",
                onAction = onOpenOverlayPermission
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            PermissionActionRow(
                icon = Icons.Filled.QueryStats,
                title = "Usage Access",
                description = "Detects when Instagram, YouTube, or Facebook is open.",
                isGranted = perms.hasUsageAccess,
                actionLabel = "Allow",
                testTag = "perm_usage_button",
                onAction = onOpenUsageAccess
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            PermissionActionRow(
                icon = Icons.Filled.Notifications,
                title = "Service Notifications",
                description = "Shows active status & quick Turn OFF button in your shade.",
                isGranted = perms.hasNotificationPermission,
                actionLabel = "Allow",
                testTag = "perm_notification_button",
                onAction = onRequestNotifications
            )
        }
    }
}
