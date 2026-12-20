# Downloads the official MediaPipe Pose Landmarker model into app/src/main/assets/
$ErrorActionPreference = "Stop"
$assetsDir = Join-Path $PSScriptRoot "app\src\main\assets"
New-Item -ItemType Directory -Force -Path $assetsDir | Out-Null

$liteUrl = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task"
$liteOut = Join-Path $assetsDir "pose_landmarker_lite.task"

Write-Host "Downloading MediaPipe pose_landmarker_lite.task ..."
Invoke-WebRequest -Uri $liteUrl -OutFile $liteOut
Write-Host "Saved to $liteOut"
Write-Host "Optional: For higher accuracy on flagship devices, place pose_landmarker_full.task in $assetsDir."
