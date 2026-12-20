package com.specter.sls.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.specter.sls.domain.model.AnalysisFrameResult
import com.specter.sls.domain.model.InvestigationMode
import com.specter.sls.domain.model.InvestigationSettings
import com.specter.sls.domain.model.VisualFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles media capture with burned-in SLS overlays:
 * 1. Full composited PNG screenshots -> `Pictures/SpecterSLS/`
 * 2. Real-time H.264 MP4 video recording with overlays -> `Movies/SpecterSLS/`
 */
class MediaCaptureManager(private val context: Context) {

    private val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    private var mediaCodec: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var trackIndex: Int = -1
    private var muxerStarted: Boolean = false
    private var tempOutputFile: File? = null
    private var recordStartNs: Long = 0L
    private var videoWidth = 720
    private var videoHeight = 1280

    val isRecording = AtomicBoolean(false)

    suspend fun captureScreenshot(
        cameraBitmap: Bitmap?,
        analysis: AnalysisFrameResult,
        mode: InvestigationMode,
        filter: VisualFilter,
        settings: InvestigationSettings,
        sessionTimerLabel: String
    ): Uri? = withContext(Dispatchers.IO) {
        try {
            val outW = (cameraBitmap?.width ?: 1080).coerceIn(720, 1440)
            val outH = (cameraBitmap?.height ?: 1920).coerceIn(720, 1920)
            val composite = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(composite)
            OverlayRenderer.renderCompositeFrame(
                targetCanvas = canvas,
                width = outW,
                height = outH,
                cameraBitmap = cameraBitmap,
                analysis = analysis,
                mode = mode,
                filter = filter,
                settings = settings,
                sessionTimerLabel = sessionTimerLabel,
                isRecording = isRecording.get()
            )

            val fileName = "SPECTER_SLS_${fileStamp.format(Date())}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SpecterSLS")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    composite.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            }
            composite.recycle()
            uri
        } catch (t: Throwable) {
            Log.e(TAG, "Screenshot capture failed: ${t.message}", t)
            null
        }
    }

    fun startRecording(width: Int = 720, height: Int = 1280): Boolean {
        if (isRecording.get()) return true
        return try {
            // Ensure even dimensions required by H.264 encoders
            videoWidth = (width / 2) * 2
            videoHeight = (height / 2) * 2
            val outFile = File(context.cacheDir, "specter_rec_${fileStamp.format(Date())}.mp4")
            tempOutputFile = outFile

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, videoWidth, videoHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()

            mediaCodec = codec
            mediaMuxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            trackIndex = -1
            muxerStarted = false
            recordStartNs = System.nanoTime()
            isRecording.set(true)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start overlay video recording: ${t.message}", t)
            cleanupEncoder()
            false
        }
    }

    fun submitRecordingFrame(
        cameraBitmap: Bitmap?,
        analysis: AnalysisFrameResult,
        mode: InvestigationMode,
        filter: VisualFilter,
        settings: InvestigationSettings,
        sessionTimerLabel: String
    ) {
        if (!isRecording.get()) return
        val surface = inputSurface ?: return
        try {
            val canvas = surface.lockCanvas(null)
            try {
                OverlayRenderer.renderCompositeFrame(
                    targetCanvas = canvas,
                    width = videoWidth,
                    height = videoHeight,
                    cameraBitmap = cameraBitmap,
                    analysis = analysis,
                    mode = mode,
                    filter = filter,
                    settings = settings,
                    sessionTimerLabel = sessionTimerLabel,
                    isRecording = true
                )
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            drainEncoder(endOfStream = false)
        } catch (t: Throwable) {
            Log.w(TAG, "Frame encode skipped: ${t.message}")
        }
    }

    suspend fun stopRecording(): Uri? = withContext(Dispatchers.IO) {
        if (!isRecording.compareAndSet(true, false)) return@withContext null
        try {
            runCatching { mediaCodec?.signalEndOfInputStream() }
            drainEncoder(endOfStream = true)
            val file = tempOutputFile
            cleanupEncoder()
            if (file != null && file.exists() && file.length() > 0L) {
                val uri = exportVideoToMediaStore(file)
                file.delete()
                uri
            } else null
        } catch (t: Throwable) {
            Log.e(TAG, "Stop recording error: ${t.message}", t)
            cleanupEncoder()
            null
        }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val codec = mediaCodec ?: return
        val muxer = mediaMuxer ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val timeoutUs = if (endOfStream) 10_000L else 0L

        while (true) {
            val status = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                status >= 0 -> {
                    val encodedData = codec.getOutputBuffer(status)
                    if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        bufferInfo.presentationTimeUs =
                            ((System.nanoTime() - recordStartNs) / 1000L).coerceAtLeast(0L)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun exportVideoToMediaStore(sourceFile: File): Uri? {
        val fileName = "SPECTER_SLS_${fileStamp.format(Date())}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/SpecterSLS")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            sourceFile.inputStream().use { inp -> inp.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    private fun cleanupEncoder() {
        runCatching { mediaCodec?.stop() }
        runCatching { mediaCodec?.release() }
        runCatching { inputSurface?.release() }
        runCatching { if (muxerStarted) mediaMuxer?.stop() }
        runCatching { mediaMuxer?.release() }
        mediaCodec = null
        mediaMuxer = null
        inputSurface = null
        muxerStarted = false
        trackIndex = -1
    }

    companion object {
        private const val TAG = "MediaCaptureManager"
    }
}
