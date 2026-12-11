package com.hreinsson.audiomaxxer.dsp

import kotlinx.serialization.Serializable

/**
 * A saved EQ: a snapshot of one layer's settings under a name. Saved EQs are shared by every group
 * and kept per EQ kind (parametric, graphic, AutoEq): Load lists the selected EQ's kind.
 */
@Serializable
data class EQPreset(
    val id: String = newId(),
    val name: String,
    val layer: EQLayer,
) {
    enum class Group(val label: String) {
        PARAMETRIC("Parametric"), GRAPHIC("Graphic EQ"), AUTO_EQ("AutoEq"), CROSSFEED("Crossfeed");

        companion object {
            fun of(kind: LayerKind): Group = when (kind) {
                LayerKind.PARAMETRIC -> PARAMETRIC
                LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> GRAPHIC
                LayerKind.AUTO_EQ -> AUTO_EQ
                LayerKind.CROSSFEED -> CROSSFEED
            }
        }
    }

    val group: Group get() = Group.of(layer.kind)

    /** "5 bands", "32 bands" or the headphone. */
    val detail: String
        get() = when (layer.kind) {
            LayerKind.PARAMETRIC -> "${layer.bands.size} bands"
            LayerKind.GRAPHIC10 -> "10 bands"
            LayerKind.GRAPHIC32 -> "32 bands"
            LayerKind.AUTO_EQ -> layer.autoEq?.headphone ?: "AutoEq"
            LayerKind.CROSSFEED -> layer.crossfeedPreset.shortName
        }
}

/** Whether two layers sound the same (ignores ids, name and on/off). */
fun EQLayer.sameSettings(o: EQLayer): Boolean {
    if (EQPreset.Group.of(kind) != EQPreset.Group.of(o.kind)) return false
    fun key(b: EQBand) = listOf(b.type.ordinal.toDouble(), b.frequency, b.gain, b.q, if (b.enabled) 1.0 else 0.0)
    return when (kind) {
        LayerKind.PARAMETRIC -> bands.map(::key) == o.bands.map(::key)
        LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> kind == o.kind && gains == o.gains
        LayerKind.AUTO_EQ -> autoEq == o.autoEq && bands.map(::key) == o.bands.map(::key)
        LayerKind.CROSSFEED -> crossfeedPreset == o.crossfeedPreset
    }
}

/** Takes [preset]'s settings, keeping this layer's id and name, and turns it on. */
fun EQLayer.loading(preset: EQLayer): EQLayer {
    val loaded = when (kind) {
        LayerKind.PARAMETRIC -> copy(bands = preset.bands.map { it.copy(id = newId()) })
        LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> copy(kind = preset.kind, gains = preset.gains)
        LayerKind.AUTO_EQ -> copy(bands = preset.bands, autoEq = preset.autoEq)
        LayerKind.CROSSFEED -> copy(crossfeed = preset.crossfeed)
    }
    return loaded.copy(enabled = true)
}

/**
 * Built-in setups in the ⋯ menu. Loading one replaces the active group's EQs (with their on/off
 * switches), gain settings and crossfeed; the group keeps its name and its outputs.
 */
data class Premade(val name: String, val layers: List<EQLayer>, val preamp: PreampSettings) {
    /** [p] with this setup's EQs (fresh ids) and gain; its name and outputs stay. */
    fun appliedTo(p: Profile): Profile = p.copy(
        layers = layers.map { l -> l.copy(id = newId(), bands = l.bands.map { it.copy(id = newId()) }) },
        preamp = preamp,
    )

    companion object {
        /** The user's own iOS setup as of 2026-12-11 ("Group 1"). */
        val premade1: Premade = run {
            val parametric = EQLayer.make(LayerKind.PARAMETRIC).copy(bands = listOf(
                EQBand(type = FilterType.PEAK, frequency = 148.0, gain = 0.4, q = 0.7),
                EQBand(type = FilterType.PEAK, frequency = 45.0, gain = 5.9, q = 0.6),
                EQBand(type = FilterType.PEAK, frequency = 1000.0, gain = 0.0, q = 1.0),
                EQBand(type = FilterType.PEAK, frequency = 3600.0, gain = 0.0, q = 1.0),
                EQBand(type = FilterType.HIGH_SHELF, frequency = 6060.0, gain = 0.0, q = 0.7),
            ))
            val graphic = EQLayer.make(LayerKind.GRAPHIC10, Profile.GRAPHIC_NAME).copy(
                gains = listOf(0.0, 0.0, 0.0, 4.0, 2.5, 4.0, -4.5, 1.0, -1.5, 0.0),
                enabled = false,
            )
            val autoEq = EQLayer.make(LayerKind.AUTO_EQ).copy(enabled = false)
            val crossfeed = EQLayer.make(LayerKind.CROSSFEED).copy(crossfeed = CrossfeedPreset.DEFAULT, enabled = true)
            Premade("Pre-made 1", listOf(parametric, graphic, autoEq, crossfeed), PreampSettings(gainDB = 3.5, distortionGuard = false))
        }

        val all: List<Premade> = listOf(premade1)

        /** What a new install starts with. */
        val default: Premade get() = premade1
    }
}
