package com.hreinsson.audiomaxxer.dsp

/** AutoEq (github.com/jaakkopasanen/AutoEq) catalogue and preset parsing. */
object AutoEq {
    const val RESULTS_BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
    const val INDEX_URL = RESULTS_BASE + "INDEX.md"

    data class Entry(
        val name: String,
        /** e.g. "oratory1990" or "crinacle on 711". */
        val source: String,
        /** Percent-encoded path relative to results/. */
        val path: String,
    ) {
        val id: String get() = path

        /** URL of "<name> ParametricEQ.txt". */
        val parametricUrl: String?
            get() {
                val last = path.split('/').lastOrNull { it.isNotEmpty() } ?: return null
                return "$RESULTS_BASE$path/$last%20ParametricEQ.txt"
            }
    }

    /** Parses results/INDEX.md lines like `- [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990`. */
    fun parseIndex(text: String): List<Entry> {
        val out = ArrayList<Entry>()
        for (line in text.lineSequence()) {
            if (!line.startsWith("- [")) continue
            // The name may contain ']' or ')': split on the "](./" that starts the link.
            val mid = line.indexOf("](./")
            if (mid < 0) continue
            val name = line.substring(3, mid)
            val rest = line.substring(mid + 4)
            val close = rest.lastIndexOf(") by ")
            if (close < 0) continue
            val path = rest.substring(0, close)
            val source = rest.substring(close + 5).trim()
            out += Entry(name, source, path)
        }
        return out
    }

    data class Parsed(val preampDB: Double, val bands: List<EQBand>)

    /** Parses Equalizer APO "ParametricEQ.txt". */
    fun parseParametric(text: String): Parsed {
        var preamp = 0.0
        val bands = ArrayList<EQBand>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.lowercase().startsWith("preamp:")) {
                line.drop(7).trim().split(' ').firstOrNull()?.toDoubleOrNull()?.let { preamp = it }
                continue
            }
            if (!line.lowercase().startsWith("filter")) continue
            val tokens = line.split(' ').filter { it.isNotEmpty() }
            val onIdx = tokens.indexOfFirst { it == "ON" || it == "OFF" }
            if (onIdx < 0 || onIdx + 1 >= tokens.size) continue
            val enabled = tokens[onIdx] == "ON"
            val type = when (tokens[onIdx + 1].uppercase()) {
                "PK", "PEQ" -> FilterType.PEAK
                "LSC", "LS", "LSQ" -> FilterType.LOW_SHELF
                "HSC", "HS", "HSQ" -> FilterType.HIGH_SHELF
                "LPQ", "LP" -> FilterType.LOW_PASS
                "HPQ", "HP" -> FilterType.HIGH_PASS
                else -> continue
            }
            fun value(key: String): Double? {
                val i = tokens.indexOf(key)
                return if (i >= 0 && i + 1 < tokens.size) tokens[i + 1].toDoubleOrNull() else null
            }
            val fc = value("Fc") ?: continue
            val gain = value("Gain") ?: 0.0
            val q = value("Q") ?: if (type == FilterType.PEAK) 1.0 else 0.707
            bands += EQBand(type = type, frequency = fc, gain = gain, q = q, enabled = enabled)
        }
        return Parsed(preamp, bands)
    }

    /** Every whitespace-separated term must appear in the name. */
    fun search(entries: List<Entry>, query: String, limit: Int = 200): List<Entry> {
        val terms = query.lowercase().split(' ').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return entries.take(limit)
        val out = ArrayList<Entry>()
        for (e in entries) {
            val n = e.name.lowercase()
            if (terms.all { n.contains(it) }) {
                out += e
                if (out.size >= limit) break
            }
        }
        return out
    }
}
