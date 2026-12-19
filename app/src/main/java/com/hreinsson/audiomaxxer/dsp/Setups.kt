package com.hreinsson.audiomaxxer.dsp

import kotlinx.serialization.Serializable

/**
 * One output's setups (called configs in code, as in the iOS app). Whenever the output is used,
 * its checked setup loads: the last one used on it.
 *
 * Default (flat, everything off) comes first and never changes; a new output starts on it.
 * Changing anything on a saved setup (Default too) leaves the setup as it is: the change goes into
 * the output's one Auto-save, named "Last used", which is checked from then on and keeps every
 * later change as it is made. Choosing the saved setup again loads it as saved; the next change
 * there replaces the Auto-save. While the Auto-save sounds the same as a saved setup, that setup
 * is checked instead and the Auto-save goes ([checkSetupLikeAutoSave]).
 */
@Serializable
data class OutputConfigs(
    /** [com.hreinsson.audiomaxxer.audio.OutputInfo.uid]. */
    val uid: String,
    val name: String,
    /** Never empty: Default, the Auto-save (if there is one), then the saved setups. */
    val configs: List<Profile>,
    /** The checked setup: the last one used on the output. */
    val activeID: String,
    /** Default's id. Missing in files from before Default, which is added when they load. */
    val defaultID: String? = null,
    /** The Auto-save's id, if there is one. */
    val autoSaveID: String? = null,
    /** The setup the Auto-save started from (or was last saved as): Overwrite writes it there. */
    val autoSaveSourceID: String? = null,
) {
    val active: Profile get() = configs.firstOrNull { it.id == activeID } ?: configs[0]
    val autoSave: Profile? get() = autoSaveID?.let { id -> configs.firstOrNull { it.id == id } }
    val isAutoSaveChecked: Boolean get() = autoSaveID != null && autoSaveID == activeID
    /** The saved setup the Auto-save can be written over: where it started, unless that's Default. */
    val autoSaveSource: Profile?
        get() = autoSaveSourceID?.takeIf { it != defaultID }?.let { id -> configs.firstOrNull { it.id == id } }

    fun isDefault(id: String): Boolean = id == defaultID
    fun isAutoSave(id: String): Boolean = id == autoSaveID

    /** A setup's name in lists. The Auto-save says where it started: "Last used (2 edit)". */
    fun displayName(p: Profile): String {
        if (!isAutoSave(p.id)) return p.name
        val source = autoSaveSourceID?.let { id -> configs.firstOrNull { it.id == id } } ?: return p.name
        return "${p.name} (${source.name} edit)"
    }

    /**
     * While the Auto-save is checked and sounds the same as a saved setup (Default too; the one it
     * started from first), that setup is checked instead and the Auto-save goes: it holds nothing
     * that setup doesn't. Returns the output so changed and the setup checked, or null.
     */
    fun checkSetupLikeAutoSave(): Pair<OutputConfigs, Profile>? {
        if (!isAutoSaveChecked) return null
        val a = autoSave ?: return null
        val saved = configs.filter { it.id != a.id }
        val match = saved.firstOrNull { it.id == autoSaveSourceID && Setups.sameSettings(it, a) }
            ?: saved.firstOrNull { Setups.sameSettings(it, a) } ?: return null
        return copy(configs = saved, autoSaveID = null, autoSaveSourceID = null, activeID = match.id) to match
    }
}

/** The setups' rules that don't need Android: Default, names, comparing, moving groups over. */
object Setups {
    const val DEFAULT_NAME = "Default"
    /** The Auto-save's name. */
    const val AUTO_SAVE_NAME = "Last used"

    /** Default: flat, with every EQ and crossfeed off. */
    fun defaultSetup(id: String = newId()): Profile {
        val p = Profile(name = DEFAULT_NAME)
        return p.copy(id = id, layers = p.layers.map { it.copy(enabled = false) })
    }

    /** [p] with its parametric EQ on: how a fresh install starts. */
    fun withParametricOn(p: Profile): Profile =
        p.copy(layers = p.layers.map { if (it.kind == LayerKind.PARAMETRIC) it.copy(enabled = true) else it })

    /**
     * Gives an output Default, first and as it should be (an older build could have changed it),
     * names the Auto-save, drops ids that point at no setup, and checks the setup the Auto-save
     * sounds like (see [OutputConfigs.checkSetupLikeAutoSave]).
     */
    fun withDefault(o: OutputConfigs): OutputConfigs {
        val d = defaultSetup(o.defaultID ?: newId())
        var configs = listOf(d) + o.configs.filter { it.id != d.id }
        var autoSaveID = o.autoSaveID?.takeIf { id -> configs.any { it.id == id } }
        if (autoSaveID != null) configs = configs.map { if (it.id == autoSaveID) it.copy(name = AUTO_SAVE_NAME) else it }
        val source = if (autoSaveID == null) null else o.autoSaveSourceID?.takeIf { id -> configs.any { it.id == id } }
        val activeID = o.activeID.takeIf { id -> configs.any { it.id == id } } ?: d.id
        val out = o.copy(configs = configs, defaultID = d.id, autoSaveID = autoSaveID, autoSaveSourceID = source, activeID = activeID)
        return out.checkSetupLikeAutoSave()?.first ?: out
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
        return if (numbered || fromGroup == DEFAULT_NAME) nextConfigName(taken) else fromGroup
    }

    /** What using another output's setup on the output in use does: see [usePlan]. */
    sealed interface UsePlan {
        /** The output in use has a setup that sounds the same: check it. */
        data class Check(val id: String) : UsePlan
        /** Another output's Auto-save: it becomes this output's Auto-save, replacing it. */
        object LastUsed : UsePlan
        /** A saved setup: a copy named [name] joins this output's setups, checked. */
        data class Add(val name: String) : UsePlan
    }

    /**
     * Using [source], a setup of another output [from], on the output in use [here]. A setup here
     * that sounds the same is checked (its Auto-save only when [source] is an Auto-save). Otherwise
     * an Auto-save becomes this output's Auto-save; a saved setup is copied, keeping its name unless
     * [here] has one by that name, then "<name> (<other output>)" (numbered if that is taken too);
     * Default gets the next number.
     */
    fun usePlan(here: OutputConfigs, from: OutputConfigs, source: Profile): UsePlan {
        val fromAutoSave = from.isAutoSave(source.id)
        val same = here.configs.firstOrNull { !here.isAutoSave(it.id) && sameSettings(it, source) }
            ?: here.autoSave?.takeIf { fromAutoSave && sameSettings(it, source) }
        if (same != null) return UsePlan.Check(same.id)
        if (fromAutoSave) return UsePlan.LastUsed
        val taken = here.configs.map { it.name }
        if (from.isDefault(source.id)) return UsePlan.Add(nextConfigName(taken))
        if (source.name !in taken) return UsePlan.Add(source.name)
        val base = "${source.name} (${from.name})"
        var name = base
        var n = 2
        while (name in taken) name = "$base ${n++}"
        return UsePlan.Add(name)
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
