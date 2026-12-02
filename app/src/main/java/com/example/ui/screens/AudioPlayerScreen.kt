package com.example.ui.screens

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.SavedYouTubeAudioPart
import com.example.remote.YouTubeUrlParser
import com.example.ui.ActiveAudioPlaybackSpec
import com.example.ui.AudioPlayerViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald

@Composable
fun AudioPlayerScreen(
    onNavigateToRemote: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
    audioViewModel: AudioPlayerViewModel = viewModel()
) {
    val uiState by audioViewModel.uiState.collectAsStateWithLifecycle()

    var urlInput by rememberSaveable { mutableStateOf("") }
    var titleInput by rememberSaveable { mutableStateOf("") }
    var startTimeInput by rememberSaveable { mutableStateOf("00:00") }
    var endTimeInput by rememberSaveable { mutableStateOf("") }
    var loopSegment by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            onShowSnackbar(msg)
            audioViewModel.clearMessages()
        }
    }

    val isConnected = uiState.liveConnection.isConnected
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Other Phone" }
    val active = uiState.activeSpec

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionHeader(
                        title = "Audio Player",
                        subtitle = "Paste any YouTube link & play full audio or exact Start–End parts"
                    )
                }
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    label = if (active.isPlaying) "PLAYING" else if (isConnected) "LINKED" else "READY",
                    isActive = active.isPlaying || isConnected
                )
            }
        }

        // YouTube Link + Start / End Part Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { next ->
                            urlInput = next
                            val urlStart = YouTubeUrlParser.extractStartSecondsFromUrl(next)
                            if (urlStart != null && (startTimeInput == "00:00" || startTimeInput.isBlank())) {
                                startTimeInput = YouTubeUrlParser.formatSeconds(urlStart)
                            }
                        },
                        label = { Text("YouTube Link (watch, youtu.be, shorts)") },
                        leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_youtube_url_input"),
                        shape = RoundedCornerShape(16.dp)
                    )

                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it.take(54) },
                        label = { Text("Label / Part Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_youtube_title_input"),
                        shape = RoundedCornerShape(16.dp)
                    )

                    // Start & End Time inputs for playing specific parts of the YouTube audio
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = startTimeInput,
                                onValueChange = { startTimeInput = it.take(8) },
                                label = { Text("Start (MM:SS)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("audio_start_time_input"),
                                shape = RoundedCornerShape(14.dp)
                            )
                            if (active.videoId.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        startTimeInput = YouTubeUrlParser.formatSeconds(uiState.currentTimeSeconds)
                                    },
                                    modifier = Modifier.testTag("audio_set_start_current")
                                ) {
                                    Text("Use ${YouTubeUrlParser.formatSeconds(uiState.currentTimeSeconds)}")
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = endTimeInput,
                                onValueChange = { endTimeInput = it.take(8) },
                                label = { Text("End (Optional)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("audio_end_time_input"),
                                shape = RoundedCornerShape(14.dp)
                            )
                            if (active.videoId.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        endTimeInput = YouTubeUrlParser.formatSeconds(uiState.currentTimeSeconds)
                                    },
                                    modifier = Modifier.testTag("audio_set_end_current")
                                ) {
                                    Text("Use ${YouTubeUrlParser.formatSeconds(uiState.currentTimeSeconds)}")
                                }
                            }
                        }
                    }

                    // Loop Specific Part Switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Loop Selected Part",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Repeat between Start and End time automatically",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = loopSegment,
                            onCheckedChange = { loopSegment = it },
                            modifier = Modifier.testTag("audio_loop_switch")
                        )
                    }

                    // Action Buttons: Play Here / Play on Other Phone / Save Part
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                audioViewModel.playLocally(
                                    rawUrl = urlInput,
                                    title = titleInput,
                                    startText = startTimeInput,
                                    endText = endTimeInput,
                                    loopSegment = loopSegment
                                )
                            },
                            modifier = Modifier
                                .weight(1.1f)
                                .height(50.dp)
                                .testTag("audio_play_here_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play Here", fontWeight = FontWeight.Bold)
                        }

                        FilledTonalButton(
                            onClick = {
                                if (isConnected) {
                                    audioViewModel.playOnOtherPhone(
                                        rawUrl = urlInput,
                                        title = titleInput,
                                        startText = startTimeInput,
                                        endText = endTimeInput,
                                        loopSegment = loopSegment
                                    )
                                } else {
                                    onNavigateToRemote()
                                }
                            },
                            modifier = Modifier
                                .weight(1.15f)
                                .height(50.dp)
                                .testTag("audio_play_other_phone_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isConnected) "Play Remote" else "Pair Phone",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                audioViewModel.savePart(
                                    rawUrl = urlInput,
                                    title = titleInput,
                                    startText = startTimeInput,
                                    endText = endTimeInput,
                                    loopSegment = loopSegment,
                                    onSaved = { titleInput = "" }
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("audio_save_part_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Part")
                        }

                        if (isConnected) {
                            OutlinedButton(
                                onClick = audioViewModel::stopOtherPhoneAudio,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("audio_stop_remote_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop $peerName", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Active Official YouTube IFrame Player Card
        if (active.videoId.isNotBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.dp,
                        if (active.isPlaying) StatusActiveEmerald.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = active.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val rangeText = if (active.endSeconds > active.startSeconds) {
                                    "Part: ${YouTubeUrlParser.formatSeconds(active.startSeconds)} → ${YouTubeUrlParser.formatSeconds(active.endSeconds)}" +
                                        if (active.loopSegment) " (Loop)" else ""
                                } else if (active.startSeconds > 0) {
                                    "From ${YouTubeUrlParser.formatSeconds(active.startSeconds)}"
                                } else {
                                    "Full Audio"
                                }
                                Text(
                                    text = rangeText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "${YouTubeUrlParser.formatSeconds(uiState.currentTimeSeconds)} / ${YouTubeUrlParser.formatSeconds(uiState.totalDurationSeconds)}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Compact official YouTube IFrame WebView Player
                        YouTubeIFrameAudioWebView(
                            spec = active,
                            onProgress = audioViewModel::onWebViewProgressUpdate,
                            onError = audioViewModel::onWebViewPlayerError,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        )

                        if (uiState.totalDurationSeconds > 0) {
                            val progress = (uiState.currentTimeSeconds.toFloat() / uiState.totalDurationSeconds.toFloat())
                                .coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }

                        if (!uiState.playerError.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = uiState.playerError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    OutlinedButton(
                                        onClick = audioViewModel::openActiveVideoInYouTubeApp,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open in YouTube")
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = audioViewModel::toggleLocalPlayPause,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("audio_toggle_pause_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (active.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (active.isPlaying) "Pause" else "Resume")
                            }

                            OutlinedButton(
                                onClick = audioViewModel::restartLocalSegment,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("audio_restart_part_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Replay Part")
                            }
                        }
                    }
                }
            }
        }

        // Saved YouTube Audio Parts Library
        item {
            Text(
                text = "Saved YouTube Audio Parts (${uiState.savedParts.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (uiState.savedParts.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No Saved YouTube Parts Yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Paste a YouTube link above, set Start and End times (optional), and tap Save Part for 1-tap playback anytime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(uiState.savedParts, key = { it.id }) { part ->
                SavedYouTubePartCard(
                    part = part,
                    isConnected = isConnected,
                    peerName = peerName,
                    onPlayHere = {
                        urlInput = part.sourceUrl
                        startTimeInput = YouTubeUrlParser.formatSeconds(part.startSeconds)
                        endTimeInput = if (part.endSeconds > part.startSeconds) {
                            YouTubeUrlParser.formatSeconds(part.endSeconds)
                        } else ""
                        loopSegment = part.loopSegment
                        audioViewModel.playSavedPartLocally(part)
                    },
                    onPlayRemote = { audioViewModel.playSavedPartOnOtherPhone(part) },
                    onDelete = { audioViewModel.deleteSavedPart(part) }
                )
            }
        }
    }
}

@Composable
private fun SavedYouTubePartCard(
    part: SavedYouTubeAudioPart,
    isConnected: Boolean,
    peerName: String,
    onPlayHere: () -> Unit,
    onPlayRemote: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = part.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val range = if (part.endSeconds > part.startSeconds) {
                        "${YouTubeUrlParser.formatSeconds(part.startSeconds)} → ${YouTubeUrlParser.formatSeconds(part.endSeconds)}" +
                            if (part.loopSegment) " • Loop" else ""
                    } else if (part.startSeconds > 0) {
                        "From ${YouTubeUrlParser.formatSeconds(part.startSeconds)}"
                    } else {
                        "Full Audio"
                    }
                    Text(
                        text = range,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_yt_part_${part.id}")
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete ${part.title}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onPlayHere,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("play_yt_local_${part.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play Here")
                }

                Button(
                    onClick = onPlayRemote,
                    enabled = isConnected,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(46.dp)
                        .testTag("play_yt_remote_${part.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isConnected) "Play on $peerName" else "Play Remote",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Hardened WebView hosting the official YouTube IFrame Player API with exact Start/End
 * segment control and zero file/content access. Only strict 11-char video IDs are accepted.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeIFrameAudioWebView(
    spec: ActiveAudioPlaybackSpec,
    onProgress: (Int, Int, Boolean) -> Unit,
    onError: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeVideoId = remember(spec.videoId) { YouTubeUrlParser.extractVideoId(spec.videoId).orEmpty() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadedVideoId by remember { mutableStateOf("") }
    var lastAppliedToken by remember { mutableStateOf(0L) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_DEFAULT
                }
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val host = request?.url?.host?.lowercase().orEmpty()
                        val allowed = host.endsWith("youtube.com") ||
                            host.endsWith("youtube-nocookie.com") ||
                            host.endsWith("ytimg.com") ||
                            host.endsWith("googlevideo.com") ||
                            host.endsWith("google.com")
                        return !allowed
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onProgress(currentSec: Int, durationSec: Int, playing: Boolean) {
                            post { onProgress(currentSec, durationSec, playing) }
                        }

                        @JavascriptInterface
                        fun onPlayerError(code: Int) {
                            post { onError(code) }
                        }
                    },
                    "AndroidYTBridge"
                )
                webViewRef = this
            }
        },
        update = { webView ->
            if (safeVideoId.isBlank()) return@AndroidView
            if (loadedVideoId != safeVideoId) {
                loadedVideoId = safeVideoId
                lastAppliedToken = spec.playToken
                val html = buildYouTubeIframeHtml(
                    videoId = safeVideoId,
                    startSec = spec.startSeconds,
                    endSec = spec.endSeconds,
                    loop = spec.loopSegment,
                    autoPlay = spec.isPlaying
                )
                webView.loadDataWithBaseURL(
                    "https://www.youtube.com",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
            } else if (lastAppliedToken != spec.playToken) {
                lastAppliedToken = spec.playToken
                val js = if (spec.isPlaying) {
                    "window.vcUpdatePlayback(${spec.startSeconds}, ${spec.endSeconds}, ${spec.loopSegment}, true);"
                } else {
                    "window.vcPausePlayback();"
                }
                webView.evaluateJavascript(js, null)
            }
        },
        modifier = modifier
    )
}

private fun buildYouTubeIframeHtml(
    videoId: String,
    startSec: Int,
    endSec: Int,
    loop: Boolean,
    autoPlay: Boolean
): String {
    // videoId is already strictly validated against ^[A-Za-z0-9_-]{11}$
    return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<style>
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden; }
  #player { width: 100%; height: 100%; }
</style>
</head>
<body>
<div id="player"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
  var player = null;
  var cfgStart = $startSec;
  var cfgEnd = $endSec;
  var cfgLoop = $loop;
  var wantPlay = $autoPlay;
  var pollHandle = null;

  function onYouTubeIframeAPIReady() {
    player = new YT.Player('player', {
      width: '100%',
      height: '100%',
      videoId: '$videoId',
      playerVars: {
        autoplay: wantPlay ? 1 : 0,
        controls: 1,
        playsinline: 1,
        rel: 0,
        modestbranding: 1,
        start: cfgStart,
        origin: 'https://www.youtube.com'
      },
      events: {
        onReady: function(e) {
          if (wantPlay) {
            e.target.seekTo(cfgStart, true);
            e.target.playVideo();
          }
          startPolling();
        },
        onStateChange: function(e) {
          var isPlaying = (e.data === YT.PlayerState.PLAYING);
          reportProgress(isPlaying);
          if (e.data === YT.PlayerState.ENDED && cfgLoop) {
            player.seekTo(cfgStart, true);
            player.playVideo();
          }
        },
        onError: function(e) {
          if (window.AndroidYTBridge) {
            window.AndroidYTBridge.onPlayerError(e.data || -1);
          }
        }
      }
    });
  }

  function startPolling() {
    if (pollHandle) clearInterval(pollHandle);
    pollHandle = setInterval(function() {
      if (!player || typeof player.getCurrentTime !== 'function') return;
      var st = player.getPlayerState();
      var isPlaying = (st === YT.PlayerState.PLAYING);
      var cur = Math.floor(player.getCurrentTime() || 0);
      if (isPlaying && cfgEnd > cfgStart && cur >= cfgEnd) {
        if (cfgLoop) {
          player.seekTo(cfgStart, true);
          player.playVideo();
        } else {
          player.pauseVideo();
          isPlaying = false;
        }
      }
      reportProgress(isPlaying);
    }, 300);
  }

  function reportProgress(isPlaying) {
    if (!player || typeof player.getCurrentTime !== 'function') return;
    var cur = Math.floor(player.getCurrentTime() || 0);
    var dur = Math.floor(player.getDuration() || 0);
    if (window.AndroidYTBridge) {
      window.AndroidYTBridge.onProgress(cur, dur, isPlaying);
    }
  }

  window.vcUpdatePlayback = function(startS, endS, loopFlag, shouldPlay) {
    cfgStart = startS;
    cfgEnd = endS;
    cfgLoop = loopFlag;
    wantPlay = shouldPlay;
    if (player && typeof player.seekTo === 'function') {
      player.seekTo(cfgStart, true);
      if (shouldPlay) player.playVideo();
    }
  };

  window.vcPausePlayback = function() {
    wantPlay = false;
    if (player && typeof player.pauseVideo === 'function') {
      player.pauseVideo();
    }
  };
</script>
</body>
</html>
    """.trimIndent()
}
