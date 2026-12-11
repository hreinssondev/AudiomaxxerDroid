package com.hreinsson.audiomaxxer.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hreinsson.audiomaxxer.dsp.AutoEq
import com.hreinsson.audiomaxxer.dsp.AutoEqSource
import com.hreinsson.audiomaxxer.dsp.EQLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Downloads and caches AutoEq's results index; fetches individual presets. */
object AutoEqCatalog {
    var entries by mutableStateOf(listOf<AutoEq.Entry>())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private const val WEEK_MS = 7L * 86_400_000

    /** Uses the cached index if it is less than a week old, else downloads it (stale cache when offline). */
    suspend fun load(context: Context, force: Boolean = false) {
        if (loading) return
        val cache = File(context.cacheDir, "autoeq-index.md")
        val age = if (cache.exists()) System.currentTimeMillis() - cache.lastModified() else Long.MAX_VALUE
        if (!force && entries.isEmpty() && age < WEEK_MS) {
            entries = withContext(Dispatchers.IO) { AutoEq.parseIndex(cache.readText()) }
            if (entries.isNotEmpty()) return
        }
        if (!force && entries.isNotEmpty() && age < WEEK_MS) return

        loading = true
        error = null
        try {
            val text = withContext(Dispatchers.IO) { fetch(AutoEq.INDEX_URL) }
            val parsed = withContext(Dispatchers.Default) { AutoEq.parseIndex(text) }
            if (parsed.isEmpty()) throw IOException("empty catalogue")
            entries = parsed
            withContext(Dispatchers.IO) { cache.writeText(text) }
        } catch (e: Exception) {
            if (entries.isEmpty() && cache.exists()) {
                entries = withContext(Dispatchers.IO) { AutoEq.parseIndex(cache.readText()) }
            }
            if (entries.isEmpty()) error = "Could not load the AutoEq catalogue: ${e.message}"
        } finally {
            loading = false
        }
    }

    suspend fun preset(entry: AutoEq.Entry): EQLayer {
        val url = entry.parametricUrl ?: throw IOException("bad path")
        val text = withContext(Dispatchers.IO) { fetch(url) }
        val parsed = AutoEq.parseParametric(text)
        if (parsed.bands.isEmpty()) throw IOException("no filters in the file")
        return EQLayer.autoEq(AutoEqSource(entry.name, entry.source, parsed.preampDB), parsed.bands)
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }
}
