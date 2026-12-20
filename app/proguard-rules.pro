# Keep MediaPipe native bindings and model task classes
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }

# Keep TensorFlow Lite GPU / runtime
-keep class org.tensorflow.lite.** { *; }

# Keep ARCore optional classes
-keep class com.google.ar.core.** { *; }

# Keep ML Kit object detection
-keep class com.google.mlkit.** { *; }
