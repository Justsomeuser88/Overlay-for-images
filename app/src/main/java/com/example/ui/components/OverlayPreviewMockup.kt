package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.OverlayPosition
import com.example.data.OverlaySettings
import com.example.data.SocialApp
import com.example.ui.theme.FacebookAccent
import com.example.ui.theme.InstagramAccent
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusWarningAmber
import com.example.ui.theme.YouTubeAccent
import java.io.File

@Composable
fun OverlayPreviewMockup(
    settings: OverlaySettings,
    showSocialBackdrop: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(250.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0B1120),
                        Color(0xFF132238),
                        Color(0xFF0F172A)
                    )
                )
            )
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(24.dp)
            )
    ) {
        val canvasWidth = maxWidth
        val canvasHeight = maxHeight

        // Stylized phone frame centered inside studio stage
        val phoneWidth = (canvasWidth * 0.44f).coerceIn(124.dp, 168.dp)
        Box(
            modifier = Modifier
                .width(phoneWidth)
                .fillMaxHeight()
                .padding(vertical = 12.dp)
                .align(Alignment.Center)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111827))
                .border(2.dp, Color(0xFF334155), RoundedCornerShape(22.dp))
        ) {
            // Simulated background screen (Social video feed vs general app screen)
            if (showSocialBackdrop) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Spacer(Modifier.height(6.dp))
                    // Simulated top video player / thumbnail zone
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(78.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF1F2937)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF64748B),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    // Simulated feed lines
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF334155))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.48f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1E293B))
                    )
                    // Second video thumbnail
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF1E293B)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF475569),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                // Stylized clean home/app backdrop
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            Modifier
                                .width(22.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF475569))
                        )
                        Box(
                            Modifier
                                .width(14.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF475569))
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        repeat(4) {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFF1E293B))
                            )
                        }
                    }
                }
            }

            // Status bar pill notch
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 5.dp)
                    .width(26.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF475569))
            )

            // Actual live positioned overlay preview
            val overlayAlignment = when (settings.imagePosition) {
                OverlayPosition.CENTER -> Alignment.Center
                OverlayPosition.UPPER_VIDEO, OverlayPosition.TOP -> Alignment.TopCenter
                OverlayPosition.BOTTOM -> Alignment.BottomCenter
                OverlayPosition.TOP_LEFT -> Alignment.TopStart
                OverlayPosition.TOP_RIGHT -> Alignment.TopEnd
            }

            val baseBiasDp = when (settings.imagePosition) {
                OverlayPosition.UPPER_VIDEO -> 26.dp
                OverlayPosition.TOP -> 14.dp
                OverlayPosition.TOP_LEFT, OverlayPosition.TOP_RIGHT -> 16.dp
                OverlayPosition.BOTTOM -> (-18).dp
                OverlayPosition.CENTER -> 0.dp
            }
            val customOffsetDp = (canvasHeight * 0.5f * settings.verticalOffsetFraction)
            val horizontalPad = when (settings.imagePosition) {
                OverlayPosition.TOP_LEFT, OverlayPosition.TOP_RIGHT -> 8.dp
                else -> 0.dp
            }

            val overlayCorner = (settings.cornerRadiusDp * 0.55f).dp

            Box(
                modifier = Modifier
                    .align(overlayAlignment)
                    .padding(horizontal = horizontalPad)
                    .offset(y = baseBiasDp + customOffsetDp)
                    .fillMaxWidth(settings.imageSizeFraction.coerceIn(0.25f, 0.94f))
                    .aspectRatio(1.25f)
                    .alpha(settings.imageOpacity)
                    .clip(RoundedCornerShape(overlayCorner))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(overlayCorner)
                    )
            ) {
                if (settings.hasUploadedImage && settings.imageFilePath != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(File(settings.imageFilePath))
                            .memoryCacheKey("${settings.imageFilePath}_${settings.imageUpdatedAt}")
                            .diskCacheKey("${settings.imageFilePath}_${settings.imageUpdatedAt}")
                            .crossfade(true)
                            .build(),
                        contentDescription = "Live overlay preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_overlay_placeholder_1795799942909),
                        contentDescription = "Sample overlay preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (settings.showCountdownBadge) {
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = if (showSocialBackdrop) "YouTube" else "${settings.durationSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Studio spec chips on left/right corners
        Surface(
            color = Color(0x990F172A),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                text = "${(settings.imageSizeFraction * 100).toInt()}% • ${(settings.imageOpacity * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFE2E8F0),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Surface(
            color = Color(0x990F172A),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
        ) {
            Text(
                text = settings.imagePosition.label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF5EEAD4),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    isActive: Boolean,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when {
            isActive -> StatusActiveEmerald
            isWarning -> StatusWarningAmber
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(250),
        label = "statusDotColor"
    )
    val bgColor = when {
        isActive -> StatusActiveEmerald.copy(alpha = 0.14f)
        isWarning -> StatusWarningAmber.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = when {
        isActive -> StatusActiveEmerald
        isWarning -> StatusWarningAmber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = bgColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = textColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun SocialAppToggleRow(
    app: SocialApp,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor = when (app) {
        SocialApp.INSTAGRAM -> InstagramAccent
        SocialApp.YOUTUBE -> YouTubeAccent
        SocialApp.FACEBOOK -> FacebookAccent
    }
    val badgeLetter = when (app) {
        SocialApp.INSTAGRAM -> "IG"
        SocialApp.YOUTUBE -> "YT"
        SocialApp.FACEBOOK -> "FB"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onToggle(!enabled) }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accentColor.copy(alpha = if (enabled) 0.16f else 0.08f))
                .border(
                    width = 1.dp,
                    color = accentColor.copy(alpha = if (enabled) 0.45f else 0.15f),
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeLetter,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = if (enabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = app.coverageHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.testTag("switch_${app.name.lowercase()}"),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accentColor
            )
        )
    }
}

@Composable
fun PermissionActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    isGranted: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (isGranted) StatusActiveEmerald.copy(alpha = 0.14f)
                    else StatusWarningAmber.copy(alpha = 0.16f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isGranted) StatusActiveEmerald else StatusWarningAmber,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (isGranted) Icons.Filled.CheckCircle else Icons.Outlined.WarningAmber,
                    contentDescription = if (isGranted) "Granted" else "Not granted",
                    tint = if (isGranted) StatusActiveEmerald else StatusWarningAmber,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(8.dp))

        TextButton(
            onClick = onAction,
            modifier = Modifier.testTag(testTag)
        ) {
            Text(
                text = if (isGranted) "Manage" else actionLabel,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

fun formatCountdownSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}
