package com.hreinsson.audiomaxxer.dsp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

fun newId(): String = UUID.randomUUID().toString()

/** Filter shapes. Serial names are what AutoEq / Equalizer APO files use. */
@Serializable
enum class FilterType(val label: String) {
    @SerialName("PK") PEAK("Peak"),
    @SerialName("LSC") LOW_SHELF("Low shelf"),
    @SerialName("HSC") HIGH_SHELF("High shelf"),
    @SerialName("LPQ") LOW_PASS("Low pass"),
    @SerialName("HPQ") HIGH_PASS("High pass");

    val hasGain: Boolean get() = this == PEAK || this == LOW_SHELF || this == HIGH_SHELF
}

@Serializable
data class EQBand(
    val id: String = newId(),
    val type: FilterType,
    val frequency: Double,
    val gain: Double,
    val q: Double,
    val enabled: Boolean = true,
) {
    companion object {
        val frequencyRange = 20.0..20000.0
        val gainRange = -15.0..15.0
        val qRange = 0.1..10.0
    }
}

// ---- Layers ----

@Serializable
enum class LayerKind(val label: String) {
    @SerialName("parametric") PARAMETRIC("Parametric"),
    @SerialName("graphic10") GRAPHIC10("10-band"),
    @SerialName("graphic32") GRAPHIC32("32-band"),
    @SerialName("autoEq") AUTO_EQ("AutoEq"),
    @SerialName("crossfeed") CROSSFEED("Crossfeed");

    val isGraphic: Boolean get() = this == GRAPHIC10 || this == GRAPHIC32

    /** Band centres of a graphic layer. */
    val graphicFrequencies: List<Double>
        get() = when (this) {
            GRAPHIC10 -> listOf(32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
            GRAPHIC32 -> (0 until 32).map { 20 * 1000.0.pow(it / 31.0) }
            else -> emptyList()
        }

    /** One octave (10-band), 1/3.1 octave (32-band, 20 Hz–20 kHz). */
    val graphicQ: Double
        get() = when (this) {
            GRAPHIC10 -> 1.41
            GRAPHIC32 -> {
                val r = 1000.0.pow(1.0 / 31)
                sqrt(r) / (r - 1)
            }
            else -> 1.0
        }

    companion object {
        val graphicRange = -12.0..12.0
    }
}

/** BS2B crossfeed: the Luxsin X8's three types (libbs2b's presets), as in EQmaster. */
@Serializable
enum class CrossfeedPreset(val label: String, val shortName: String, val cutoffHz: Double, val levelDB: Double) {
    @SerialName("bs2bDefault") DEFAULT("BS2B default (700 Hz, 4.5 dB)", "BS2B default", 700.0, 4.5),
    @SerialName("bs2bPopular") POPULAR("BS2B popular (700 Hz, 6 dB)", "BS2B popular", 700.0, 6.0),
    @SerialName("bs2bRelax") RELAX("BS2B relax (650 Hz, 9.5 dB)", "BS2B relax", 650.0, 9.5),
}

/** Where an AutoEq layer came from. */
@Serializable
data class AutoEqSource(
    val headphone: String,
    /** e.g. "oratory1990" or "crinacle on 711". */
    val source: String,
    /** The preamp the file suggests; informational. */
    val filePreampDB: Double,
)

/** One EQ in a group. All enabled layers add up. */
@Serializable
data class EQLayer(
    val id: String = newId(),
    val kind: LayerKind,
    val name: String = kind.label,
    val enabled: Boolean = true,
    /** Parametric and AutoEq filters. */
    val bands: List<EQBand> = emptyList(),
    /** Graphic gains, one per `kind.graphicFrequencies`. */
    val gains: List<Double> = emptyList(),
    val autoEq: AutoEqSource? = null,
    val crossfeed: CrossfeedPreset? = null,
) {
    /** The crossfeed layer's preset; BS2B default until one is chosen. */
    val crossfeedPreset: CrossfeedPreset get() = crossfeed ?: CrossfeedPreset.DEFAULT

    val isFlat: Boolean get() = filters.all { it.type.hasGain && abs(it.gain) < 0.01 }

    /** The filters this layer contributes when enabled (flat graphic bands left out). */
    val filters: List<EQBand>
        get() = when (kind) {
            LayerKind.PARAMETRIC, LayerKind.AUTO_EQ -> bands.filter { it.enabled }
            LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> {
                val fs = kind.graphicFrequencies
                val q = kind.graphicQ
                gains.indices.mapNotNull { i ->
                    if (i >= fs.size || abs(gains[i]) < 0.05) null
                    else EQBand(id = "g$i", type = FilterType.PEAK, frequency = fs[i], gain = gains[i], q = q)
                }
            }
            LayerKind.CROSSFEED -> emptyList()  // not a filter: the engine runs it after the EQ
        }

    /** Back to the starting state (keeps name, kind, on/off; AutoEq keeps its filters). */
    fun reset(): EQLayer = when (kind) {
        LayerKind.PARAMETRIC -> copy(bands = defaultParametricBands())
        LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> copy(gains = List(kind.graphicFrequencies.size) { 0.0 })
        LayerKind.AUTO_EQ -> this
        LayerKind.CROSSFEED -> copy(crossfeed = CrossfeedPreset.DEFAULT)
    }

    /**
     * Switches a graphic layer between 10 and 32 bands, carrying the curve over: each new band
     * gets the old gains interpolated (in log frequency) at its centre.
     */
    fun withGraphicKind(new: LayerKind): EQLayer {
        if (!kind.isGraphic || !new.isGraphic || new == kind) return this
        val oldF = kind.graphicFrequencies.map { ln(it) }
        val old = if (gains.size == oldF.size) gains else List(oldF.size) { 0.0 }
        val newGains = new.graphicFrequencies.map { f ->
            val x = ln(f)
            val hi = oldF.indexOfFirst { it >= x }
            when {
                hi < 0 -> old.last()
                hi == 0 -> old[0]
                else -> {
                    val t = (x - oldF[hi - 1]) / (oldF[hi] - oldF[hi - 1])
                    val g = old[hi - 1] + (old[hi] - old[hi - 1]) * t
                    val snapped = (g * 2).roundHalfAway() / 2
                    if (snapped == 0.0) 0.0 else snapped
                }
            }
        }
        return copy(kind = new, gains = newGains)
    }

    companion object {
        const val MAX_PARAMETRIC_BANDS = 16

        fun make(kind: LayerKind, name: String? = null): EQLayer {
            val base = EQLayer(kind = kind, name = name ?: kind.label)
            return when (kind) {
                LayerKind.PARAMETRIC -> base.copy(bands = defaultParametricBands())
                LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> base.copy(gains = List(kind.graphicFrequencies.size) { 0.0 })
                LayerKind.AUTO_EQ -> base
                // Changes the stereo image, so only when asked for.
                LayerKind.CROSSFEED -> base.copy(crossfeed = CrossfeedPreset.DEFAULT, enabled = false)
            }
        }

        fun autoEq(source: AutoEqSource, bands: List<EQBand>): EQLayer =
            make(LayerKind.AUTO_EQ).copy(autoEq = source, bands = bands)

        /** Five flat bands spread over the spectrum, ready to drag. */
        fun defaultParametricBands(): List<EQBand> = listOf(
            EQBand(type = FilterType.LOW_SHELF, frequency = 80.0, gain = 0.0, q = 0.7),
            EQBand(type = FilterType.PEAK, frequency = 250.0, gain = 0.0, q = 1.0),
            EQBand(type = FilterType.PEAK, frequency = 1000.0, gain = 0.0, q = 1.0),
            EQBand(type = FilterType.PEAK, frequency = 4000.0, gain = 0.0, q = 1.0),
            EQBand(type = FilterType.HIGH_SHELF, frequency = 10000.0, gain = 0.0, q = 0.7),
        )
    }
}

/** Swift's `rounded()`: halves away from zero. */
internal fun Double.roundHalfAway(): Double = if (this >= 0) floor(this + 0.5) else -floor(-this + 0.5)

// ---- Preamp ----

/** The gain before the EQ'd music goes out: set by hand, plus the distortion guard. */
@Serializable
data class PreampSettings(
    @SerialName("manualDB") val gainDB: Double = 0.0,
    /** Turn the bass down a little while it would distort badly (see DistortionGuard). */
    val distortionGuard: Boolean = true,
) {
    companion object {
        val gainRange = -24.0..24.0
    }
}

@Serializable
data class PinnedOutput(val uid: String, val name: String)

// ---- Setup (called Profile in code, as in the iOS app; 0.1.0 called them groups) ----

@Serializable
data class Profile(
    val id: String = newId(),
    val name: String,
    /**
     * Always four, in this order: parametric, graphic (10 or 32 bands), AutoEq (empty until a
     * headphone is chosen) and crossfeed (off until switched on). Enabled EQs add up; crossfeed
     * runs after them.
     */
    val layers: List<EQLayer> = defaultLayers(),
    val preamp: PreampSettings = PreampSettings(),
    /** 0.1.0 groups: the outputs that switched to the group. Read only to move groups to setups per output. */
    val pinnedOutputs: List<PinnedOutput> = emptyList(),
) {
    /** The crossfeed to run, if its layer is on. */
    val activeCrossfeed: CrossfeedPreset?
        get() = layers.firstOrNull { it.kind == LayerKind.CROSSFEED && it.enabled }?.crossfeedPreset

    val autoEqIndex: Int get() = layers.indexOfFirst { it.kind == LayerKind.AUTO_EQ }

    /** Every filter that is currently audible, in processing order. */
    val activeBands: List<EQBand>
        get() = layers.filter { it.enabled }.flatMap { it.filters }
            .filter { !it.type.hasGain || abs(it.gain) >= 0.01 }

    /**
     * Brings any layer list into the shape described at `layers`: extra parametric layers' audible
     * bands join the parametric EQ (up to its band limit), extra graphic layers are added into the
     * graphic EQ, and of several AutoEq layers the first with a headphone is kept.
     */
    fun normalized(): Profile {
        val all = layers
        val parametrics = all.filter { it.kind == LayerKind.PARAMETRIC }
        var main = parametrics.firstOrNull() ?: EQLayer.make(LayerKind.PARAMETRIC)
        val mainBands = main.bands.toMutableList()
        for (extra in parametrics.drop(1)) {
            if (!extra.enabled) continue
            for (b in extra.bands) {
                if (!b.enabled || (b.type.hasGain && abs(b.gain) < 0.01)) continue
                if (mainBands.size >= EQLayer.MAX_PARAMETRIC_BANDS) break
                mainBands += b.copy(id = newId())
            }
        }
        main = main.copy(bands = mainBands, name = LayerKind.PARAMETRIC.label)

        val graphics = all.filter { it.kind.isGraphic }
        val audible = graphics.filter { it.enabled && !it.isFlat }
        var graphic = audible.firstOrNull() ?: graphics.firstOrNull() ?: EQLayer.make(LayerKind.GRAPHIC10)
        for (extra in audible.drop(1)) {
            val target = if (graphic.kind == LayerKind.GRAPHIC32 || extra.kind == LayerKind.GRAPHIC32) LayerKind.GRAPHIC32 else LayerKind.GRAPHIC10
            val g = extra.withGraphicKind(target)
            graphic = graphic.withGraphicKind(g.kind)
            graphic = graphic.copy(gains = graphic.gains.zip(g.gains) { a, b ->
                (a + b).coerceIn(LayerKind.graphicRange)
            })
        }
        graphic = graphic.copy(name = GRAPHIC_NAME)

        val autos = all.filter { it.kind == LayerKind.AUTO_EQ }
        val auto = (autos.firstOrNull { it.autoEq != null && it.enabled }
            ?: autos.firstOrNull { it.autoEq != null }
            ?: autos.firstOrNull()
            ?: EQLayer.make(LayerKind.AUTO_EQ)).copy(name = LayerKind.AUTO_EQ.label)

        val cross = (all.firstOrNull { it.kind == LayerKind.CROSSFEED } ?: EQLayer.make(LayerKind.CROSSFEED))
            .copy(name = LayerKind.CROSSFEED.label)

        return copy(layers = listOf(main, graphic, auto, cross))
    }

    companion object {
        const val GRAPHIC_NAME = "Graphic EQ"

        fun defaultLayers(): List<EQLayer> = listOf(
            EQLayer.make(LayerKind.PARAMETRIC),
            EQLayer.make(LayerKind.GRAPHIC10, GRAPHIC_NAME),
            EQLayer.make(LayerKind.AUTO_EQ),
            EQLayer.make(LayerKind.CROSSFEED),
        )
    }
}

/** To the nearest multiple of [step], halves away from zero. */
internal fun Double.roundTo(step: Double): Double = (this / step).roundHalfAway() * step
