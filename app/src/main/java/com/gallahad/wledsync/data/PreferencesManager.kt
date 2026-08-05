package com.gallahad.wledsync.data
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
private val Context.dataStore by preferencesDataStore(name = "wled_settings")
enum class VisualizerMode {
    BASS_PULSE,
    CENTER_OUT,
    VU_METER,
    DUAL_VU,
    ENERGY_WAVE,
    COMET,
    RAINBOW_FLOW,
    SOLID_STROBE,
    MAGNITUDE,
    POWER,
    DECAY_STROBE
}

enum class FrequencyBand {
    FULL,
    LOW,
    MID,
    HIGH
}

enum class FftScaleMode {
    LINEAR,
    LOGARITHMIC,
    SQRT
}

/**
 * Mode A (LOCAL_EFFECTS): app computes LED frames on-device (VisualizerEffects)
 *   and streams raw RGB via the WLED DRGB UDP protocol on [WledConfig.port].
 * Mode B (WLED_SR_SERVER): app streams a WLED-SR "audio sync" packet (v2) on
 *   [WledConfig.srPort] and lets the ESP32's own WLED-SR firmware render effects.
 */
enum class SyncMode {
    LOCAL_EFFECTS,
    WLED_SR_SERVER
}
data class WledConfig(
    val ipAddress: String = "192.168.1.53",
    val port: Int = 21324,
    val srPort: Int = 11988,
    val ledCount: Int = 60,
    val mode: VisualizerMode = VisualizerMode.BASS_PULSE,
    val syncMode: SyncMode = SyncMode.LOCAL_EFFECTS,
    val brightness: Float = 1.0f,

    // DSP chain additions
    val sensitivity: Float = 1.5f,
    val delayMs: Int = 0,
    val frequencyBand: FrequencyBand = FrequencyBand.FULL,
    val fftScale: FftScaleMode = FftScaleMode.LOGARITHMIC
)
class PreferencesManager(private val context: Context) {
    private object Keys {
        val IP = stringPreferencesKey("ip_address")
        val PORT = intPreferencesKey("port")
        val SR_PORT = intPreferencesKey("sr_port")
        val LED_COUNT = intPreferencesKey("led_count")
        val MODE = stringPreferencesKey("mode")
        val SYNC_MODE = stringPreferencesKey("sync_mode")
        val BRIGHTNESS = floatPreferencesKey("brightness")

        val SENSITIVITY = floatPreferencesKey("sensitivity")
        val DELAY_MS = intPreferencesKey("delay_ms")
        val FREQ_BAND = stringPreferencesKey("freq_band")
        val FFT_SCALE = stringPreferencesKey("fft_scale")
    }
    val configFlow: Flow<WledConfig> = context.dataStore.data.map { prefs: Preferences ->
        WledConfig(
            ipAddress = prefs[Keys.IP] ?: "192.168.1.53",
            port = prefs[Keys.PORT] ?: 21324,
            srPort = prefs[Keys.SR_PORT] ?: 11988,
            ledCount = prefs[Keys.LED_COUNT] ?: 60,
            mode = runCatching {
                VisualizerMode.valueOf(
                    prefs[Keys.MODE] ?: VisualizerMode.BASS_PULSE.name
                )
            }.getOrDefault(VisualizerMode.BASS_PULSE),
            syncMode = runCatching {
                SyncMode.valueOf(
                    prefs[Keys.SYNC_MODE] ?: SyncMode.LOCAL_EFFECTS.name
                )
            }.getOrDefault(SyncMode.LOCAL_EFFECTS),
            brightness = prefs[Keys.BRIGHTNESS] ?: 1.0f,

            sensitivity = prefs[Keys.SENSITIVITY] ?: 1.5f,
            delayMs = prefs[Keys.DELAY_MS] ?: 0,
            frequencyBand = runCatching {
                FrequencyBand.valueOf(prefs[Keys.FREQ_BAND] ?: FrequencyBand.FULL.name)
            }.getOrDefault(FrequencyBand.FULL),
            fftScale = runCatching {
                FftScaleMode.valueOf(prefs[Keys.FFT_SCALE] ?: FftScaleMode.LOGARITHMIC.name)
            }.getOrDefault(FftScaleMode.LOGARITHMIC)
        )
    }
    suspend fun setIpAddress(ip: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.IP] = ip
        }
    }
    suspend fun setPort(port: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PORT] = port.coerceIn(1, 65535)
        }
    }
    suspend fun setSrPort(port: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SR_PORT] = port.coerceIn(1, 65535)
        }
    }
    suspend fun setLedCount(count: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LED_COUNT] = count.coerceIn(1, 1500)
        }
    }
    suspend fun setMode(mode: VisualizerMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MODE] = mode.name
        }
    }
    suspend fun setSyncMode(mode: SyncMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYNC_MODE] = mode.name
        }
    }
    suspend fun setBrightness(value: Float) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BRIGHTNESS] = value.coerceIn(0.1f, 1.0f)
        }
    }

    suspend fun setSensitivity(value: Float) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SENSITIVITY] = value.coerceIn(0.5f, 5f)
        }
    }

    suspend fun setDelayMs(value: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DELAY_MS] = value.coerceIn(0, 5000)
        }
    }

    suspend fun setFrequencyBand(band: FrequencyBand) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FREQ_BAND] = band.name
        }
    }

    suspend fun setFftScale(mode: FftScaleMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FFT_SCALE] = mode.name
        }
    }
}