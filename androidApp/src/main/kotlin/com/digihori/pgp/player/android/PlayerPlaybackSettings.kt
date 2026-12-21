package com.digihori.pgp.player.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.digihori.pgp.player.PlayerExecutionSpeed

@Composable
internal fun PlayerPlaybackSettings(
    section: String,
    soundEnabled: Boolean,
    speed: PlayerExecutionSpeed,
    audioStatus: String?,
    onSound: (Boolean) -> Unit,
    onSpeed: (PlayerExecutionSpeed) -> Unit,
    onBack: () -> Unit,
) {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onBack) { Text(playerText.back) }
                if (section == "sound") {
                    Text(playerText.sound, style = MaterialTheme.typography.headlineSmall)
                    Row {
                        Text(playerText.playSounds, Modifier.weight(1f))
                        Switch(checked = soundEnabled, onCheckedChange = onSound)
                    }
                    Text(playerText.soundHelp)
                    Text(playerText.audioRetryHelp)
                    audioStatus?.let { Text(it) }
                } else {
                    Text(playerText.cpuSpeed, style = MaterialTheme.typography.headlineSmall)
                    Text(playerText.speedHelp)
                    PlayerExecutionSpeed.entries.forEach { value ->
                        TextButton(onClick = { onSpeed(value) }) {
                            val label = if (value == PlayerExecutionSpeed.NORMAL) {
                                if (playerText.japanese) "標準（1.0倍）" else "Normal (1.0×)"
                            } else value.id + playerText.multiplier
                            Text("${if (value == speed) "●" else "○"} $label")
                        }
                    }
                }
            }
        }
    }
}
