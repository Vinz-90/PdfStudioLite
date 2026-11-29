package com.example.pdfstudiolite

import android.content.Context
import android.graphics.PointF
import org.json.JSONArray
import org.json.JSONObject

/** Private on-device saved handwritten signatures; no server, no cloud sync. */
data class StoredSignature(val name: String, val strokes: List<List<PointF>>)

object SignatureLibrary {
    private const val PREF = "pdf_studio_signatures"
    private const val KEY = "library_v1"
    private const val MAX_SAVED = 12

    fun list(context: Context): List<StoredSignature> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<StoredSignature>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val strokesJson = item.optJSONArray("strokes") ?: continue
                val strokes = mutableListOf<List<PointF>>()
                for (j in 0 until strokesJson.length()) {
                    val pointsJson = strokesJson.optJSONArray(j) ?: continue
                    val stroke = mutableListOf<PointF>()
                    for (k in 0 until pointsJson.length()) {
                        val pair = pointsJson.optJSONArray(k) ?: continue
                        if (pair.length() < 2) continue
                        stroke.add(PointF(pair.optDouble(0).toFloat().coerceIn(0f, 1f),
                            pair.optDouble(1).toFloat().coerceIn(0f, 1f)))
                    }
                    if (stroke.size > 1) strokes.add(stroke)
                }
                if (strokes.isNotEmpty()) result.add(
                    StoredSignature(item.optString("name", "Signature ${i + 1}"), strokes))
            }
            result
        } catch (_: Exception) { emptyList() }
    }

    fun add(context: Context, strokes: List<List<PointF>>): String {
        val existing = list(context)
        require(existing.size < MAX_SAVED) { "You can save up to $MAX_SAVED signatures. Delete one first." }
        require(strokes.isNotEmpty()) { "Draw a signature first" }
        val name = "Signature ${System.currentTimeMillis().toString().takeLast(6)}"
        put(context, existing + StoredSignature(name, strokes))
        return name
    }

    fun remove(context: Context, index: Int) {
        put(context, list(context).filterIndexed { i, _ -> i != index })
    }

    private fun put(context: Context, signatures: List<StoredSignature>) {
        val json = JSONArray()
        signatures.forEach { item ->
            val allStrokes = JSONArray()
            item.strokes.forEach { stroke ->
                val points = JSONArray()
                stroke.take(5000).forEach { p ->
                    points.put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))
                }
                allStrokes.put(points)
            }
            json.put(JSONObject().put("name", item.name).put("strokes", allStrokes))
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.toString()).apply()
    }
}
