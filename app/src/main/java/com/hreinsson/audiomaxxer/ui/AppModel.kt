package com.hreinsson.audiomaxxer.ui

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.EngineParams
import com.hreinsson.audiomaxxer.audio.EngineStatus
import com.hreinsson.audiomaxxer.audio.EqEngine
import com.hreinsson.audiomaxxer.audio.EqService
import com.hreinsson.audiomaxxer.audio.OutputInfo
import com.hreinsson.audiomaxxer.audio.SetupState
import com.hreinsson.audiomaxxer.dsp.DistortionGuard
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.EQPreset
import com.hreinsson.audiomaxxer.dsp.OutputConfigs
import com.hreinsson.audiomaxxer.dsp.Premade
import com.hreinsson.audiomaxxer.dsp.PreampSettings
import com.hreinsson.audiomaxxer.dsp.Profile
import com.hreinsson.audiomaxxer.dsp.Setups
import com.hreinsson.audiomaxxer.dsp.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Setups per output, the engine and persistence: the iOS app's AppModel. All state is Compose
 * state, changed on the main thread.
 *
 * The settings in use ([current]) are the current output's checked setup. Changes made to them
 * are saved as they are made, into the output's Auto-save, "Last used" (see [OutputConfigs]).
 */
object AppModel {
    private const val TAG = "amx.model"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---- state ----

    /** Setups, per output. */
    var outputs by mutableStateOf(listOf<OutputConfigs>())
        private set
    /** The settings in use: the current output's checked setup (same id), as changed. */
    var current by mutableStateOf(Setups.defaultSetup())
        private set
    /** The output the settings in use are for ("" until one is seen). */
    var outputUID by mutableStateOf("")
        private set
    var outputName by mutableStateOf("")
        private set
    /** Global A/B switch: everything off (flat, unity gain). */
    var bypass by mutableStateOf(false)
        private set
    /** Each output's kind and place among the outputs of its kind, which pick its color. */
    var outputSlots by mutableStateOf(mapOf<String, OutputSlot>())
        private set
    /** Saved EQs from the per-EQ Save | Load (removed; setups are the only saving). Only carried through state.json. */
    private var presets = listOf<EQPreset>()

    /** No saved state when the app started: the EQ dropdown opens by itself, and the first switch flipped in it shows a tip. */
    var firstLaunch = false
        private set
    /**
     * A fresh install starts with the parametric EQ on (everything else as in Default): the first
     * output seen gets it as its Last used. Later outputs start on Default.
     */
    private var parametricOnForFirstOutput = false
    var introDropdownShown = false
    var introTipShown = false

    /**
     * 0.1.0 groups with no output (the one in use first): they join the first output seen, the one
     * in use checked, so nothing is lost.
     */
    private var legacyGroups = listOf<Profile>()
    private var lastRouteUID: String? = null

    /** The engine the user picked (Full by default). */
    var engineChoice by mutableStateOf(EngineKind.FULL)
        private set
    var setup by mutableStateOf(SetupState(dump = false, projectMedia = false, recordAudio = false))
        private set
    /** Why the Full engine isn't running, until the user tries again. */
    var fullFailure by mutableStateOf<String?>(null)
        private set
    /** Stopped from the notification; the status line starts it again. */
    var stopped by mutableStateOf(false)
        private set
    var runningKind by mutableStateOf<EngineKind?>(null)
        private set
    /** An engine start is under way (the activity is asking Android, or the service is starting). */
    var starting by mutableStateOf<EngineKind?>(null)
        private set
    private var startingSince = 0L
    var status by mutableStateOf<EngineStatus?>(null)
        private set
    /** How much the distortion guard is turning the bass down now, dB. */
    var guardDB by mutableStateOf(0.0)
        private set

    /** The engine that should run: Full when chosen and set up, else Simple. */
    val wantedEngine: EngineKind
        get() = if (engineChoice == EngineKind.FULL && setup.fullReady && fullFailure == null) EngineKind.FULL else EngineKind.SIMPLE

    private var engine: EqEngine? = null
    private val distortion = DistortionGuard()
    private var pushedGuardCut = 0.0
    private var saveJob: Job? = null
    private var pushJob: Job? = null
    private var lastPush = 0L
    private var started = false

    /** The gain switch, the engine, saved EQs, and (written for older builds, read only to move them over) groups. */
    @Serializable
    private data class Saved(
        val profiles: List<Profile> = emptyList(),
        val activeID: String = "",
        val bypass: Boolean = false,
        val presets: List<EQPreset> = emptyList(),
        val engine: EngineKind = EngineKind.FULL,
        /** 1: written since 0.1.0 (3). Saves from the first 0.1.0 build have 0 (an untouched one moves to Pre-made 1 once). */
        val defaults: Int = 0,
    )

    /** Kept apart from state.json, so an older build opened in between can't drop them. */
    @Serializable
    private data class SavedOutputs(
        val outputs: List<OutputConfigs>,
        /** The settings in use. */
        val current: Profile,
        val outputUID: String = "",
        val outputName: String = "",
        /** Outputs 0.2.0 doesn't ask about ("Not now"); written empty, every output has setups. */
        val declined: List<String> = emptyList(),
        val legacyGroups: List<Profile> = emptyList(),
        val slots: Map<String, OutputSlot> = emptyMap(),
    )

    private const val DEFAULTS = 1

    private val stateFile: File get() = File(appContext.filesDir, "state.json")
    private val outputsFile: File get() = File(appContext.filesDir, "outputs.json")

    fun init(context: Context) {
        if (started) return
        started = true
        appContext = context.applicationContext
        firstLaunch = !stateFile.exists()
        val s = if (firstLaunch) null else read("state.json") { json.decodeFromString<Saved>(stateFile.readText()) }
        s?.let { bypass = it.bypass; presets = it.presets; engineChoice = it.engine }
        val o = if (outputsFile.exists()) read("outputs.json") { json.decodeFromString<SavedOutputs>(outputsFile.readText()) } else null
        if (o != null) {
            outputs = o.outputs.filter { it.configs.isNotEmpty() }
                .map { Setups.withDefault(it.copy(configs = it.configs.map(Profile::normalized))) }
            current = o.current.normalized()
            outputUID = o.outputUID
            outputName = o.outputName
            legacyGroups = o.legacyGroups.map(Profile::normalized)
            outputSlots = o.slots
        } else {
            // From groups: each group's outputs get it as their setup; the groups with no output
            // join the first output seen, the one in use first.
            var groups = s?.profiles.orEmpty().map(Profile::normalized)
            if (s != null && s.defaults < 1 && groups.size == 1 && isUntouched(groups[0])) {
                // 0.1.0 started flat; an install nobody has changed gets the new default once.
                groups = listOf(Premade.default.appliedTo(groups[0]))
            }
            val m = Setups.fromGroups(groups, s?.activeID)
            outputs = m.outputs
            m.current?.let { current = it }
            val inUse = groups.firstOrNull { it.id == m.current?.id }
            legacyGroups = listOfNotNull(m.current.takeIf { inUse != null && inUse.pinnedOutputs.isEmpty() }) + m.legacyGroups
            if (groups.isNotEmpty()) {
                Log.i(TAG, "moved ${groups.size} group(s) to setups: ${m.outputs.size} output(s), ${m.legacyGroups.size} waiting")
                scheduleSave()
            }
        }
        parametricOnForFirstOutput = firstLaunch && outputs.isEmpty()
        if (parametricOnForFirstOutput) current = Setups.withParametricOn(current)
        settleAtLaunch()
        refreshSetup()
        scope.launch {
            while (isActive) {
                tick()
                delay(100)
            }
        }
    }

    private fun <T> read(what: String, f: () -> T): T? = try {
        f()
    } catch (e: Exception) {
        Log.e(TAG, "couldn't read $what", e)
        null
    }

    /** Nothing audible and nothing chosen: what 0.1.0 started with. */
    private fun isUntouched(p: Profile): Boolean =
        p.activeBands.isEmpty() && p.activeCrossfeed == null && p.preamp == PreampSettings() &&
            p.layers.none { it.autoEq != null } && p.pinnedOutputs.isEmpty() && presets.isEmpty()

    // ---- the settings in use ----

    /** The settings in use: what every control edits. Changes are saved as they are made (see [edit]). */
    val active: Profile get() = current

    fun updateActive(change: (Profile) -> Profile) = edit(change(current))

    fun layer(id: String): EQLayer = current.layers.firstOrNull { it.id == id } ?: current.layers[0]

    fun updateLayer(id: String, change: (EQLayer) -> EQLayer) =
        updateActive { p -> p.copy(layers = p.layers.map { if (it.id == id) change(it) else it }) }

    fun turnEq(off: Boolean) {
        bypass = off
        changed()
    }

    /** Loads a built-in setup into the settings in use; it goes into the Auto-save like any change. Turns the EQ on, so it is heard. */
    fun load(premade: Premade) {
        bypass = false
        edit(premade.appliedTo(current))
    }

    fun setAutoEq(chosen: EQLayer) {
        val i = current.autoEqIndex
        if (i < 0) return
        updateLayer(current.layers[i].id) { it.copy(bands = chosen.bands, autoEq = chosen.autoEq, enabled = true) }
    }

    fun clearAutoEq() {
        val i = current.autoEqIndex
        if (i < 0) return
        updateLayer(current.layers[i].id) { it.copy(bands = emptyList(), autoEq = null) }
    }

    // ---- setups per output ----

    /** The current output's setups. */
    val currentOutput: OutputConfigs? get() = outputs.firstOrNull { it.uid == outputUID }

    private val outputIndex: Int get() = outputs.indexOfFirst { it.uid == outputUID }

    /** The current output's checked setup, as saved. */
    val checkedConfig: Profile? get() = currentOutput?.active

    /** An output's color (null until it has been seen as the output). */
    fun color(ofOutput: String) = outputSlots[ofOutput]?.color

    /** The name a new setup gets by default. */
    val nextConfigNameForCurrentOutput: String
        get() = Setups.nextConfigName(currentOutput?.configs?.map { it.name }.orEmpty())

    private fun setOutput(i: Int, o: OutputConfigs) {
        outputs = outputs.toMutableList().also { it[i] = o }
    }

    private fun cleanName(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * The settings in use at launch: the current output's checked setup. Settings in use that no
     * setup has (0.2.0's unsaved changes, or an output it wasn't asked to save for) become the
     * output's Auto-save, if it has none.
     */
    private fun settleAtLaunch() {
        if (outputUID.isEmpty()) return
        val o = outputIndex.takeIf { it >= 0 } ?: addOutput(outputUID, outputName)
        val checked = outputs[o].active
        if (outputs[o].autoSaveID == null && !Setups.sameSettings(current, checked)) {
            Log.i(TAG, "settings in use at launch -> Auto-save for $outputName")
            startAutoSave(o)
        } else {
            current = checked
        }
    }

    /** An output seen for the first time: Default, checked. 0.1.0 groups with no output join the first one, the one in use checked. */
    private fun addOutput(uid: String, name: String): Int {
        val d = Setups.defaultSetup()
        val configs = mutableListOf(d)
        for (g in legacyGroups) configs += g.copy(name = Setups.configName(g.name, configs.map { it.name }), pinnedOutputs = emptyList())
        val activeID = legacyGroups.firstOrNull()?.id ?: d.id
        legacyGroups = emptyList()
        outputs = outputs + OutputConfigs(uid, name, configs, activeID, defaultID = d.id)
        Log.i(TAG, "new output $name")
        return outputs.size - 1
    }

    /**
     * A change to the settings in use. On the Auto-save it is saved there; on a saved setup
     * (Default too) it starts the Auto-save from that setup, replacing what the Auto-save held.
     */
    private fun edit(p: Profile) {
        current = p
        val o = outputIndex
        if (o >= 0) {
            val out = outputs[o]
            if (out.isAutoSaveChecked) {
                val i = out.configs.indexOfFirst { it.id == p.id }
                if (i >= 0) setOutput(o, out.copy(configs = out.configs.toMutableList().also { it[i] = p.copy(pinnedOutputs = emptyList()) }))
                checkSetupLikeAutoSave(o)
            } else if (!Setups.sameSettings(p, out.active)) {
                startAutoSave(o)
                checkSetupLikeAutoSave(o)
            }
        }
        changed()
    }

    /** Puts the settings in use into the output's Auto-save (made if there is none), started from the checked setup, and checks it. */
    private fun startAutoSave(o: Int) =
        // Layer ids stay, so the screen stays on the EQ being edited.
        setAutoSave(o, current, source = outputs[o].active.id)

    /** Makes [p] the Auto-save of output [o] (the output in use), made if there is none, started from setup [source]; checks and loads it. */
    private fun setAutoSave(o: Int, p: Profile, source: String?) {
        val out = outputs[o]
        val a = p.copy(id = out.autoSaveID ?: newId(), name = Setups.AUTO_SAVE_NAME, pinnedOutputs = emptyList())
        val configs = out.configs.toMutableList()
        val i = configs.indexOfFirst { it.id == a.id }
        if (i >= 0) configs[i] = a else configs.add(minOf(1, configs.size), a)
        setOutput(o, out.copy(configs = configs, autoSaveID = a.id, autoSaveSourceID = source, activeID = a.id))
        current = a
        Log.i(TAG, "${a.name} for $outputName")
    }

    /**
     * [OutputConfigs.checkSetupLikeAutoSave]. On the output in use the settings in use take that
     * setup's id and name but keep their layers (same sound), so the screen stays on the EQ being edited.
     */
    private fun checkSetupLikeAutoSave(o: Int) {
        val (out, match) = outputs[o].checkSetupLikeAutoSave() ?: return
        setOutput(o, out)
        if (out.uid == outputUID) current = current.copy(id = match.id, name = match.name)
        Log.i(TAG, "Last used is ${match.name} again for ${out.name}")
    }

    /** Writes the Auto-save over the setup it started from (not Default), which is then checked in its place. */
    fun overwriteAutoSaveSource() {
        val o = outputIndex
        if (o < 0) return
        val out = outputs[o]
        val src = out.autoSaveSource ?: return
        val i = out.configs.indexOfFirst { it.id == src.id }
        if (!out.isAutoSaveChecked || i < 0) return
        val c = current.copy(id = src.id, name = src.name, pinnedOutputs = emptyList())
        setOutput(o, out.copy(configs = out.configs.toMutableList().also { it[i] = c }))
        Log.i(TAG, "saved ${c.name} for $outputName")
        checkSetupLikeAutoSave(o)
        changed()
    }

    /**
     * Saves the settings in use as a new setup of the current output, and checks it. From the
     * Auto-save it is a copy, checked in the Auto-save's place (see [checkSetupLikeAutoSave]).
     */
    fun saveAsNewConfig(name: String) {
        val o = outputIndex
        if (o < 0) return
        val out = outputs[o]
        val n = cleanName(name) ?: Setups.nextConfigName(out.configs.map { it.name })
        if (out.isAutoSaveChecked) {
            val c = current.copy(id = newId(), name = n, pinnedOutputs = emptyList(), layers = current.layers.map { it.copy(id = newId()) })
            setOutput(o, out.copy(configs = out.configs + c, autoSaveSourceID = c.id))
            checkSetupLikeAutoSave(o)
        } else {
            // Layer ids stay, so the screen stays on the EQ being edited.
            val c = current.copy(id = newId(), name = n, pinnedOutputs = emptyList())
            setOutput(o, out.copy(configs = out.configs + c, activeID = c.id))
            current = c
        }
        Log.i(TAG, "saved new $n for $outputName")
        changed()
    }

    /** Checks [id] among [uid]'s setups. For the current output it loads now, as saved. */
    fun selectConfig(id: String, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0 || outputs[o].configs.none { it.id == id }) return
        setOutput(o, outputs[o].copy(activeID = id))
        if (uid == outputUID) current = outputs[o].active
        checkSetupLikeAutoSave(o)
        changed()
    }

    /**
     * Uses setup [id] of another output ([uid]) on the current output, loaded now; the other output
     * keeps its own ([Setups.usePlan]): a setup here that sounds the same is checked; another
     * output's Auto-save becomes this output's Auto-save (replacing it, with no setup it started
     * from); a saved setup is copied into this output's setups, checked.
     */
    fun useOnCurrentOutput(id: String, uid: String) {
        val o = outputIndex
        if (uid == outputUID || o < 0) return
        val from = outputs.firstOrNull { it.uid == uid } ?: return
        val source = from.configs.firstOrNull { it.id == id } ?: return
        val p = source.copy(pinnedOutputs = emptyList(), layers = source.layers.map { it.copy(id = newId()) })
        when (val plan = Setups.usePlan(outputs[o], from, source)) {
            is Setups.UsePlan.Check -> return selectConfig(plan.id, outputUID)
            Setups.UsePlan.LastUsed -> {
                setAutoSave(o, p, source = null)
                Log.i(TAG, "${from.name}'s Last used is Last used for $outputName")
            }
            is Setups.UsePlan.Add -> {
                val c = p.copy(id = newId(), name = plan.name)
                setOutput(o, outputs[o].copy(configs = outputs[o].configs + c, activeID = c.id))
                current = c
                Log.i(TAG, "${from.name}'s ${source.name} -> ${c.name} for $outputName")
            }
        }
        changed()
    }

    /** Adds a copy of [source] to [uid]'s setups and checks it. */
    fun duplicateConfig(source: Profile, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0) return
        val p = source.copy(id = newId(), name = source.name + " copy", pinnedOutputs = emptyList(),
            layers = source.layers.map { it.copy(id = newId()) })
        setOutput(o, outputs[o].copy(configs = outputs[o].configs + p, activeID = p.id))
        if (uid == outputUID) current = outputs[o].active
        changed()
    }

    /** Renames a saved setup (not Default or the Auto-save). */
    fun renameConfig(id: String, uid: String, name: String) {
        val n = cleanName(name) ?: return
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0 || outputs[o].isDefault(id) || outputs[o].isAutoSave(id)) return
        setOutput(o, outputs[o].copy(configs = outputs[o].configs.map { if (it.id == id) it.copy(name = n) else it }))
        if (uid == outputUID && current.id == id) current = current.copy(name = n)
        scheduleSave()
    }

    /**
     * Deletes a setup (not Default). If it was checked, the setup the Auto-save started from (when
     * deleting the Auto-save) or Default is checked and loads.
     */
    fun deleteConfig(id: String, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0 || outputs[o].isDefault(id)) return
        val before = outputs[o]
        val source = if (before.isAutoSave(id)) before.autoSaveSourceID else null
        var out = before.copy(configs = before.configs.filter { it.id != id })
        if (before.isAutoSave(id)) out = out.copy(autoSaveID = null, autoSaveSourceID = null)
        if (out.autoSaveSourceID == id) out = out.copy(autoSaveSourceID = null)
        val wasChecked = out.activeID == id
        if (wasChecked) {
            val next = source?.takeIf { s -> out.configs.any { it.id == s } } ?: out.defaultID ?: out.configs[0].id
            out = out.copy(activeID = next)
        }
        setOutput(o, out)
        if (wasChecked && uid == outputUID) current = out.active
        changed()
    }

    /** Gives an output its color the first time it is seen: the next shade of its kind's colors. */
    private fun assignSlot(uid: String) {
        val kind = OutputKind.ofUid(uid)
        if (outputSlots[uid]?.kind == kind) return
        val taken = outputSlots.values.filter { it.kind == kind }.map { it.index }.toSet()
        var i = 0
        while (i in taken) i++
        outputSlots = outputSlots + (uid to OutputSlot(kind, i))
    }

    /** The output changed: load the last setup used on it (Default for a new output). */
    private fun outputChanged(o: OutputInfo) {
        assignSlot(o.uid)
        if (o.uid == outputUID) {
            if (outputName != o.name) outputName = o.name
            val i = outputIndex
            if (i >= 0 && outputs[i].name != o.name) setOutput(i, outputs[i].copy(name = o.name))
            return
        }
        val isNew = outputs.none { it.uid == o.uid }
        val i = outputs.indexOfFirst { it.uid == o.uid }.takeIf { it >= 0 } ?: addOutput(o.uid, o.name)
        if (outputs[i].name != o.name) setOutput(i, outputs[i].copy(name = o.name))
        // Set before the switch, so the engine never gets older settings in between.
        current = outputs[i].active
        outputName = o.name
        outputUID = o.uid
        if (parametricOnForFirstOutput) {
            parametricOnForFirstOutput = false
            if (isNew) edit(Setups.withParametricOn(current))
        }
        Log.i(TAG, "output ${o.name} -> ${current.name}")
        changed()
    }

    // ---- Change Output ----

    /** The engine can play on an output of its own choosing (the Full engine). */
    val choosesOutput: Boolean get() = engine?.choosesOutput == true

    /** Plays on output device [deviceId] (the Full engine). */
    fun playOn(deviceId: Int) {
        engine?.playOn(deviceId)
    }

    /** Stops the engine, as the notification's Stop does. */
    fun stop() {
        if (!::appContext.isInitialized) return
        appContext.startService(Intent(appContext, EqService::class.java).setAction(EqService.ACTION_STOP))
    }

    // ---- engine ----

    fun refreshSetup() {
        if (::appContext.isInitialized) setup = SetupState.read(appContext)
    }

    fun chooseEngine(kind: EngineKind) {
        engineChoice = kind
        if (kind == EngineKind.FULL) fullFailure = null
        stopped = false
        scheduleSave()
    }

    /** Try the Full engine again after it failed. */
    fun retryFull() {
        fullFailure = null
        stopped = false
    }

    fun beginStart(kind: EngineKind) {
        starting = kind
        startingSince = System.currentTimeMillis()
    }

    fun startAgain() {
        stopped = false
        if (engineChoice == EngineKind.FULL) fullFailure = null
    }

    /** The service has an engine ready: start it and push the settings. */
    fun attach(e: EqEngine) {
        engine?.let { old -> runCatching { old.stop() } }
        engine = e
        try {
            e.start()
        } catch (ex: Exception) {
            Log.e(TAG, "engine start failed", ex)
            engine = null
            runningKind = null
            starting = null
            if (e.kind == EngineKind.FULL) fullFailure = "The Full engine couldn't start: ${ex.message}"
            return
        }
        runningKind = e.kind
        starting = null
        stopped = false
        distortion.reset()
        pushNow()
    }

    fun detach() {
        engine?.let { runCatching { it.stop() } }
        engine = null
        runningKind = null
        status = null
        starting = null
    }

    fun stoppedByUser() {
        detach()
        stopped = true
    }

    fun engineFailed(kind: EngineKind, why: String) {
        Log.w(TAG, "$kind failed: $why")
        if (kind == EngineKind.FULL) fullFailure = why
        if (engine?.kind == kind) detach()
        if (starting == kind) starting = null
    }

    // ---- parameters ----

    private fun changed() {
        push()
        scheduleSave()
    }

    /** At most ~30 pushes a second while dragging; the last one always goes out. */
    private fun push() {
        val now = System.currentTimeMillis()
        if (now - lastPush >= 33) {
            pushNow()
        } else if (pushJob?.isActive != true) {
            pushJob = scope.launch {
                delay(33 - (now - lastPush))
                pushNow()
            }
        }
    }

    private val guardCut: Double get() = if (active.preamp.distortionGuard) distortion.appliedCutDB else 0.0

    private fun pushNow() {
        lastPush = System.currentTimeMillis()
        val e = engine ?: return
        val p = current
        pushedGuardCut = guardCut
        // The Full engine's guard is a low shelf after the EQ's own filters; the gain stays as set.
        val shelf: List<EQBand> = if (e.kind == EngineKind.FULL && p.preamp.distortionGuard) listOfNotNull(distortion.shelf) else emptyList()
        e.apply(EngineParams(
            bands = p.activeBands + shelf,
            gainDB = p.preamp.gainDB,
            crossfeed = p.activeCrossfeed,
            guard = p.preamp.distortionGuard,
            bypass = bypass,
        ))
    }

    // ---- 10 Hz ----

    private fun tick() {
        // A Simple start that never arrived (the service didn't start): let the activity try again.
        if (starting == EngineKind.SIMPLE && engine == null && System.currentTimeMillis() - startingSince > 30_000) starting = null
        val e = engine ?: return
        val s = try { e.tick() } catch (ex: Exception) { Log.e(TAG, "tick", ex); return }
        status = s

        val out = s.output
        if (out != null && out.uid != lastRouteUID) {
            lastRouteUID = out.uid
            outputChanged(out)
        }

        val m = s.meters ?: return
        if (bypass) return
        val pre = active.preamp
        // Paused: feed silence so the guard gives the bass back while nothing is heard.
        val bass = if (m.receiving) m.eqBassPeakDB else -180.0
        if (pre.distortionGuard) distortion.update(bass, pre.gainDB, 0.1)
        else if (distortion.bassCutDB > 0) distortion.reset()
        if (guardDB != guardCut) guardDB = guardCut
        if (guardCut != pushedGuardCut) pushNow()
    }

    // ---- persistence ----

    private fun write(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    private fun scheduleSave() {
        if (!::appContext.isInitialized) return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1000)
            // Older builds read the settings in use as their only group.
            val group = current.copy(pinnedOutputs = emptyList())
            val state = json.encodeToString(Saved.serializer(), Saved(listOf(group), group.id, bypass, presets, engineChoice, DEFAULTS))
            val outs = json.encodeToString(SavedOutputs.serializer(), SavedOutputs(outputs, current, outputUID, outputName,
                emptyList(), legacyGroups, outputSlots))
            withContext(Dispatchers.IO) {
                try {
                    write(stateFile, state)
                    write(outputsFile, outs)
                } catch (ex: Exception) {
                    Log.e(TAG, "save failed", ex)
                }
            }
        }
    }
}
