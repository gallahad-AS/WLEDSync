# WLED Sync - Android Audio Visualizer & WLED-SR Streaming App

**WLED Sync** is an advanced Android application built with Kotlin and Jetpack Compose that bridges your phone's media playback and microphone input with WLED-powered ESP32 hardware. It supports two distinct operational modes: rendering audio-reactive visualizer frames directly on your phone (Mode A) or acting as a high-performance audio streaming server for WLED Sound-Reactive firmware (Mode B).

---

## Features

* **Dual-Mode Architecture:**
* **Mode A (Local App Effects):** The app computes on-device LED frames using custom visualizer algorithms and streams raw RGB data over UDP via the WLED DRGB protocol.
* **Mode B (WLED-SR Server Mode):** The app captures fast Fourier transform (FFT) frequency data and streams standard WLED-Sound-Reactive (v2) audio sync packets directly to the ESP32, letting the firmware's native sound-reactive effects handle the display.


* **In-App YouTube Music Search & Streaming:** Search for music tracks using a lightweight Jsoup HTML search engine, extract direct playable audio streams on-device via **Chaquopy** (`yt-dlp`), and pipe playback seamlessly into **ExoPlayer**.
* **Advanced DSP Chain:**
* Adjustable sensitivity multiplier ($0.5\times$ to $5\times$).
* Configurable signal delay (0–5000 ms) to match hardware or Bluetooth speaker latency.
* Frequency band isolation (Full, Low, Mid, High).
* FFT scaling modes (Linear, Logarithmic, Square Root).


* **Ported LEDFx Visualizer Effects:** Includes classic audio-reactive styles such as *Bass Pulse*, *Center-Out Pulse*, *VU Meter*, *Dual VU*, *Energy Wave*, *Comet Trail*, *Rainbow Flow*, *Solid Strobe*, *Magnitude*, *Power*, and *Decay Strobe*.
* **Background Service & Controls:** Runs reliably via a foreground media service (`WledSyncService`) with persistent notification controls, playback progress scrubbers, play/pause states, and live application logs.

---

## Project Structure

* **`com.gallahad.wledsync.audio`**: Contains audio capture components (`AudioAnalyzer`), color gradients (`Gradients`), port-mapped LEDFx visualizer algorithms (`PortedEffects`), core canvas/strip patterns (`VisualizerEffects`), and the 16-channel WLED-SR frequency mapper (`WledSrBandMapper`).
* **`com.gallahad.wledsync.data`**: Manages persistent configuration states using Jetpack DataStore (`PreferencesManager`) and defines configuration enums (`VisualizerMode`, `FrequencyBand`, `FftScaleMode`, `SyncMode`).
* **`com.gallahad.wledsync.net`**: Handles low-level network transmission via UDP (`WledUdpSender`) and packs WLED-SR v2 audio sync data frames (`WledSrPacket`).
* **`com.gallahad.wledsync.repository`**: Handles asynchronous YouTube search scraping (`YouTubeHtmlSearch`) and audio stream extraction bridges (`YtDlpChaquopyExecutor`).
* **`MainActivity.kt` & `WledSyncService.kt**`: The core Jetpack Compose user interface and foreground service orchestrator managing ExoPlayer sessions, audio visualizer callbacks, and hardware frame dispatching.

---

## Setup & Building

1. Clone or open the project in **Android Studio** (Koala or newer recommended with Kotlin 2.0+ and Jetpack Compose support).
2. Ensure the Android NDK and Python packages configured via **Chaquopy** (`yt-dlp`) are properly synced during Gradle build initialization.
3. Configure your ESP32's target IP address, LED count, and desired sync mode directly from the app interface cards.
4. Run the project on an Android device or emulator running **API 26 (Android 8.0) or higher**.
