package com.hreinsson.audiomaxxer.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hreinsson.audiomaxxer.StartTile
import com.hreinsson.audiomaxxer.audio.ConnectionLog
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
 * The settings in use ([current]) are a working copy: edits stay there until they are saved
 * (overwrite the checked setup, or save as a new one). Choosing a setup or an output loads its
 * saved version.
 */
object AppModel {
    private const val TAG = "amx.model"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---- state ----

    /** Saved setups, per output. Edits don't change them; saving does. */
    var outputs by mutableStateOf(listOf<OutputConfigs>())
        private set
    /**
     * The settings in use, with unsaved changes. Loaded from the current output's checked setup
     * (same id); an output with no saved setups keeps those in use before it was chosen.
     * New installs start on a flat "1" with only the parametric EQ on.
     */
    var current by mutableStateOf(Setups.newOutputSetup())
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
    var introDropdownShown = false
    var introTipShown = false

    /** Outputs answered "Not now" when new outputs were asked about (before 0.4.0): unused now, kept in outputs.json for older builds. */
    private var declined = setOf<String>()
    /**
     * The output already given its setup "1" (or forgotten) while it is the output, until another
     * one is used: it isn't given one again before then.
     */
    private var askedUID: String? = null
    /** 0.1.0 groups that weren't in use and had no output: they join the first output saved. */
    private var legacyGroups = listOf<Profile>()
    /** Nothing saved yet: the first output seen gets the settings without asking. */
    private var startedFresh = false
    /** Unsaved changes of outputs left since the app started, by output: back on it they're still there. */
    private val drafts = HashMap<String, Profile>()
    private var lastRouteUID: String? = null
    private var routeChangedAt = 0L
    /** An engine was running with a known output at the last tick. */
    private var processing = false

    /** The engine the user picked (Full by default). */
    var engineChoice by mutableStateOf(EngineKind.FULL)
        private set
    var setup by mutableStateOf(SetupState(dump = false, projectMedia = false, recordAudio = false))
        private set
    /** Why the Full engine isn't running, until the user tries again. */
    var fullFailure by mutableStateOf<String?>(null)
        private set
    /** The Full engine ran and Android ended its capture; opening the app may start it again. */
    private var fullEnded = false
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

    /**
     * The app is on screen. In the background nobody sees the meters, and publishing them would make
     * Compose track changes 10 times a second.
     */
    private var visible = false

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
        /** 1: new installs start on Pre-made 1. Saves from the first 0.1.0 build have 0. */
        val defaults: Int = 0,
    )

    /** Kept apart from state.json, so an older build opened in between can't drop them. */
    @Serializable
    private data class SavedOutputs(
        val outputs: List<OutputConfigs>,
        /** The settings in use, with unsaved changes. */
        val current: Profile,
        val outputUID: String = "",
        val outputName: String = "",
        val declined: List<String> = emptyList(),
        val legacyGroups: List<Profile> = emptyList(),
        val slots: Map<String, OutputSlot> = emptyMap(),
    )

    /**
     * 0.3.0's outputs.json also marks each output's "Default" setup (flat, everything off) with
     * `defaultID`. This build doesn't write it, so it is only found on the first launch after
     * updating from 0.3.0 (see [Setups.tidy030]).
     */
    @Serializable
    private data class Saved030(val outputs: List<Output030> = emptyList()) {
        @Serializable
        data class Output030(val uid: String, val defaultID: String? = null)
    }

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
        val text = if (outputsFile.exists()) read("outputs.json") { outputsFile.readText() } else null
        val o = text?.let { t -> read("outputs.json") { json.decodeFromString<SavedOutputs>(t) } }
        if (o != null) {
            val defaults = read("0.3.0's Defaults") { json.decodeFromString<Saved030>(text) }?.outputs.orEmpty()
                .mapNotNull { out -> out.defaultID?.let { out.uid to it } }.toMap()
            val (outs, dropped) = Setups.tidy030(o.outputs.filter { it.configs.isNotEmpty() }, defaults)
            outputs = outs.map { it.copy(configs = it.configs.map(Profile::normalized)) }
            current = o.current.normalized()
            outputUID = o.outputUID
            outputName = o.outputName
            declined = o.declined.toSet()
            legacyGroups = o.legacyGroups.map(Profile::normalized)
            outputSlots = o.slots
            if (dropped > 0) {
                Log.i(TAG, "update from 0.3.0: removed $dropped unused Default setup(s)")
                scheduleSave()
            }
        } else {
            // From groups: each group's outputs get it as their setup, the group in use stays in
            // use, and the other groups join the first output saved.
            var groups = s?.profiles.orEmpty().map(Profile::normalized)
            if (s != null && s.defaults < 1 && groups.size == 1 && isUntouched(groups[0])) {
                // 0.1.0 started flat; an install nobody has changed gets the new default once.
                groups = listOf(Premade.default.appliedTo(groups[0]))
            }
            val m = Setups.fromGroups(groups, s?.activeID)
            outputs = m.outputs
            m.current?.let { current = it }
            legacyGroups = m.legacyGroups
            startedFresh = groups.isEmpty()
            if (groups.isNotEmpty()) {
                Log.i(TAG, "moved ${groups.size} group(s) to setups: ${m.outputs.size} output(s), ${m.legacyGroups.size} waiting")
                scheduleSave()
            }
        }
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

    /** The settings in use: what every control edits. */
    val active: Profile get() = current

    fun updateActive(change: (Profile) -> Profile) {
        current = change(current)
        changed()
    }

    fun layer(id: String): EQLayer = current.layers.firstOrNull { it.id == id } ?: current.layers[0]

    fun updateLayer(id: String, change: (EQLayer) -> EQLayer) =
        updateActive { p -> p.copy(layers = p.layers.map { if (it.id == id) change(it) else it }) }

    fun turnEq(off: Boolean) {
        bypass = off
        changed()
    }

    /** Loads a built-in setup into the settings in use; a setup keeps its name. Turns the EQ on, so it is heard. */
    fun load(premade: Premade) {
        current = premade.appliedTo(current)
        bypass = false
        changed()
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

    /** The current output's saved setups, if it has any. */
    val currentOutput: OutputConfigs? get() = outputs.firstOrNull { it.uid == outputUID }

    private val outputIndex: Int get() = outputs.indexOfFirst { it.uid == outputUID }

    /** The current output's checked setup, as saved. */
    val checkedConfig: Profile? get() = currentOutput?.active

    /** The settings in use differ from the current output's checked setup. */
    val hasUnsavedChanges: Boolean get() = checkedConfig?.let { !Setups.sameSettings(current, it) } ?: false

    /** An output's color (null until it has been seen as the output). */
    fun color(ofOutput: String) = outputSlots[ofOutput]?.color

    /** The name a new setup gets by default. */
    val nextConfigNameForCurrentOutput: String
        get() = Setups.nextConfigName(currentOutput?.configs?.map { it.name }.orEmpty())

    private fun setOutput(i: Int, o: OutputConfigs) {
        outputs = outputs.toMutableList().also { it[i] = o }
    }

    private fun cleanName(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() }

    /** Gives the current output, which has no setups, its setup "1" ([Setups.newOutputSetup]) and loads it. */
    private fun startCurrentOutput() {
        if (outputUID.isEmpty() || outputIndex >= 0) return
        current = Setups.newOutputSetup()
        saveForCurrentOutput()
    }

    /** Saves the settings in use as the current output's first setup. From then on using the output loads them. */
    fun saveForCurrentOutput(name: String? = null) {
        if (outputUID.isEmpty() || outputIndex >= 0) return
        // Same ids as `current`, so the screen stays on the EQ being edited.
        val c = current.copy(name = cleanName(name) ?: Setups.nextConfigName(emptyList()), pinnedOutputs = emptyList())
        current = c
        val configs = mutableListOf(c)
        for (g in legacyGroups) configs += g.copy(name = Setups.configName(g.name, configs.map { it.name }))
        legacyGroups = emptyList()
        declined = declined - outputUID
        Log.i(TAG, "saved settings for $outputName")
        outputs = outputs + OutputConfigs(outputUID, outputName, configs, c.id)
        changed()
    }

    /** Writes the settings in use over the current output's checked setup. */
    fun overwriteCheckedConfig() {
        val o = outputIndex
        if (o < 0) return
        val out = outputs[o]
        val i = out.configs.indexOfFirst { it.id == out.activeID }
        if (i < 0) return
        val c = current.copy(id = out.activeID, name = out.configs[i].name, pinnedOutputs = emptyList())
        current = c
        setOutput(o, out.copy(configs = out.configs.toMutableList().also { it[i] = c }))
        Log.i(TAG, "saved ${c.name} for $outputName")
        changed()
    }

    /**
     * Saves the settings in use as a new setup of the current output and checks it; the setup
     * they came from keeps its saved version. With no saved setups, it is the output's first.
     */
    fun saveAsNewConfig(name: String) {
        val o = outputIndex
        if (o < 0) { saveForCurrentOutput(name); return }
        val out = outputs[o]
        // Layer ids stay, so the screen stays on the EQ being edited.
        val c = current.copy(id = newId(), name = cleanName(name) ?: Setups.nextConfigName(out.configs.map { it.name }),
            pinnedOutputs = emptyList())
        current = c
        setOutput(o, out.copy(configs = out.configs + c, activeID = c.id, autoLoadID = null))
        Log.i(TAG, "saved new ${c.name} for $outputName")
        changed()
    }

    /** Loads the current output's checked setup as saved, dropping unsaved changes. */
    private fun loadCheckedConfig() {
        val o = outputIndex
        if (o < 0) return
        drafts.remove(outputUID)
        current = outputs[o].active
    }

    /** Checks [id] among [uid]'s setups. For the current output it is loaded now, as saved (the checked one too: that drops unsaved changes). */
    fun selectConfig(id: String, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0 || outputs[o].configs.none { it.id == id }) return
        setOutput(o, outputs[o].copy(activeID = id, autoLoadID = null))  // the last one picked auto-loads
        drafts.remove(uid)
        if (uid == outputUID) loadCheckedConfig()
        changed()
    }

    /** Makes [id] the setup [uid] loads whenever it is used, without loading it now. */
    fun setAutoLoad(id: String, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0 || outputs[o].configs.none { it.id == id }) return
        setOutput(o, outputs[o].copy(autoLoadID = if (id == outputs[o].activeID) null else id))
        Log.i(TAG, "auto-load ${outputs[o].autoLoad.name} for ${outputs[o].name}")
        scheduleSave()
    }

    /** Loads the current output's Auto-load setup when it was set apart from the checked one (processing started again). */
    private fun applyAutoLoad() {
        val o = outputIndex
        if (o < 0) return
        val id = outputs[o].autoLoadID ?: return
        setOutput(o, outputs[o].copy(autoLoadID = null, activeID = if (outputs[o].configs.any { it.id == id }) id else outputs[o].activeID))
        loadCheckedConfig()
        Log.i(TAG, "auto-loaded ${current.name} for $outputName")
        changed()
    }

    /** Adds a setup to [uid] (flat, or a copy of [source]) and checks it. */
    fun addConfig(uid: String, source: Profile? = null) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0) return
        val out = outputs[o]
        val base = source ?: Profile(name = "")
        val p = base.copy(
            id = newId(),
            name = source?.let { it.name + " copy" } ?: Setups.nextConfigName(out.configs.map { it.name }),
            pinnedOutputs = emptyList(),
            layers = base.layers.map { it.copy(id = newId()) },
        )
        setOutput(o, out.copy(configs = out.configs + p, activeID = p.id, autoLoadID = null))
        drafts.remove(uid)
        if (uid == outputUID) loadCheckedConfig()
        changed()
    }

    fun renameConfig(id: String, uid: String, name: String) {
        val n = cleanName(name) ?: return
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0) return
        setOutput(o, outputs[o].copy(configs = outputs[o].configs.map { if (it.id == id) it.copy(name = n) else it }))
        if (uid == outputUID && current.id == id) current = current.copy(name = n)
        drafts[uid]?.takeIf { it.id == id }?.let { drafts[uid] = it.copy(name = n) }
        scheduleSave()
    }

    /** Deletes a setup. Deleting an output's last one forgets the output. */
    fun deleteConfig(id: String, uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0) return
        if (outputs[o].configs.size <= 1) { forgetOutput(uid); return }
        var out = outputs[o].copy(configs = outputs[o].configs.filter { it.id != id })
        if (out.autoLoadID == id) out = out.copy(autoLoadID = null)
        val lostChecked = out.configs.none { it.id == out.activeID }
        if (lostChecked) out = out.copy(activeID = out.configs[0].id)
        setOutput(o, out)
        if (lostChecked) {
            drafts.remove(uid)
            if (uid == outputUID) loadCheckedConfig()
        }
        changed()
    }

    /**
     * Drops an output's setups: it gets a new setup "1" the next time it is used. If it is the
     * current output, its settings stay in use (with no setup until then).
     */
    fun forgetOutput(uid: String) {
        val o = outputs.indexOfFirst { it.uid == uid }
        if (o < 0) return
        if (uid == outputUID) askedUID = uid
        drafts.remove(uid)
        declined = declined - uid
        outputs = outputs.filterIndexed { i, _ -> i != o }
        scheduleSave()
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

    /** The output changed: load its Auto-load setup, or keep the settings in use. */
    private fun outputChanged(o: OutputInfo) {
        assignSlot(o.uid)
        if (o.uid == outputUID) {
            if (outputName != o.name) outputName = o.name
            val i = outputIndex
            if (i >= 0 && outputs[i].name != o.name) setOutput(i, outputs[i].copy(name = o.name))
            return
        }
        // Unsaved changes are kept for when this output comes back.
        if (outputIndex >= 0 && hasUnsavedChanges) drafts[outputUID] = current
        // An output with setups loads its Auto-load one (or its unsaved changes to it); one with
        // none keeps the settings in use.
        val i = outputs.indexOfFirst { it.uid == o.uid }
        if (i >= 0) {
            val saved = outputs[i].autoLoad
            setOutput(i, outputs[i].copy(name = o.name, activeID = saved.id, autoLoadID = null))
            val d = drafts.remove(o.uid)
            current = if (d != null && d.id == saved.id) d else saved
        }
        outputName = o.name
        outputUID = o.uid
        askedUID = null
        ConnectionLog.add("output ${o.name} -> ${currentOutput?.active?.name ?: "settings in use"}")
        processing = true
        if (startedFresh) {
            // A new install: the first output gets the (flat) settings right away.
            startedFresh = false
            if (outputs.isEmpty()) startCurrentOutput()
        }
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
        stopped = false
        if (kind == EngineKind.FULL) fullFailure = null
        starting = kind
        startingSince = System.currentTimeMillis()
        StartTile.refresh()
    }

    fun startAgain() {
        stopped = false
        if (engineChoice == EngineKind.FULL) fullFailure = null
    }

    /** The engine the Start button starts: Full if it is chosen and set up, even if it failed before. */
    val buttonEngine: EngineKind
        get() = if (engineChoice == EngineKind.FULL && setup.fullReady) EngineKind.FULL else EngineKind.SIMPLE

    /**
     * The Start button (the tile, the icon's shortcut): starts the engine, or restarts its audio if
     * it runs. False if only an activity can: the Full engine isn't running, or Android doesn't
     * allow starting from the background now.
     */
    fun startFromButton(): Boolean {
        refreshSetup()
        ConnectionLog.add("Start button: $stateForLog")
        val e = engine
        if (e != null && e.kind == buttonEngine) {
            try {
                e.restart()
            } catch (ex: Exception) {
                Log.e(TAG, "restart failed", ex)
            }
            pushNow()
            return true
        }
        if (buttonEngine == EngineKind.FULL) return false
        return try {
            EqService.startSimple(appContext)
            beginStart(EngineKind.SIMPLE)
            true
        } catch (ex: Exception) {
            ConnectionLog.add("starting in the background wasn't allowed: ${ex.message}")
            false
        }
    }

    fun appOpened() {
        visible = true
        refreshSetup()
        if (engine == null && !stopped && starting == null) ConnectionLog.add("app opened with no engine running: starting it")
        // Back to Full by itself only when Android doesn't ask about capturing each time.
        if (fullEnded && setup.projectMedia) {
            ConnectionLog.add("app opened: going back to the Full engine")
            fullEnded = false
            fullFailure = null
        }
    }

    fun appHidden() {
        visible = false
    }

    private var lastDetail = ""
    private val stateForLog: String
        get() = when (runningKind) {
            EngineKind.FULL -> "Full engine, $lastDetail"
            EngineKind.SIMPLE -> lastDetail
            null -> if (stopped) "stopped" else "no engine running"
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
            ConnectionLog.add("the ${e.kind.label} engine couldn't start: ${ex.message}")
            StartTile.refresh()
            return
        }
        runningKind = e.kind
        starting = null
        stopped = false
        if (e.kind == EngineKind.FULL) fullEnded = false
        ConnectionLog.add("${e.kind.label} engine started")
        StartTile.refresh()
        distortion.reset()
        pushNow()
    }

    fun detach() {
        engine?.let {
            ConnectionLog.add("${it.kind.label} engine stopped, was: $lastDetail")
            ConnectionLog.engineStopped(stateForLog)
            runCatching { it.stop() }
        }
        engine = null
        runningKind = null
        status = null
        starting = null
        processing = false
        lastDetail = ""
        StartTile.refresh()
    }

    fun stoppedByUser() {
        detach()
        stopped = true
    }

    /** [ended]: it ran, and Android ended it. */
    fun engineFailed(kind: EngineKind, why: String, ended: Boolean = false) {
        ConnectionLog.add("${kind.label} engine failed: $why")
        if (kind == EngineKind.FULL) { fullFailure = why; fullEnded = ended }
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
        if (visible) status = s
        lastDetail = "${s.detail}, ${s.sessions} session(s)"
        ConnectionLog.beat { stateForLog }

        val now = SystemClock.elapsedRealtime()
        val out = s.output
        if (out != null && out.uid != lastRouteUID) {
            lastRouteUID = out.uid
            routeChangedAt = now
            outputChanged(out)
        }
        // Started again on the same output: its Auto-load setup, if one was set apart from the checked one.
        if ((out != null) != processing) {
            processing = out != null
            if (processing && outputUID == out?.uid) applyAutoLoad()
        }
        // An output with no setups (used for the first time) gets a flat setup "1", without asking,
        // once it has stayed a second (outputs flicker while they change).
        if (outputIndex < 0 && outputUID.isNotEmpty() && outputUID == out?.uid && askedUID != outputUID &&
            now - routeChangedAt >= 1000) {
            askedUID = outputUID
            startCurrentOutput()
        }

        val m = s.meters ?: return
        if (bypass) return
        val pre = active.preamp
        // Paused: feed silence so the guard gives the bass back while nothing is heard.
        val bass = if (m.receiving) m.eqBassPeakDB else -180.0
        if (pre.distortionGuard) distortion.update(bass, pre.gainDB, 0.1)
        else if (distortion.bassCutDB > 0) distortion.reset()
        if (visible && guardDB != guardCut) guardDB = guardCut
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
                declined.sorted(), legacyGroups, outputSlots))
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
