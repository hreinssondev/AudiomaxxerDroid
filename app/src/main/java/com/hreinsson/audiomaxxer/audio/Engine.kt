package com.hreinsson.audiomaxxer.audio

import com.hreinsson.audiomaxxer.dsp.CrossfeedPreset
import com.hreinsson.audiomaxxer.dsp.EQBand
import kotlinx.serialization.Serializable

/** The two ways to run the EQ. */
@Serializable
enum class EngineKind(val label: String) {
    /** Capture + replay: the app's own DSP, exactly as on iOS (needs the one-time ADB setup). */
    FULL("Full"),
    /** Android's DynamicsProcessing effect: no setup, no delay; no crossfeed, approximate guard. */
    SIMPLE("Simple"),
}

/** What the engines are told to do. */
data class EngineParams(
    /** All audible filters, plus the Full engine's guard shelf. */
    val bands: List<EQBand>,
    val gainDB: Double,
    /** Full engine only. */
    val crossfeed: CrossfeedPreset?,
    /** Simple engine: its approximate guard (the Full engine's guard arrives as a band). */
    val guard: Boolean,
    /** EQ off: flat, unity gain, no crossfeed or guard. */
    val bypass: Boolean,
)

data class EngineStatus(
    val running: Boolean,
    /** Audio is arriving and being processed (Full), or effects are attached (Simple). */
    val active: Boolean,
    val output: OutputInfo?,
    /** One line on what's going on, for the status line. */
    val detail: String,
    /** Full engine: the meters; null for Simple. */
    val meters: NativeHost.Meters? = null,
    /** Apps playing now that the engine can't process. */
    val unprocessedApps: List<String> = emptyList(),
    /** Sessions the engine is attached to (Simple) or mutes (Full). */
    val sessions: Int = 0,
    /** Full engine: the device it plays on (0: not known). */
    val deviceId: Int = 0,
    /** Full engine: the output chosen in Change Output (0: where Android plays media). */
    val chosenDevice: Int = 0,
)

interface EqEngine {
    val kind: EngineKind
    fun start()
    fun stop()
    fun apply(params: EngineParams)
    /** Called ~10× a second on the main thread. */
    fun tick(): EngineStatus
    /** Restarts the audio where it is, in case it is silent (the Start button while running). */
    fun restart()
    /** It can play on an output of its own choosing ([playOn]). */
    val choosesOutput: Boolean get() = false
    /** Plays on output device [deviceId]; the output Android uses for media goes back to following Android. */
    fun playOn(deviceId: Int) {}
}
