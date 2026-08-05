package com.gallahad.wledsync

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gallahad.wledsync.audio.AudioBands
import com.gallahad.wledsync.data.FftScaleMode
import com.gallahad.wledsync.data.FrequencyBand
import com.gallahad.wledsync.data.PreferencesManager
import com.gallahad.wledsync.data.SyncMode
import com.gallahad.wledsync.data.VisualizerMode
import com.gallahad.wledsync.data.WledConfig
import com.gallahad.wledsync.repository.SongItem
import com.gallahad.wledsync.repository.YouTubeMusicRepository
import com.gallahad.wledsync.repository.YouTubeStreamExtractor
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var prefsManager: PreferencesManager

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefsManager = PreferencesManager(applicationContext)

        setContent {
            WledSyncTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    HomeScreen(
                        prefsManager = prefsManager,
                        onStart = { url -> checkAndRequestPermissions(url) },
                        onStop = { stopSyncService() },
                        onPlayPause = { togglePlayback() },
                        onSeek = { position -> seekTo(position) }
                    )
                }
            }
        }
    }

    private fun checkAndRequestPermissions(streamUrl: String) {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val allGranted = permissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        if (allGranted) {
            startSyncService(streamUrl)
        } else {
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun startSyncService(streamUrl: String) {
        val intent = Intent(this, WledSyncService::class.java).apply {
            action = WledSyncService.ACTION_START
            putExtra(WledSyncService.EXTRA_STREAM_URL, streamUrl)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopSyncService() {
        val intent = Intent(this, WledSyncService::class.java).apply {
            action = WledSyncService.ACTION_STOP
        }
        startService(intent)
    }

    private fun togglePlayback() {
        startService(Intent(this, WledSyncService::class.java).apply {
            action = WledSyncService.ACTION_PLAY_PAUSE
        })
    }

    private fun seekTo(position: Long) {
        startService(Intent(this, WledSyncService::class.java).apply {
            action = WledSyncService.ACTION_SEEK
            putExtra(WledSyncService.EXTRA_SEEK_POSITION, position)
        })
    }
}

@Composable
fun WledSyncTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF7F5AF0),
        secondary = Color(0xFF2CB67D),
        background = Color(0xFF0F1115),
        surface = Color(0xFF191D24),
        onBackground = Color(0xFFE4E4E7),
        onSurface = Color(0xFFE4E4E7)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    prefsManager: PreferencesManager,
    onStart: (String) -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    val config by prefsManager.configFlow.collectAsState(initial = WledConfig())

    val isRunning by WledSyncService.isRunning.collectAsState()
    val isConnected by WledSyncService.isConnectedToSource.collectAsState()
    val bands by WledSyncService.latestBands.collectAsState()
    val appLogs by WledSyncService.appLogs.collectAsState()
    val position by WledSyncService.playbackPosition.collectAsState()
    val duration by WledSyncService.playbackDuration.collectAsState()
    val playing by WledSyncService.isPlaying.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var currentPlayingTitle by remember { mutableStateOf("No song selected") }
    var lastStreamUrl by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val musicRepo = remember { YouTubeMusicRepository(context) }
    val streamExtractor = remember { YouTubeStreamExtractor(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            "WLED Sync - YouTube Music",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        StatusCard(isRunning = isRunning, isConnected = isConnected)
        PlaybackControlsCard(
            isRunning = isRunning,
            nowPlayingTitle = currentPlayingTitle,
            position = position,
            duration = duration,
            playing = playing,
            onSeek = onSeek,
            onPlayPause = onPlayPause,
            onStop = {
                onStop()
                currentPlayingTitle = "Playback stopped"
            }
        )

        // Search Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Search YouTube Music", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Song or Artist") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (searchQuery.isNotBlank()) {
                                isSearching = true
                                scope.launch {
                                    searchResults = musicRepo.searchSongs(searchQuery)
                                    isSearching = false
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(if (isSearching) "..." else "Search")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Search Results List
                searchResults.forEach { song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1)
                            Text(song.artist, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                currentPlayingTitle = "${song.title} - ${song.artist}"
                                scope.launch {
                                    val streamUrl = streamExtractor.getStreamUrl(song.videoId)
                                    if (streamUrl != null) {
                                        lastStreamUrl = streamUrl
                                        onStart(streamUrl)
                                    }
                                }
                            }
                        ) {
                            Text("Sync & Play")
                        }
                    }
                }
            }
        }

        VisualizerPreviewCard(bands = bands)
        LogsCard(logs = appLogs)

        ConfigCard(
            config = config,
            onIpChange = { scope.launch { prefsManager.setIpAddress(it) } },
            onPortChange = { scope.launch { prefsManager.setPort(it) } },
            onSrPortChange = { scope.launch { prefsManager.setSrPort(it) } },
            onLedCountChange = { scope.launch { prefsManager.setLedCount(it) } }
        )

        SyncModeCard(
            syncMode = config.syncMode,
            onSyncModeSelected = { scope.launch { prefsManager.setSyncMode(it) } }
        )

        SensitivityCard(
            sensitivity = config.sensitivity,
            onChange = { scope.launch { prefsManager.setSensitivity(it) } }
        )

        DelayCard(
            delayMs = config.delayMs,
            onChange = { scope.launch { prefsManager.setDelayMs(it) } }
        )

        FrequencyBandCard(
            selected = config.frequencyBand,
            onSelected = { scope.launch { prefsManager.setFrequencyBand(it) } }
        )

        FftScaleCard(
            selected = config.fftScale,
            onSelected = { scope.launch { prefsManager.setFftScale(it) } }
        )

        if (config.syncMode == SyncMode.LOCAL_EFFECTS) {
            ModeSelectorCard(
                selectedMode = config.mode,
                onModeSelected = { scope.launch { prefsManager.setMode(it) } }
            )

            BrightnessCard(
                brightness = config.brightness,
                onChange = { scope.launch { prefsManager.setBrightness(it) } }
            )
        }

        SyncToggleButton(
            isRunning = isRunning,
            enabled = isRunning || lastStreamUrl != null,
            onToggle = {
                if (isRunning) {
                    onStop()
                    currentPlayingTitle = "Playback stopped"
                } else {
                    lastStreamUrl?.let { onStart(it) }
                }
            }
        )

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
fun SyncToggleButton(
    isRunning: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    Button(
        onClick = onToggle,
        enabled = enabled,
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isRunning) Color(0xFFE5484D) else MaterialTheme.colorScheme.primary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
    ) {
        Icon(
            imageVector = if (isRunning) Icons.Filled.Stop else Icons.Default.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (isRunning) "Stop Sync" else "Start Sync",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun StatusCard(isRunning: Boolean, isConnected: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dotColor = when {
                isRunning && isConnected -> Color(0xFF2CB67D)
                isRunning -> Color(0xFFE8B72E)
                else -> Color(0xFF5C5F66)
            }
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = if (isRunning) pulseAlpha else 1f))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = if (!isRunning) "Sync stopped" else "Streaming YouTube Music",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "ESP32 UDP Stream Active",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
fun PlaybackControlsCard(
    isRunning: Boolean,
    nowPlayingTitle: String,
    position: Long,
    duration: Long,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isRunning)
                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            else
                MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {

            if (isRunning) {
                Text("Now Streaming", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(nowPlayingTitle, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(12.dp))

            Slider(
                value = position.toFloat(),
                onValueChange = { value -> onSeek(value.toLong()) },
                valueRange = 0f..maxOf(duration.toFloat(), 1f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(position), fontSize = 12.sp)
                Text(formatTime(duration), fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = onPlayPause) {
                    Icon(
                        imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                }

                if (isRunning) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D))
                    ) {
                        Icon(imageVector = Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop Sync")
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

@Composable
fun VisualizerPreviewCard(bands: AudioBands) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val bars = if (bands.waveform.isNotEmpty()) bands.waveform.toList() else List(32) { 0.08f }
            bars.take(32).forEach { level ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(fraction = level.coerceIn(0.02f, 1f))
                        .background(
                            Color(0xFF7F5AF0).copy(alpha = 0.4f + level * 0.6f),
                            RoundedCornerShape(2.dp)
                        )
                )
            }
        }
    }
}

@Composable
fun LogsCard(logs: String) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Live App Logs", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .background(Color(0xFF0F1115), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = logs,
                    color = Color(0xFF2CB67D),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigCard(
    config: WledConfig,
    onIpChange: (String) -> Unit,
    onPortChange: (Int) -> Unit,
    onSrPortChange: (Int) -> Unit,
    onLedCountChange: (Int) -> Unit
) {
    var ipText by remember(config.ipAddress) { mutableStateOf(config.ipAddress) }
    var portText by remember(config.port) { mutableStateOf(config.port.toString()) }
    var srPortText by remember(config.srPort) { mutableStateOf(config.srPort.toString()) }
    var ledText by remember(config.ledCount) { mutableStateOf(config.ledCount.toString()) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("ESP32 Configuration", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ipText,
                    onValueChange = {
                        ipText = it
                        onIpChange(it)
                    },
                    label = { Text("IP Address") },
                    singleLine = true,
                    modifier = Modifier.weight(2f)
                )

                OutlinedTextField(
                    value = portText,
                    onValueChange = {
                        portText = it
                        it.toIntOrNull()?.let { p -> onPortChange(p) }
                    },
                    label = { Text("LED Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (config.syncMode == SyncMode.WLED_SR_SERVER) {
                OutlinedTextField(
                    value = srPortText,
                    onValueChange = {
                        srPortText = it
                        it.toIntOrNull()?.let { p -> onSrPortChange(p) }
                    },
                    label = { Text("SR Audio Sync Port (default 11988)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            OutlinedTextField(
                value = ledText,
                onValueChange = {
                    ledText = it
                    it.toIntOrNull()?.let { c -> onLedCountChange(c) }
                },
                label = { Text("LED Count") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncModeCard(
    syncMode: SyncMode,
    onSyncModeSelected: (SyncMode) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Sync Mode", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (syncMode == SyncMode.LOCAL_EFFECTS)
                    "App renders LED effects and streams raw pixel frames"
                else
                    "ESP32's own WLED-SR firmware renders effects from streamed audio data",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = syncMode == SyncMode.LOCAL_EFFECTS,
                    onClick = { onSyncModeSelected(SyncMode.LOCAL_EFFECTS) },
                    label = { Text("Local App Effects") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
                FilterChip(
                    selected = syncMode == SyncMode.WLED_SR_SERVER,
                    onClick = { onSyncModeSelected(SyncMode.WLED_SR_SERVER) },
                    label = { Text("WLED-SR Server") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }
    }
}

@Composable
fun ModeSelectorCard(
    selectedMode: VisualizerMode,
    onModeSelected: (VisualizerMode) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Mode", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip("Bass", selectedMode == VisualizerMode.BASS_PULSE) {
                    onModeSelected(VisualizerMode.BASS_PULSE)
                }
                ModeChip("Center", selectedMode == VisualizerMode.CENTER_OUT) {
                    onModeSelected(VisualizerMode.CENTER_OUT)
                }
                ModeChip("VU", selectedMode == VisualizerMode.VU_METER) {
                    onModeSelected(VisualizerMode.VU_METER)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip("DualVU", selectedMode == VisualizerMode.DUAL_VU) {
                    onModeSelected(VisualizerMode.DUAL_VU)
                }
                ModeChip("Wave", selectedMode == VisualizerMode.ENERGY_WAVE) {
                    onModeSelected(VisualizerMode.ENERGY_WAVE)
                }
                ModeChip("Comet", selectedMode == VisualizerMode.COMET) {
                    onModeSelected(VisualizerMode.COMET)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip("Rainbow", selectedMode == VisualizerMode.RAINBOW_FLOW) {
                    onModeSelected(VisualizerMode.RAINBOW_FLOW)
                }
                ModeChip("Strobe", selectedMode == VisualizerMode.SOLID_STROBE) {
                    onModeSelected(VisualizerMode.SOLID_STROBE)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeChip("Magnitude", selectedMode == VisualizerMode.MAGNITUDE) {
                    onModeSelected(VisualizerMode.MAGNITUDE)
                }
                ModeChip("Power", selectedMode == VisualizerMode.POWER) {
                    onModeSelected(VisualizerMode.POWER)
                }
                ModeChip("Decay Strobe", selectedMode == VisualizerMode.DECAY_STROBE) {
                    onModeSelected(VisualizerMode.DECAY_STROBE)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = Color.White
        )
    )
}

@Composable
fun SensitivityCard(sensitivity: Float, onChange: (Float) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "Sensitivity: ${String.format("%.1fx", sensitivity)}",
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Slider(
                value = sensitivity,
                onValueChange = onChange,
                valueRange = 0.5f..5f
            )
        }
    }
}

@Composable
fun DelayCard(delayMs: Int, onChange: (Int) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Delay: ${delayMs} ms", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Slider(
                value = delayMs.toFloat(),
                onValueChange = { onChange(it.toInt()) },
                valueRange = 0f..5000f
            )
            Text(
                "Use this to match LED response to a Bluetooth speaker's own latency.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrequencyBandCard(selected: FrequencyBand, onSelected: (FrequencyBand) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Audio Band", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("Full", selected == FrequencyBand.FULL) { onSelected(FrequencyBand.FULL) }
                ModeChip("Low", selected == FrequencyBand.LOW) { onSelected(FrequencyBand.LOW) }
                ModeChip("Mid", selected == FrequencyBand.MID) { onSelected(FrequencyBand.MID) }
                ModeChip("High", selected == FrequencyBand.HIGH) { onSelected(FrequencyBand.HIGH) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FftScaleCard(selected: FftScaleMode, onSelected: (FftScaleMode) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("FFT Scale", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("Linear", selected == FftScaleMode.LINEAR) { onSelected(FftScaleMode.LINEAR) }
                ModeChip("Log", selected == FftScaleMode.LOGARITHMIC) { onSelected(FftScaleMode.LOGARITHMIC) }
                ModeChip("Sqrt", selected == FftScaleMode.SQRT) { onSelected(FftScaleMode.SQRT) }
            }
        }
    }
}

@Composable
fun BrightnessCard(brightness: Float, onChange: (Float) -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Brightness", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Slider(
                value = brightness,
                onValueChange = onChange,
                valueRange = 0.1f..1f
            )
        }
    }
}