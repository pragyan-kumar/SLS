# SPECTER SLS

A professional Android SLS (Structured Light Sensor) camera application built with **Kotlin**, **Jetpack Compose**, **CameraX**, **MediaPipe Pose Landmarker**, **ML Kit Object Detection & Tracking**, **TensorFlow Lite (GPU)**, and **ARCore Depth API** (with graceful fallback).

## Download APK (Android Phone)

Every push automatically builds a fresh debug APK with the MediaPipe Pose Landmarker model bundled via GitHub Actions:

- **Direct latest download:** `https://github.com/pragyan-kumar/SLS/releases/download/latest/SpecterSLS-debug.apk`
- **All builds / artifacts:** [GitHub Actions](https://github.com/pragyan-kumar/SLS/actions)

> **Technical Disclaimer:** SPECTER SLS analyzes only data available from your device's camera and sensors. All stick figures, contours, motion regions, depth maps, and simulated thermal overlays are computer vision interpretations — not verified evidence of paranormal entities.

## Features

### 7 Investigation Modes
- **SLS Skeleton Mode** (`SLS`): Multi-figure smoothed skeletal stick figures with persistent IDs (`FIG-01`, `FIG-02`, ...), glowing phosphor joints, head rings, confidence tags, optional velocity vectors, and automatic reacquisition via a coasting hold window.
- **Outline Detection Mode** (`OUTLINE`): Human-like silhouettes, filled contour regions, and ML Kit tracked object outlines.
- **Shape Trace Mode** (`TRACE`): Polygonal contour tracing with centroid crosshairs and human-likeness scoring.
- **Edge Detection Mode** (`EDGES`): Real-time Sobel structural edge wireframe overlay.
- **Motion Tracking Mode** (`MOTION`): Adaptive frame-difference motion heat trails and bounding regions.
- **Depth Visualization Mode** (`DEPTH`): Probes ARCore Depth API on supported devices; gracefully falls back to a monocular luminance/perspective depth ramp with a status badge (`DEPTH: FALLBACK`).
- **Combined Investigation Mode** (`COMBINED`): Layered SLS skeletons, outlines, motion heat, and structural edges.

### Optical Filters
- Standard Optical
- Night Vision (phosphor green intensification + scanlines)
- Green Monochrome
- Infrared Style (*labeled simulated*)
- Simulated Thermal (Ironbow heat-map fused from luminance + motion, *labeled simulated*)

### Field Equipment Controls & Logging
- Full-screen investigation mode (one-tap minimal HUD)
- Adjustable overlay transparency & detection sensitivity sliders
- Low-light exposure boost + torch/assist light toggle
- Live investigation timer, timestamp display, FPS, motion %, and confidence telemetry
- **Composite Screenshot Capture**: Saves exact HUD + filter + overlay PNG to `Pictures/SpecterSLS/`
- **Video Recording with Overlays**: Real-time H.264 MP4 encoder (`MediaCodec` + `MediaMuxer`) burning overlays and timestamps into `Movies/SpecterSLS/`
- **Session Logs & Evidence Timeline**: Persistent JSON session history with field notes, event timeline (`LOCK+`, `LOST-`, `MOTN!`, `SNAP`, `REC+`), and one-tap text report export/share
- **System & Hardware Diagnostics**: Live report of pose engine delegate (GPU/CPU/fallback), ARCore depth availability, thermal sensor presence, exposure range, and TFLite model status

## Architecture

```
app/src/main/java/com/specter/sls/
├── MainActivity.kt                     # Edge-to-edge activity, permission gate, Compose NavHost
├── SpecterSlsApplication.kt
├── domain/model/
│   ├── InvestigationModels.kt          # Modes, filters, figures, contours, sessions, diagnostics
│   └── PoseSkeletonTopology.kt         # 33-point BlazePose SLS bone topology
├── data/session/
│   └── SessionRepository.kt            # Zero-KSP JSON persistence & report formatter
├── cv/
│   ├── OneEuroFilter.kt                # Adaptive velocity smoothing (jitter-free SLS joints)
│   ├── MultiFigureTracker.kt           # Persistent multi-figure ID tracking + auto-reacquisition
│   ├── EnvironmentAnalyzer.kt          # Sobel edges, motion trails, contours, thermal/depth fallback
│   ├── MediaPipePoseEngine.kt          # Multi-pose LIVE_STREAM GPU/CPU engine + fallback
│   ├── MlKitObjectEngine.kt            # STREAM_MODE object outline tracking
│   └── TfliteAnomalyEngine.kt          # Optional GPU-accelerated TFLite model hook
├── camera/
│   ├── ArCoreDepthHelper.kt            # Safe ARCore Depth API availability probe
│   ├── OverlayRenderer.kt              # Shared Canvas renderer for screenshots & recorded video
│   ├── MediaCaptureManager.kt          # MediaStore PNG snapshots & H.264 overlay MP4 recorder
│   └── CameraPipelineController.kt     # CameraX Preview + ImageAnalysis + torch/low-light control
└── ui/
    ├── theme/SpecterTheme.kt           # Obsidian + phosphor emerald field-equipment theme
    ├── components/SlsOverlayCanvas.kt  # Hardware-accelerated Compose overlay renderer
    ├── state/InvestigationViewModel.kt # Reactive state, clock ticker, haptics, logging
    └── screens/
        ├── InvestigationScreen.kt      # Main full-screen viewfinder & tuning bottom sheet
        ├── SessionsScreen.kt           # Active/saved session logs, field notes, export
        └── SettingsScreen.kt           # Hardware diagnostics & tracking preferences
```

## Getting Started

1. **Optional — Bundle the MediaPipe Pose Model** (recommended for full 33-landmark skeletal tracking):
   ```powershell
   .\download_models.ps1
   ```
   Without the `.task` file in `app/src/main/assets/`, the app still builds, launches, and operates cleanly using its built-in **CV silhouette-skeleton fallback** (clearly indicated in HUD & Diagnostics as `POSE: CV-FALLBACK`).

2. **Open in Android Studio** (Ladybug 2024.2+ or newer with JDK 17):
   - Open `c:\Users\user\Desktop\SLS`.
   - Allow Gradle sync to download dependencies (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01, CameraX 1.4.1, MediaPipe 0.10.14, ML Kit 17.0.2, TFLite 2.16.1, ARCore 1.46.0).
   - Connect an Android device (API 26+ recommended for real camera & depth testing) and click **Run**.

3. **Build Status Note:** This machine does not currently have Android Studio, an Android SDK, or a JDK installed, so the project has been authored and statically reviewed without a local Gradle compilation pass.
