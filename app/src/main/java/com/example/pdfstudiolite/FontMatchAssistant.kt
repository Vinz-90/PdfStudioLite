package com.example.pdfstudiolite

import android.content.Context
import android.graphics.Typeface
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** A privacy-preserving, rule-based font assistant (not a cloud AI model).
 * Only downloads fonts from the official google/fonts GitHub repository after user approval.
 * Stores the accompanying license with each TTF file. Does not download proprietary fonts.
 */
data class FontMatch(val detected: String, val suggested: String, val exactFamily: Boolean) {
    val description: String get() = if (exactFamily) "Open-license family-name match" else "Open-license substitute, not the original font"
}

object FontMatchAssistant {
    private val known = mapOf(
        "roboto" to "Roboto", "opensans" to "Open Sans", "lato" to "Lato",
        "montserrat" to "Montserrat", "inter" to "Inter", "poppins" to "Poppins",
        "notosans" to "Noto Sans", "notoserif" to "Noto Serif", "ubuntu" to "Ubuntu",
        "arimo" to "Arimo", "tinos" to "Tinos", "cousine" to "Cousine",
        "sourcesans3" to "Source Sans 3", "nunito" to "Nunito", "merriweather" to "Merriweather"
    )
    private fun compact(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    fun suggest(pdfFontName: String): FontMatch {
        val cleared = pdfFontName.substringAfter('+', pdfFontName).substringBefore(',')
            .replace(Regex("(?i)(-?(regular|bold|italic|oblique|medium|semibold|light|black))$"), "")
        val key = compact(cleared)
        known.entries.firstOrNull { (family, _) -> key.startsWith(family) }?.let { (_, display) ->
            return FontMatch(pdfFontName, display, true)
        }
        val replacement = when {
            key.contains("courier") || key.contains("mono") -> "Cousine"
            key.contains("times") || key.contains("serif") || key.contains("georgia") -> "Tinos"
            key.contains("arial") || key.contains("helvetica") || key.contains("liberationsans") -> "Arimo"
            key.contains("calibri") -> "Carlito"
            else -> "Arimo"
        }
        return FontMatch(pdfFontName, replacement, false)
    }

    fun cached(context: Context, family: String): File? {
        val cache = File(context.filesDir, "font_cache/${compact(family)}.ttf")
        return cache.takeIf { it.isFile && it.length() > 1000 }
    }

    /** Must run on a background thread after an explicit user download action. */
    fun downloadOpenFont(context: Context, family: String): File {
        val id = compact(family)
        require(id.matches(Regex("[a-z0-9]{3,40}"))) { "Invalid font family" }
        cached(context, family)?.let { return it }
        val dir = File(context.filesDir, "font_cache").apply { mkdirs() }
        // Do not fetch arbitrary URLs, including untrusted URLs read from a PDF.
        val root = "https://api.github.com/repos/google/fonts/contents"
        var entries: JSONArray? = null
        var category = ""
        for (location in listOf("ofl", "apache", "ufl")) {
            try {
                entries = JSONArray(readHttp("$root/$location/$id", 2_000_000).toString(Charsets.UTF_8))
                category = location
                break
            } catch (_: Exception) { /* continue through official Google Fonts license groups */ }
        }
        val contents = entries ?: error("The suggested font isn't available in Google Fonts")
        val available = (0 until contents.length()).map { contents.getJSONObject(it) }
        val licenses = available.filter {
            val n = it.optString("name").lowercase(Locale.ROOT)
            n == "ofl.txt" || n == "license.txt" || n == "ufl.txt" || n == "apache.txt"
        }
        val license = licenses.firstOrNull() ?: error("Font has no included license; download cancelled")
        val fonts = available.filter { it.optString("name").lowercase(Locale.ROOT).endsWith(".ttf") }
        val selected = fonts.firstOrNull { it.optString("name").contains("Regular", true) }
            ?: fonts.firstOrNull { it.optString("name").contains("wght", true) }
            ?: fonts.firstOrNull() ?: error("No TTF font file is available")
        fun checkedUrl(itemName: String): String {
            // Use a constructed official raw URL, not an API-provided arbitrary download URL.
            val encoded = java.net.URLEncoder.encode(itemName, "UTF-8").replace("+", "%20")
            return "https://raw.githubusercontent.com/google/fonts/main/$category/$id/$encoded"
        }
        val licenseBytes = readHttp(checkedUrl(license.getString("name")), 500_000)
        val fontBytes = readHttp(checkedUrl(selected.getString("name")), 15_000_000)
        require(fontBytes.size > 1000) { "Font download is incomplete" }
        val rawTag = String(fontBytes.copyOfRange(0, 4), Charsets.ISO_8859_1)
        require(rawTag == "\u0000\u0001\u0000\u0000" || rawTag == "true" || rawTag == "OTTO") {
            "Downloaded file is not a supported font"
        }
        val tmp = File(dir, "$id.part")
        try {
            tmp.writeBytes(fontBytes)
            Typeface.createFromFile(tmp) // validate on the device before committing
            val fontFile = File(dir, "$id.ttf")
            require(tmp.renameTo(fontFile)) { "Could not save font" }
            File(dir, "$id-license.txt").writeBytes(licenseBytes)
            return fontFile
        } finally { tmp.delete() }
    }

    private fun readHttp(address: String, limit: Int): ByteArray {
        val url = URL(address)
        require(url.protocol == "https" && url.host in setOf("api.github.com", "raw.githubusercontent.com"))
        val c = url.openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 12_000
            c.readTimeout = 18_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "PDF-Studio-Android-Font-Assistant")
            if (c.responseCode != 200) error("Font server returned HTTP ${c.responseCode}")
            val data = java.io.ByteArrayOutputStream()
            c.inputStream.use { stream ->
                val buffer = ByteArray(8_192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n == -1) break
                    if (data.size() + n > limit) error("Font download exceeds size limit")
                    data.write(buffer, 0, n)
                }
            }
            return data.toByteArray()
        } finally { c.disconnect() }
    }
}
