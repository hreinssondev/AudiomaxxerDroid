package com.hreinsson.audiomaxxer

import com.hreinsson.audiomaxxer.audio.DpCurve
import com.hreinsson.audiomaxxer.audio.DumpParser
import com.hreinsson.audiomaxxer.dsp.AutoEq
import com.hreinsson.audiomaxxer.dsp.AutoEqSource
import com.hreinsson.audiomaxxer.dsp.Biquad
import com.hreinsson.audiomaxxer.dsp.CrossfeedPreset
import com.hreinsson.audiomaxxer.dsp.DistortionGuard
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQCurve
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.EQPreset
import com.hreinsson.audiomaxxer.dsp.FilterType
import com.hreinsson.audiomaxxer.dsp.LayerKind
import com.hreinsson.audiomaxxer.dsp.Premade
import com.hreinsson.audiomaxxer.dsp.Profile
import com.hreinsson.audiomaxxer.dsp.OutputConfigs
import com.hreinsson.audiomaxxer.dsp.PinnedOutput
import com.hreinsson.audiomaxxer.dsp.PreampSettings
import com.hreinsson.audiomaxxer.dsp.Setups
import com.hreinsson.audiomaxxer.dsp.sameSettings
import com.hreinsson.audiomaxxer.dsp.summary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val HD600 = """Preamp: -6.3 dB
Filter 1: ON LSC Fc 105 Hz Gain 6.5 dB Q 0.70
Filter 2: ON PK Fc 125 Hz Gain -2.7 dB Q 0.55
Filter 3: ON PK Fc 8445 Hz Gain 3.3 dB Q 1.61
Filter 4: ON PK Fc 522 Hz Gain 0.7 dB Q 1.02
Filter 5: ON PK Fc 1298 Hz Gain -1.2 dB Q 2.14
Filter 6: ON HSC Fc 10000 Hz Gain -3.1 dB Q 0.70
Filter 7: ON PK Fc 3158 Hz Gain -1.8 dB Q 3.67
Filter 8: ON PK Fc 2166 Hz Gain 0.9 dB Q 3.32
Filter 9: ON PK Fc 6639 Hz Gain 2.2 dB Q 5.82
Filter 10: ON PK Fc 5433 Hz Gain -1.2 dB Q 5.70"""

class BiquadTests {
    @Test fun peakGainAtCentre() {
        val c = Biquad.design(FilterType.PEAK, 1000.0, 6.0, 1.41, 48000.0)
        assertEquals(6.0, c.magnitudeDB(1000.0, 48000.0), 0.01)
        assertEquals(0.0, c.magnitudeDB(20.0, 48000.0), 0.05)
    }

    @Test fun shelves() {
        val ls = Biquad.design(FilterType.LOW_SHELF, 105.0, 6.5, 0.7, 48000.0)
        assertEquals(6.5, ls.magnitudeDB(15.0, 48000.0), 0.15)
        assertEquals(3.25, ls.magnitudeDB(105.0, 48000.0), 0.1)
        assertEquals(0.0, ls.magnitudeDB(5000.0, 48000.0), 0.05)
        val hs = Biquad.design(FilterType.HIGH_SHELF, 10000.0, -3.0, 0.7, 48000.0)
        assertEquals(-3.0, hs.magnitudeDB(20000.0, 48000.0), 0.3)
    }

    @Test fun curvePeak() {
        val bands = listOf(EQBand(type = FilterType.PEAK, frequency = 3000.0, gain = 5.0, q = 4.0),
            EQBand(type = FilterType.PEAK, frequency = 100.0, gain = -3.0, q = 1.0))
        assertEquals(5.0, EQCurve(bands, 48000.0).peakDB, 0.05)
        assertEquals(0.0, EQCurve(emptyList(), 48000.0).peakDB, 0.0)
    }

    @Test fun curveMatchesSectionSum() {
        val curve = EQCurve(AutoEq.parseParametric(HD600).bands, 44100.0)
        for (f in listOf(20.0, 105.0, 1000.0, 5433.0, 18000.0)) {
            val sum = curve.coefficients.sumOf { it.magnitudeDB(f, 44100.0) }
            assertEquals(sum, curve.gainDB(f), 1e-9)
        }
    }
}

class AutoEqTests {
    @Test fun parseParametric() {
        val (pre, bands) = AutoEq.parseParametric(HD600)
        assertEquals(-6.3, pre, 0.0)
        assertEquals(10, bands.size)
        assertEquals(FilterType.LOW_SHELF, bands[0].type)
        assertEquals(FilterType.HIGH_SHELF, bands[5].type)
        assertEquals(5.82, bands[8].q, 0.0)
        // AutoEq's own preamp is the curve's peak (rounded): ours should agree closely.
        assertEquals(6.3, EQCurve(bands, 48000.0).peakDB, 0.4)
    }

    @Test fun parseIndex() {
        val text = """
            # Index
            - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
            - [AAW x Custom Art Project 4+2 (bass filter)](./crinacle/711%20in-ear/AAW%20x%20Custom%20Art%20Project%204+2%20(bass%20filter)) by crinacle on 711
        """.trimIndent()
        val e = AutoEq.parseIndex(text)
        assertEquals(2, e.size)
        assertEquals("Sennheiser HD 600", e[0].name)
        assertEquals("oratory1990", e[0].source)
        assertEquals("https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/oratory1990/over-ear/Sennheiser%20HD%20600/Sennheiser%20HD%20600%20ParametricEQ.txt",
            e[0].parametricUrl)
        assertEquals("AAW x Custom Art Project 4+2 (bass filter)", e[1].name)
        assertEquals("crinacle on 711", e[1].source)
        assertTrue(e[1].path.endsWith("(bass%20filter)"))
        assertEquals(listOf("Sennheiser HD 600"), AutoEq.search(e, "hd 600").map { it.name })
    }
}

class ProfileTests {
    private val hd = EQLayer.autoEq(AutoEqSource("HD 600", "o", -6.3), AutoEq.parseParametric(HD600).bands)

    @Test fun layering() {
        var p = Profile(name = "x")
        assertEquals(listOf(LayerKind.PARAMETRIC, LayerKind.GRAPHIC10, LayerKind.AUTO_EQ, LayerKind.CROSSFEED), p.layers.map { it.kind })
        assertEquals(5, p.layers[0].bands.size)
        assertNull(p.layers[2].autoEq)
        assertTrue("five flat bands, a flat graphic EQ and no headphone yet", p.activeBands.isEmpty())
        assertFalse("crossfeed starts off", p.layers[3].enabled)
        assertEquals(CrossfeedPreset.DEFAULT, p.layers[3].crossfeedPreset)
        assertNull(p.activeCrossfeed)

        fun set(i: Int, l: EQLayer) { p = p.copy(layers = p.layers.toMutableList().also { it[i] = l }) }
        set(3, p.layers[3].copy(enabled = true, crossfeed = CrossfeedPreset.RELAX))
        assertEquals(CrossfeedPreset.RELAX, p.activeCrossfeed)
        assertTrue("crossfeed adds no filters", p.activeBands.isEmpty())
        set(0, p.layers[0].copy(bands = p.layers[0].bands.mapIndexed { i, b -> if (i == 2) b.copy(gain = 2.0) else b }))
        set(1, p.layers[1].copy(gains = p.layers[1].gains.mapIndexed { i, g -> if (i == 0) 3.0 else g }))
        set(2, hd)
        assertEquals("AutoEq", p.layers[2].name)
        assertEquals(12, p.activeBands.size)
        set(2, p.layers[2].copy(enabled = false))
        assertEquals(2, p.activeBands.size)
        set(0, p.layers[0].copy(enabled = false))
        set(1, p.layers[1].copy(enabled = false))
        set(2, p.layers[2].copy(enabled = true))
        assertEquals(10, p.activeBands.size)
    }

    @Test fun graphicKindSwitchKeepsTheCurve() {
        val start = listOf(6.0, 6.0, 3.0, 0.0, 0.0, 0.0, -2.0, -4.0, -4.0, 0.0)
        var l = EQLayer.make(LayerKind.GRAPHIC10).copy(gains = start)
        l = l.withGraphicKind(LayerKind.GRAPHIC32)
        assertEquals(LayerKind.GRAPHIC32, l.kind)
        assertEquals(32, l.gains.size)
        assertEquals("below 32 Hz holds the first band", 6.0, l.gains[0], 0.0)
        val fs = LayerKind.GRAPHIC32.graphicFrequencies
        val at1k = fs.indices.minBy { abs(fs[it] - 1000) }
        assertEquals(0.0, l.gains[at1k], 0.5)
        val at6k = fs.indices.minBy { abs(fs[it] - 6000) }
        assertEquals(-4.0, l.gains[at6k], 0.5)
        l = l.withGraphicKind(LayerKind.GRAPHIC10)
        for ((a, b) in l.gains.zip(start)) assertEquals("there and back stays within one 0.5 dB step", b, a, 0.5)
    }

    @Test fun normalize() {
        val extra = EQLayer.make(LayerKind.PARAMETRIC, "Parametric 2").let { e ->
            e.copy(bands = e.bands.mapIndexed { i, b -> if (i == 1) b.copy(gain = -3.0) else b })
        }
        val g32 = EQLayer.make(LayerKind.GRAPHIC32).let { it.copy(gains = it.gains.mapIndexed { i, g -> if (i == 10) 2.0 else g }) }
        val g10 = EQLayer.make(LayerKind.GRAPHIC10).let { it.copy(gains = it.gains.mapIndexed { i, g -> if (i == 5) 1.0 else g }) }
        val p = Profile(name = "x", layers = listOf(EQLayer.make(LayerKind.PARAMETRIC), EQLayer.make(LayerKind.AUTO_EQ), g10, extra, hd, g32)).normalized()
        assertEquals(listOf(LayerKind.PARAMETRIC, LayerKind.GRAPHIC32, LayerKind.AUTO_EQ, LayerKind.CROSSFEED), p.layers.map { it.kind })
        assertEquals(listOf("Parametric", "Graphic EQ", "AutoEq", "Crossfeed"), p.layers.map { it.name })
        assertEquals("the extra layer's audible band joined", 6, p.layers[0].bands.size)
        assertEquals("the AutoEq layer with a headphone wins", "HD 600", p.layers[2].autoEq?.headphone)
        assertEquals(2.0, p.layers[1].gains[10], 0.0)
        val fs = LayerKind.GRAPHIC32.graphicFrequencies
        val at1k = fs.indices.minBy { abs(fs[it] - 1000) }
        assertEquals("the 10-band layer's 1 kHz boost was added in", 1.0, p.layers[1].gains[at1k], 0.5)
    }

    @Test fun graphic32() {
        val k = LayerKind.GRAPHIC32
        assertEquals(32, k.graphicFrequencies.size)
        assertEquals(20.0, k.graphicFrequencies.first(), 1e-9)
        assertEquals(20000.0, k.graphicFrequencies.last(), 1e-6)
        var l = EQLayer.make(k)
        assertTrue(l.isFlat)
        l = l.copy(gains = l.gains.mapIndexed { i, g -> if (i == 17) 4.0 else g })
        val curve = EQCurve(l.filters, 48000.0)
        assertEquals(4.0, curve.gainDB(k.graphicFrequencies[17]), 0.01)
        assertTrue(curve.gainDB(k.graphicFrequencies[18]) < 1.5)
    }

    @Test fun jsonRoundTripAndOldKeys() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val p = Profile(name = "x").copy(layers = Premade.premade1.layers)
        val again = json.decodeFromString<Profile>(json.encodeToString(Profile.serializer(), p))
        assertEquals(p, again)
        // The iOS key for the gain, the filter type codes and the crossfeed names.
        val text = json.encodeToString(Profile.serializer(), p)
        assertTrue(text.contains("\"manualDB\""))
        assertTrue(text.contains("\"PK\""))
        assertTrue(text.contains("\"bs2bDefault\""))
        // Unknown fields from older saves are ignored.
        val old = """{"id":"a","name":"Old","layers":[],"preamp":{"mode":"manual","manualDB":-4,"limiter":true}}"""
        val o = json.decodeFromString<Profile>(old).normalized()
        assertEquals(-4.0, o.preamp.gainDB, 0.0)
        assertTrue(o.preamp.distortionGuard)
        assertEquals(4, o.layers.size)
    }

    @Test fun premade1() {
        val p = Premade.default.appliedTo(Profile(name = "Group 1"))
        assertEquals("Group 1", p.name)
        assertEquals(3.5, p.preamp.gainDB, 0.0)
        assertFalse(p.preamp.distortionGuard)
        assertEquals(CrossfeedPreset.DEFAULT, p.activeCrossfeed)
        assertEquals(listOf(148.0, 45.0), p.activeBands.map { it.frequency })
        val again = Premade.default.appliedTo(Profile(name = "x"))
        assertTrue("fresh ids each time", p.layers.map { it.id }.intersect(again.layers.map { it.id }.toSet()).isEmpty())
    }

    @Test fun sameSettings() {
        val a = EQLayer.make(LayerKind.PARAMETRIC)
        val b = a.copy(id = "other", name = "x", enabled = false, bands = a.bands.map { it.copy(id = it.id + "!") })
        assertTrue("ids, names and on/off don't count", a.sameSettings(b))
        val louder = a.copy(bands = a.bands.mapIndexed { i, x -> if (i == 0) x.copy(gain = 1.0) else x })
        assertFalse(a.sameSettings(louder))
        assertEquals(EQPreset.Group.GRAPHIC, EQPreset.Group.of(LayerKind.GRAPHIC32))
    }

    @Test fun setupNames() {
        assertEquals("1", Setups.nextConfigName(emptyList()))
        assertEquals("3", Setups.nextConfigName(listOf("1", "EQ 2", "Mine")))
        assertEquals("2", Setups.nextConfigName(listOf("Config 1")))
        assertEquals("1", Setups.configName("Group 4", emptyList()))
        assertEquals("2", Setups.configName("Default", listOf("1")))
        assertEquals("Couch", Setups.configName("Couch", emptyList()))
        assertEquals("Group x", Setups.configName("Group x", emptyList()))
    }

    @Test fun setupsSoundTheSame() {
        val a = Premade.default.appliedTo(Profile(name = "a"))
        val b = a.copy(id = "b", name = "b", layers = a.layers.map { it.copy(id = it.id + "!") })
        assertTrue("ids and names don't count", Setups.sameSettings(a, b))
        assertFalse("gain counts", Setups.sameSettings(a, b.copy(preamp = b.preamp.copy(gainDB = 1.0))))
        val off = b.copy(layers = b.layers.mapIndexed { i, l -> if (i == 0) l.copy(enabled = !l.enabled) else l })
        assertFalse("an EQ's switch counts", Setups.sameSettings(a, off))
    }

    @Test fun defaultAndFirstLaunch() {
        val d = Setups.defaultSetup()
        assertEquals("Default", d.name)
        assertTrue("everything off", d.layers.none { it.enabled })
        assertTrue(d.activeBands.isEmpty() && d.activeCrossfeed == null && d.preamp == PreampSettings())
        val first = Setups.withParametricOn(d)
        assertEquals("only the parametric EQ on", listOf(LayerKind.PARAMETRIC), first.layers.filter { it.enabled }.map { it.kind })
        assertFalse("differs from Default, so it becomes Last used", Setups.sameSettings(d, first))
    }

    /** An output with Default, Last used (checked, started from [source]) and [saved]. */
    private fun withLastUsed(lastUsed: Profile, source: Profile?, vararg saved: Profile): OutputConfigs {
        val d = Setups.defaultSetup()
        val a = lastUsed.copy(id = "auto", name = Setups.AUTO_SAVE_NAME)
        return OutputConfigs("8:aa", "Buds", listOf(d, a) + saved, activeID = a.id, defaultID = d.id,
            autoSaveID = a.id, autoSaveSourceID = (source ?: d).id)
    }

    @Test fun lastUsedNamesWhereItStarted() {
        val two = Profile(name = "2", preamp = PreampSettings(gainDB = -3.0))
        val o = withLastUsed(two.copy(preamp = PreampSettings(gainDB = -4.0)), two, two)
        assertNull("an edit stays Last used", o.checkSetupLikeAutoSave())
        assertEquals("Last used (2 edit)", o.displayName(o.active))
        assertEquals("2", o.displayName(two))
        val fromDefault = withLastUsed(Profile(name = "x", preamp = PreampSettings(gainDB = 1.0)), null)
        assertEquals("Last used (Default edit)", fromDefault.displayName(fromDefault.active))
        val noSource = fromDefault.copy(autoSaveSourceID = null)
        assertEquals("Last used", noSource.displayName(noSource.active))
    }

    @Test fun lastUsedLikeASavedSetupChecksIt() {
        val two = Profile(name = "2", preamp = PreampSettings(gainDB = -3.0))
        val three = Profile(name = "3", preamp = PreampSettings(gainDB = -6.0))
        val (back, match) = withLastUsed(two.copy(id = "other"), two, two, three).checkSetupLikeAutoSave()!!
        assertEquals("back to 2", two.id, match.id)
        assertEquals(two.id, back.activeID)
        assertNull(back.autoSaveID)
        assertTrue("Last used goes", back.configs.none { it.id == "auto" })
        assertEquals("like 3, though started from 2", three.id, withLastUsed(three, two, two, three).checkSetupLikeAutoSave()!!.second.id)
        val d = Setups.defaultSetup()
        assertEquals("Default counts", "Default", withLastUsed(d.copy(id = "x"), two, two).checkSetupLikeAutoSave()!!.second.name)
        val twin = two.copy(id = "twin", name = "2 copy")
        assertEquals("the one it started from wins", twin.id, withLastUsed(two, twin, two, twin).checkSetupLikeAutoSave()!!.second.id)
        val unchecked = withLastUsed(two, two, two).let { it.copy(activeID = two.id) }
        assertNull("only while Last used is checked", unchecked.checkSetupLikeAutoSave())
    }

    @Test fun useAnotherOutputsSetup() {
        val bass = Profile(name = "Bass", preamp = PreampSettings(gainDB = -4.0))
        val warm = Profile(name = "Warm", preamp = PreampSettings(gainDB = -2.0))
        val d = Setups.defaultSetup()
        val pods = withLastUsed(warm, bass, bass).copy(uid = "8:pods", name = "AirPods")
        fun here(vararg saved: Profile) = OutputConfigs("2:", "Speaker", listOf(d) + saved, d.id, defaultID = d.id)
        assertEquals("a saved setup keeps its name", Setups.UsePlan.Add("Bass"), Setups.usePlan(here(), pods, bass))
        val otherBass = Profile(name = "Bass", preamp = PreampSettings(gainDB = 1.0))
        assertEquals("a taken name says where it came from", Setups.UsePlan.Add("Bass (AirPods)"),
            Setups.usePlan(here(otherBass), pods, bass))
        assertEquals("numbered if that is taken too", Setups.UsePlan.Add("Bass (AirPods) 2"),
            Setups.usePlan(here(otherBass, otherBass.copy(id = "x", name = "Bass (AirPods)")), pods, bass))
        val twin = bass.copy(id = "twin", name = "Mine")
        assertEquals("one that sounds the same is checked", Setups.UsePlan.Check(twin.id), Setups.usePlan(here(twin), pods, bass))
        assertEquals("Last used becomes Last used", Setups.UsePlan.LastUsed, Setups.usePlan(here(), pods, pods.autoSave!!))
        val hereLast = withLastUsed(warm, null).copy(uid = "2:", name = "Speaker")
        assertEquals("…unless this Last used sounds the same", Setups.UsePlan.Check(hereLast.autoSaveID!!),
            Setups.usePlan(hereLast, pods, pods.autoSave!!))
        assertEquals("a saved setup is never matched to this Last used", Setups.UsePlan.Add("Warm"),
            Setups.usePlan(hereLast, pods.copy(configs = pods.configs + warm), warm))
        val podsDefault = pods.configs.first { pods.isDefault(it.id) }
        assertEquals("Default: this output's Default", Setups.UsePlan.Check(hereLast.defaultID!!),
            Setups.usePlan(hereLast, pods, podsDefault))
    }

    @Test fun withDefault() {
        val one = Profile(name = "1", preamp = PreampSettings(gainDB = 2.0))
        val old = OutputConfigs("8:aa", "Buds", listOf(one), activeID = one.id)
        val o = Setups.withDefault(old)
        assertEquals("Default first", listOf("Default", "1"), o.configs.map { it.name })
        assertEquals(o.configs[0].id, o.defaultID)
        assertEquals("the checked one stays", one.id, o.activeID)
        assertEquals("the same Default id next time", o.defaultID, Setups.withDefault(o).defaultID)
        val gone = Setups.withDefault(old.copy(activeID = "gone", autoSaveID = "gone", autoSaveSourceID = "gone"))
        assertEquals("a missing checked one: Default", gone.defaultID, gone.activeID)
        assertNull(gone.autoSaveID)
        assertNull(gone.autoSaveSourceID)
        val stale = Setups.withDefault(withLastUsed(one, one, one))
        assertEquals("a Last used like a saved setup goes on load", one.id, stale.activeID)
    }

    @Test fun groupsMoveToSetups() {
        val couch = Profile(name = "Couch", pinnedOutputs = listOf(PinnedOutput("8:aa", "Buds"), PinnedOutput("2:", "Phone speaker")))
        val inUse = Profile(name = "Group 1")
        val spare = Profile(name = "Group 2")
        val both = Profile(name = "Group 3", pinnedOutputs = listOf(PinnedOutput("8:aa", "Buds")))
        val m = Setups.fromGroups(listOf(couch, inUse, spare, both), inUse.id)
        assertEquals(listOf("8:aa", "2:"), m.outputs.map { it.uid })
        assertEquals("an output's first group wins", listOf("Couch"), m.outputs[0].configs.map { it.name })
        assertTrue(m.outputs.all { o -> o.configs.all { it.pinnedOutputs.isEmpty() } })
        assertEquals(inUse.id, m.current?.id)
        assertEquals("groups for no output wait", listOf(spare.id), m.legacyGroups.map { it.id })
        val pinnedInUse = Setups.fromGroups(listOf(both), both.id)
        assertEquals("1", pinnedInUse.outputs[0].configs[0].name)
        assertTrue(pinnedInUse.current!!.pinnedOutputs.isEmpty())
        assertNull(Setups.fromGroups(emptyList(), null).current)
    }

    @Test fun setupsJson() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val p = Premade.default.appliedTo(Profile(name = "1"))
        val o = OutputConfigs("8:aa", "Buds", listOf(p), p.id, defaultID = "d", autoSaveID = p.id, autoSaveSourceID = "d")
        assertEquals(o, json.decodeFromString<OutputConfigs>(json.encodeToString(OutputConfigs.serializer(), o)))
        val old = """{"uid":"8:aa","name":"Buds","configs":[{"id":"x","name":"1"}],"activeID":"x","autoLoadID":"x"}"""
        val read = json.decodeFromString<OutputConfigs>(old)
        assertNull("0.2.0 files have no Default yet", read.defaultID)
        assertNull(read.autoSaveID)
        assertEquals("Flat", Profile(name = "f").summary)
        assertEquals(PreampSettings(), Profile(name = "f").preamp)
    }
}

class GuardTests {
    private fun feed(g: DistortionGuard, bass: Double, gain: Double, times: Int = 1) =
        repeat(times) { g.update(bass - g.appliedCutDB, gain, 0.1) }

    @Test fun ignoresASingleSpike() {
        val g = DistortionGuard()
        feed(g, 0.0, 24.0)
        feed(g, -40.0, 24.0, 50)
        assertEquals(0.0, g.bassCutDB, 0.0)
        assertNull(g.shelf)
    }

    @Test fun cutsTheBassByWhatGoesBeyondTheAllowance() {
        val g = DistortionGuard()
        feed(g, -1.0, 9.0, 20)
        assertEquals(8 - DistortionGuard.ALLOWED_DB, g.bassCutDB, 0.3)
        val shelf = g.shelf
        assertNotNull(shelf)
        assertEquals(FilterType.LOW_SHELF, shelf!!.type)
        assertEquals(DistortionGuard.SHELF_HZ, shelf.frequency, 0.0)
        assertEquals(-g.appliedCutDB, shelf.gain, 0.0)
        val slight = DistortionGuard()
        feed(slight, -2.0, 6.0, 20)
        assertEquals(0.0, slight.bassCutDB, 0.0)
    }

    @Test fun cutIsCapped() {
        val g = DistortionGuard()
        feed(g, -3.0, 24.0, 20)
        assertEquals(DistortionGuard.MAX_CUT_DB, g.bassCutDB, 0.0)
    }

    @Test fun cutsHoldsThenGivesBack() {
        val g = DistortionGuard()
        val need = 6 - DistortionGuard.ALLOWED_DB
        feed(g, -2.0, 8.0, 2)
        assertEquals(need, g.bassCutDB, 0.01)
        feed(g, -40.0, 8.0, 29)
        assertEquals(need, g.bassCutDB, 0.01)
        feed(g, -40.0, 8.0, 200)
        assertEquals(0.0, g.bassCutDB, 0.01)
    }
}

class AndroidPartsTests {
    /** Excerpts of real dumps (Android 16 emulator). */
    private val policy = """
        - Outputs (2):
          1. Port ID: 15; Session ID: 121; uid 10156; State: Active
             AUDIO_FORMAT_PCM_16_BIT; 48000; Channel mask: 0x3
             Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_MEDIA Source: AUDIO_SOURCE_INVALID Flags: 0x800 Tags:  }
             Stream: 3; Flags: 00000008; Refcount: 1; InternalMute: No
          2. Port ID: 16; Session ID: 129; uid 10170; State: Active
             AUDIO_FORMAT_PCM_16_BIT; 48000; Channel mask: 0x3
             Attributes: { Content type: AUDIO_CONTENT_TYPE_SONIFICATION Usage: AUDIO_USAGE_NOTIFICATION Source: AUDIO_SOURCE_INVALID Flags: 0x800 Tags:  }
        Allow playback capture log:
          Package manager errors: 0
          - uid=10156, allowPlaybackCapture=true , packageName=com.google.android.apps.youtube.music
          - uid=10180, allowPlaybackCapture=false , packageName=com.example.drm
    """.trimIndent()

    private val audio = """
        (not logged)  AudioPlaybackConfiguration piid:111 deviceIds:[] type:android.media.SoundPool u/pid:1000/669 state:idle attr:AudioAttributes: usage=USAGE_ASSISTANCE_SONIFICATION content=CONTENT_TYPE_SONIFICATION flags=0x800 tags= bundle=null sessionId:0 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x0, sampleRate=0}
          AudioPlaybackConfiguration piid:127 deviceIds:[2] type:android.media.MediaPlayer u/pid:10156/3960 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x800 tags= bundle=null sessionId:121 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=48000}
    """.trimIndent()

    @Test fun policySessions() {
        val s = DumpParser.policySessions(policy)
        assertEquals(2, s.size)
        assertEquals(121, s[0].sessionId)
        assertEquals(10156, s[0].uid)
        assertEquals("AUDIO_USAGE_MEDIA", s[0].usage)
        assertTrue(s[0].isMediaLike)
        assertFalse("notifications aren't captured, so never muted", s[1].isMediaLike)
    }

    @Test fun olderPolicyFormat() {
        val old = "Session Id: 57 UID: 10099\n   Attributes: Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_GAME\n"
        val s = DumpParser.policySessions(old)
        assertEquals(listOf(57), s.map { it.sessionId })
        assertTrue(s[0].isMediaLike)
    }

    @Test fun playbackSessions() {
        val s = DumpParser.playbackSessions(audio)
        assertEquals(2, s.size)
        assertEquals(121, s[1].sessionId)
        assertEquals(10156, s[1].uid)
        assertTrue(s[1].isMediaLike)
    }

    @Test fun captureBlocked() {
        assertEquals(setOf("com.example.drm"), DumpParser.captureBlocked(policy))
    }

    @Test fun dynamicsProcessingBands() {
        val n = 96
        assertEquals(24000.0, DpCurve.cutoff(n - 1, n), 0.0)
        for (i in 1 until n) assertTrue(DpCurve.cutoff(i, n) > DpCurve.cutoff(i - 1, n))
        val bands = listOf(EQBand(type = FilterType.PEAK, frequency = 1000.0, gain = 6.0, q = 1.0))
        val g = DpCurve.bandGains(bands, n)
        val at1k = (0 until n).minBy { abs(DpCurve.centre(it, n) - 1000) }
        assertEquals("the band at 1 kHz carries the peak", 6.0, g[at1k], 0.3)
        assertEquals(0.0, g[0], 0.05)
        assertTrue(DpCurve.bandGains(emptyList(), n).all { it == 0.0 })
    }
}
