package com.hreinsson.audiomaxxer.dsp

import kotlinx.serialization.Serializable

/**
 * One output's saved setups (called configs in code, as in the iOS app). Whenever the output is
 * used, or Audiomaxxer starts processing it, its Auto-load setup is loaded: the last one picked,
 * or one long-pressed → Auto-load.
 */
@Serializable
data class OutputConfigs(
    /** [com.hreinsson.audiomaxxer.audio.OutputInfo.uid]. */
    val uid: String,
    val name: String,
    /** Never empty: deleting the last setup forgets the output. */
    val configs: List<Profile>,
    /** The checked setup. */
    val activeID: String,
    /**
     * The Auto-load setup when it isn't the checked one (chosen in the Setups list's long-press
     * menu); null: the checked one, i.e. the last one picked.
     */
    val autoLoadID: String? = null,
) {
    val active: Profile get() = configs.firstOrNull { it.id == activeID } ?: configs[0]
    val autoLoad: Profile get() = autoLoadID?.let { id -> configs.firstOrNull { it.id == id } } ?: active
}

/** The setups' rules that don't need Android: names, a new output's setup, comparing, moving groups and 0.3.0's setups over. */
object Setups {
    /**
     * A new output's setup "1" (also how a fresh install starts): flat, with only the parametric
     * EQ on (the graphic EQ, AutoEq and crossfeed off) and the gain settings as they start (0 dB,
     * distortion guard on).
     */
    fun newOutputSetup(): Profile {
        val p = Profile(name = nextConfigName(emptyList()))
        return p.copy(layers = p.layers.map { it.copy(enabled = it.kind == LayerKind.PARAMETRIC) })
    }

    /**
     * The first launch after updating from 0.3.0, whose outputs.json marks each output's "Default"
     * setup (flat, everything off) with `defaultID` ([defaults]: output uid → that id; this build
     * doesn't write it). Each output's Default goes, unless it is the checked one (then it is what
     * the output plays) or the output's only setup. Its "Last used" (0.3.0's auto-save) stays, as
     * a setup by that name. Returns the outputs and how many Defaults went.
     */
    fun tidy030(outputs: List<OutputConfigs>, defaults: Map<String, String>): Pair<List<OutputConfigs>, Int> {
        if (defaults.isEmpty()) return outputs to 0
        var dropped = 0
        val tidied = outputs.map { o ->
            val id = defaults[o.uid]
            if (id == null || id == o.activeID || o.configs.size <= 1 || o.configs.none { it.id == id }) return@map o
            dropped++
            o.copy(configs = o.configs.filter { it.id != id }, autoLoadID = o.autoLoadID?.takeIf { it != id })
        }
        return tidied to dropped
    }

    /**
     * A new setup's default name: just a number, the lowest n with none of "n", "EQ n" and
     * "Config n" in [taken], so it follows the iOS app's older names.
     */
    fun nextConfigName(taken: Collection<String>): String {
        val t = taken.toSet()
        var n = 1
        while (listOf("$n", "EQ $n", "Config $n").any { it in t }) n++
        return "$n"
    }

    /** A group's name as a setup: "Group n" (or "Default") becomes the next number; a name the user gave is kept. */
    fun configName(fromGroup: String, taken: Collection<String>): String {
        val numbered = fromGroup.startsWith("Group ") && fromGroup.removePrefix("Group ").toIntOrNull() != null
        return if (numbered || fromGroup == "Default") nextConfigName(taken) else fromGroup
    }

    /** Whether two setups sound the same: EQs (and their on/off), gain, guard and crossfeed. */
    fun sameSettings(a: Profile, b: Profile): Boolean =
        a.preamp == b.preamp && a.layers.size == b.layers.size &&
            a.layers.zip(b.layers).all { (x, y) -> x.enabled == y.enabled && x.sameSettings(y) }

    data class FromGroups(
        val outputs: List<OutputConfigs>,
        /** The group in use, which stays in use (null: there were no groups). */
        val current: Profile?,
        /** Groups not in use and for no output: they join the first output saved, so nothing is lost. */
        val legacyGroups: List<Profile>,
    )

    /** Groups (0.1.0) to setups per output: each group's outputs get it as their setup. */
    fun fromGroups(groups: List<Profile>, activeID: String?): FromGroups {
        val inUse = groups.firstOrNull { it.id == activeID } ?: groups.firstOrNull()
        val outs = ArrayList<OutputConfigs>()
        for (g in groups) {
            for (pin in g.pinnedOutputs) {
                if (outs.any { it.uid == pin.uid }) continue
                val c = g.copy(pinnedOutputs = emptyList(), name = configName(g.name, emptyList()))
                outs += OutputConfigs(uid = pin.uid, name = pin.name, configs = listOf(c), activeID = c.id)
            }
        }
        return FromGroups(
            outputs = outs,
            current = inUse?.copy(pinnedOutputs = emptyList()),
            legacyGroups = groups.filter { it.id != inUse?.id && it.pinnedOutputs.isEmpty() },
        )
    }
}

/** The EQs that do something, e.g. "Parametric · AutoEq: HD 600 (off)", or "Flat". */
val Profile.summary: String
    get() {
        val parts = layers.filter { !it.isFlat || (it.kind == LayerKind.CROSSFEED && it.enabled) }.map { l ->
            (l.autoEq?.let { "AutoEq: ${it.headphone}" } ?: l.name) + if (l.enabled) "" else " (off)"
        }
        return if (parts.isEmpty()) "Flat" else parts.joinToString(" · ")
    }
