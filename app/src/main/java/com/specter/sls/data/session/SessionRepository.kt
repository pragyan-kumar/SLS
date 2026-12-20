package com.specter.sls.data.session

import android.content.Context
import com.specter.sls.domain.model.InvestigationEvent
import com.specter.sls.domain.model.InvestigationSession
import com.specter.sls.domain.model.LogEventType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight, zero-annotation-processor JSON repository storing investigation sessions
 * under internal app storage (`filesDir/sessions/`).
 */
class SessionRepository(context: Context) {

    private val sessionsDir = File(context.filesDir, "sessions").apply { mkdirs() }

    suspend fun saveSession(session: InvestigationSession) = withContext(Dispatchers.IO) {
        val file = File(sessionsDir, "${session.id}.json")
        file.writeText(sessionToJson(session).toString(2))
    }

    suspend fun loadAllSessions(): List<InvestigationSession> = withContext(Dispatchers.IO) {
        val files = sessionsDir.listFiles { f -> f.extension == "json" } ?: return@withContext emptyList()
        files.mapNotNull { file ->
            runCatching { jsonToSession(JSONObject(file.readText())) }.getOrNull()
        }.sortedByDescending { it.startTimeMs }
    }

    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        File(sessionsDir, "$sessionId.json").delete()
    }

    fun formatSessionReport(session: InvestigationSession): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("SPECTER SLS — INVESTIGATION LOG")
        sb.appendLine("====================================")
        sb.appendLine("Session: ${session.title}")
        sb.appendLine("Location: ${session.location}")
        sb.appendLine("Start: ${fmt.format(Date(session.startTimeMs))}")
        session.endTimeMs?.let { sb.appendLine("End: ${fmt.format(Date(it))}") }
        sb.appendLine("Duration: ${formatDuration(session.durationMs)}")
        sb.appendLine("Peak Confidence: ${(session.peakConfidence * 100).toInt()}%")
        sb.appendLine("Figures Tracked: ${session.totalFiguresDetected}")
        sb.appendLine("Screenshots: ${session.screenshotsCount} | Videos: ${session.videosCount}")
        sb.appendLine("Depth Hardware: ${if (session.depthSupported) "ARCore Depth API" else "Fallback (none)"}")
        if (session.notes.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("FIELD NOTES:")
            sb.appendLine(session.notes)
        }
        sb.appendLine()
        sb.appendLine("EVENT TIMELINE (${session.events.size}):")
        session.events.forEach { ev ->
            val ts = fmt.format(Date(ev.timestampMs))
            val conf = ev.confidence?.let { " [${(it * 100).toInt()}%]" } ?: ""
            sb.appendLine("[$ts] ${ev.type.tag.padEnd(6)} ${ev.message}$conf")
        }
        sb.appendLine()
        sb.appendLine("DISCLAIMER: All detections represent computer vision interpretations of")
        sb.appendLine("camera and sensor data, not verified evidence of paranormal entities.")
        return sb.toString()
    }

    private fun sessionToJson(s: InvestigationSession): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("title", s.title)
        put("location", s.location)
        put("startTimeMs", s.startTimeMs)
        if (s.endTimeMs != null) put("endTimeMs", s.endTimeMs)
        put("peakConfidence", s.peakConfidence.toDouble())
        put("totalFiguresDetected", s.totalFiguresDetected)
        put("screenshotsCount", s.screenshotsCount)
        put("videosCount", s.videosCount)
        put("notes", s.notes)
        put("depthSupported", s.depthSupported)
        val arr = JSONArray()
        s.events.forEach { ev ->
            arr.put(JSONObject().apply {
                put("id", ev.id)
                put("timestampMs", ev.timestampMs)
                put("type", ev.type.name)
                put("message", ev.message)
                ev.confidence?.let { put("confidence", it.toDouble()) }
                ev.modeName?.let { put("modeName", it) }
                ev.mediaUri?.let { put("mediaUri", it) }
            })
        }
        put("events", arr)
    }

    private fun jsonToSession(obj: JSONObject): InvestigationSession {
        val eventsArr = obj.optJSONArray("events") ?: JSONArray()
        val events = buildList {
            for (i in 0 until eventsArr.length()) {
                val e = eventsArr.getJSONObject(i)
                add(
                    InvestigationEvent(
                        id = e.getString("id"),
                        timestampMs = e.getLong("timestampMs"),
                        type = runCatching { LogEventType.valueOf(e.getString("type")) }
                            .getOrDefault(LogEventType.USER_NOTE),
                        message = e.getString("message"),
                        confidence = if (e.has("confidence")) e.getDouble("confidence").toFloat() else null,
                        modeName = if (e.has("modeName")) e.getString("modeName") else null,
                        mediaUri = if (e.has("mediaUri")) e.getString("mediaUri") else null
                    )
                )
            }
        }
        return InvestigationSession(
            id = obj.getString("id"),
            title = obj.getString("title"),
            location = obj.optString("location", "Unspecified Site"),
            startTimeMs = obj.getLong("startTimeMs"),
            endTimeMs = if (obj.has("endTimeMs")) obj.getLong("endTimeMs") else null,
            peakConfidence = obj.optDouble("peakConfidence", 0.0).toFloat(),
            totalFiguresDetected = obj.optInt("totalFiguresDetected", 0),
            screenshotsCount = obj.optInt("screenshotsCount", 0),
            videosCount = obj.optInt("videosCount", 0),
            notes = obj.optString("notes", ""),
            depthSupported = obj.optBoolean("depthSupported", false),
            events = events
        )
    }

    companion object {
        fun formatDuration(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        }
    }
}
