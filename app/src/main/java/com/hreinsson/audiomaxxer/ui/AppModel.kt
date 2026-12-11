package com.hreinsson.audiomaxxer.ui

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.EngineParams
import com.hreinsson.audiomaxxer.audio.EngineStatus
import com.hreinsson.audiomaxxer.audio.EqEngine
import com.hreinsson.audiomaxxer.audio.SetupState
import com.hreinsson.audiomaxxer.dsp.DistortionGuard
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.EQPreset
import com.hreinsson.audiomaxxer.dsp.LayerKind
import com.hreinsson.audiomaxxer.dsp.PinnedOutput
import com.hreinsson.audiomaxxer.dsp.Premade
import com.hreinsson.audiomaxxer.dsp.PreampSettings
import com.hreinsson.audiomaxxer.dsp.Profile
import com.hreinsson.audiomaxxer.dsp.loading
import com.hreinsson.audiomaxxer.dsp.newId
import com.hreinsson.audiomaxxer.dsp.sameSettings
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
 * Groups, saved EQs, the engine and persistence: the iOS app's AppModel. All state is Compose
 * state, changed on the main thread.
 */
object AppModel {
    private const val TAG = "amx.model"
    const val FIRST_GROUP_NAME = "Group 1"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // ---- state ----

    var profiles by mutableStateOf(listOf(Premade.default.appliedTo(Profile(name = FIRST_GROUP_NAME))))
        private set
    var activeId by mutableStateOf(profiles[0].id)
        private set
    /** Global A/B switch: everything off (flat, unity gain). */
    var bypass by mutableStateOf(false)
        private set
    /** Saved EQs, shared by all groups. */
    var presets by mutableStateOf(listOf<EQPreset>())
        private set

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
    private var lastOutputUid: String? = null
    private var saveJob: Job? = null
    private var pushJob: Job? = null
    private var lastPush = 0L
    private var started = false

    @Serializable
    private data class Saved(
        val profiles: List<Profile>,
        val activeID: String,
        val bypass: Boolean = false,
        val presets: List<EQPreset> = emptyList(),
        val engine: EngineKind = EngineKind.FULL,
        /** 1: new installs start on Pre-made 1. Saves from the first 0.1.0 build have 0. */
        val defaults: Int = 0,
    )

    private const val DEFAULTS = 1

    private val stateFile: File get() = File(appContext.filesDir, "state.json")

    fun init(context: Context) {
        if (started) return
        started = true
        appContext = context.applicationContext
        try {
            if (stateFile.exists()) {
                val s = json.decodeFromString<Saved>(stateFile.readText())
                if (s.profiles.isNotEmpty()) {
                    profiles = s.profiles.map { it.normalized() }
                    activeId = if (profiles.any { it.id == s.activeID }) s.activeID else profiles[0].id
                    bypass = s.bypass
                    presets = s.presets
                    engineChoice = s.engine
                }
                if (s.defaults < 1 && profiles.size == 1 && isUntouched(profiles[0])) {
                    // 0.1.0 started flat; an install nobody has changed gets the new default once.
                    profiles = listOf(Premade.default.appliedTo(profiles[0]))
                    activeId = profiles[0].id
                    scheduleSave()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "couldn't read the saved state", e)
        }
        refreshSetup()
        scope.launch {
            while (isActive) {
                tick()
                delay(100)
            }
        }
    }

    /** Nothing audible and nothing chosen: what 0.1.0 started with. */
    private fun isUntouched(p: Profile): Boolean =
        p.activeBands.isEmpty() && p.activeCrossfeed == null && p.preamp == PreampSettings() &&
            p.layers.none { it.autoEq != null } && p.pinnedOutputs.isEmpty() && presets.isEmpty()

    // ---- active group ----

    val active: Profile get() = profiles.firstOrNull { it.id == activeId } ?: profiles[0]

    fun updateActive(change: (Profile) -> Profile) {
        val a = active
        profiles = profiles.map { if (it.id == a.id) change(it) else it }
        changed()
    }

    fun layer(id: String): EQLayer = active.layers.firstOrNull { it.id == id } ?: active.layers[0]

    fun updateLayer(id: String, change: (EQLayer) -> EQLayer) =
        updateActive { p -> p.copy(layers = p.layers.map { if (it.id == id) change(it) else it }) }

    fun setActive(id: String) {
        if (id == activeId) return
        activeId = id
        changed()
    }

    fun turnEq(off: Boolean) {
        bypass = off
        changed()
    }

    /** "Group n" with the lowest n no group uses. */
    val nextProfileName: String
        get() {
            val taken = profiles.map { it.name }.toSet()
            var n = 1
            while ("Group $n" in taken) n++
            return "Group $n"
        }

    fun addProfile(name: String, copying: Profile? = null) {
        val p = (copying ?: Profile(name = name)).let { src ->
            src.copy(id = newId(), name = name, pinnedOutputs = emptyList(), layers = src.layers.map { it.copy(id = newId()) })
        }
        profiles = profiles + p
        activeId = p.id
        changed()
    }

    fun renameProfile(id: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        profiles = profiles.map { if (it.id == id) it.copy(name = n) else it }
        changed()
    }

    fun deleteProfile(id: String) {
        if (profiles.size <= 1) return
        profiles = profiles.filter { it.id != id }
        if (profiles.none { it.id == activeId }) activeId = profiles[0].id
        changed()
    }

    /** Loads a built-in setup into the active group. Turns the EQ on, so it is heard. */
    fun load(premade: Premade) {
        updateActive { premade.appliedTo(it) }
        bypass = false
        changed()
    }

    // ---- AutoEq ----

    fun setAutoEq(chosen: EQLayer) {
        val i = active.autoEqIndex
        if (i < 0) return
        updateLayer(active.layers[i].id) { it.copy(bands = chosen.bands, autoEq = chosen.autoEq, enabled = true) }
    }

    fun clearAutoEq() {
        val i = active.autoEqIndex
        if (i < 0) return
        updateLayer(active.layers[i].id) { it.copy(bands = emptyList(), autoEq = null) }
    }

    // ---- saved EQs ----

    fun presets(kind: LayerKind): List<EQPreset> {
        val g = EQPreset.Group.of(kind)
        return presets.filter { it.group == g }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    fun matchingPreset(layer: EQLayer): EQPreset? = presets(layer.kind).firstOrNull { it.layer.sameSettings(layer) }

    /** Saves the layer under [name], replacing a saved EQ of the same group and name. */
    fun savePreset(name: String, layerId: String) {
        val l = active.layers.firstOrNull { it.id == layerId } ?: return
        val n = name.trim()
        if (n.isEmpty() || (l.kind == LayerKind.AUTO_EQ && l.autoEq == null)) return
        val snapshot = l.copy(name = n, enabled = true)
        val g = EQPreset.Group.of(l.kind)
        val i = presets.indexOfFirst { it.group == g && it.name.equals(n, ignoreCase = true) }
        presets = if (i >= 0) presets.toMutableList().also { it[i] = it[i].copy(name = n, layer = snapshot) }
        else presets + EQPreset(name = n, layer = snapshot)
        scheduleSave()
    }

    fun loadPreset(p: EQPreset, layerId: String) {
        val l = active.layers.firstOrNull { it.id == layerId } ?: return
        if (EQPreset.Group.of(l.kind) != p.group) return
        updateLayer(layerId) { it.loading(p.layer) }
    }

    fun renamePreset(id: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        presets = presets.map { if (it.id == id) it.copy(name = n) else it }
        scheduleSave()
    }

    fun deletePreset(id: String) {
        presets = presets.filter { it.id != id }
        scheduleSave()
    }

    // ---- outputs ----

    val currentOutput get() = status?.output

    val isPinnedToCurrentOutput: Boolean
        get() = currentOutput?.let { o -> active.pinnedOutputs.any { it.uid == o.uid } } ?: false

    fun setPinnedToCurrentOutput(on: Boolean) {
        val o = currentOutput ?: return
        val a = active.id
        profiles = profiles.map { p ->
            val rest = p.pinnedOutputs.filter { it.uid != o.uid }
            p.copy(pinnedOutputs = if (on && p.id == a) rest + PinnedOutput(o.uid, o.name) else rest)
        }
        changed()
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
        val p = active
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

        s.output?.uid?.let { uid ->
            if (uid != lastOutputUid) {
                lastOutputUid = uid
                profiles.firstOrNull { p -> p.pinnedOutputs.any { it.uid == uid } }?.let { pinned ->
                    if (pinned.id != activeId) {
                        Log.i(TAG, "output ${s.output.name} -> ${pinned.name}")
                        setActive(pinned.id)
                    }
                }
            }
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

    private fun scheduleSave() {
        if (!::appContext.isInitialized) return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1000)
            val s = Saved(profiles, activeId, bypass, presets, engineChoice, DEFAULTS)
            val text = json.encodeToString(Saved.serializer(), s)
            withContext(Dispatchers.IO) {
                try {
                    val tmp = File(stateFile.parentFile, "state.json.tmp")
                    tmp.writeText(text)
                    tmp.renameTo(stateFile)
                } catch (ex: Exception) {
                    Log.e(TAG, "save failed", ex)
                }
            }
        }
    }
}
