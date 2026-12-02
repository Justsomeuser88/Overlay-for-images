package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class VoiceSectionTab {
    AUDIO_PLAYER,
    GHOST_VOICE,
    SAVED_CLIPS
}

@Composable
fun VoiceHubScreen(
    selectedSection: VoiceSectionTab,
    onSelectSection: (VoiceSectionTab) -> Unit,
    onNavigateToRemote: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            SegmentedButton(
                selected = selectedSection == VoiceSectionTab.AUDIO_PLAYER,
                onClick = { onSelectSection(VoiceSectionTab.AUDIO_PLAYER) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                icon = {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null
                    )
                },
                modifier = Modifier.testTag("voice_section_audio_player")
            ) {
                Text("Player", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            SegmentedButton(
                selected = selectedSection == VoiceSectionTab.GHOST_VOICE,
                onClick = { onSelectSection(VoiceSectionTab.GHOST_VOICE) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                icon = {
                    Icon(
                        imageVector = Icons.Filled.RecordVoiceOver,
                        contentDescription = null
                    )
                },
                modifier = Modifier.testTag("voice_section_ghost")
            ) {
                Text("Ghost", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            SegmentedButton(
                selected = selectedSection == VoiceSectionTab.SAVED_CLIPS,
                onClick = { onSelectSection(VoiceSectionTab.SAVED_CLIPS) },
                shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                icon = {
                    Icon(
                        imageVector = Icons.Filled.LibraryMusic,
                        contentDescription = null
                    )
                },
                modifier = Modifier.testTag("voice_section_clips")
            ) {
                Text("Clips", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        when (selectedSection) {
            VoiceSectionTab.AUDIO_PLAYER -> AudioPlayerScreen(
                onNavigateToRemote = onNavigateToRemote,
                onShowSnackbar = onShowSnackbar,
                modifier = Modifier.weight(1f)
            )

            VoiceSectionTab.GHOST_VOICE -> GhostVoiceScreen(
                onNavigateToRemote = onNavigateToRemote,
                onShowSnackbar = onShowSnackbar,
                modifier = Modifier.weight(1f)
            )

            VoiceSectionTab.SAVED_CLIPS -> VoiceClipsScreen(
                onNavigateToRemote = onNavigateToRemote,
                onShowSnackbar = onShowSnackbar,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
