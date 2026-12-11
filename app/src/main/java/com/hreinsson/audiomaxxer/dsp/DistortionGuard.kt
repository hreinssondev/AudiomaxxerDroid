package com.hreinsson.audiomaxxer.dsp

import kotlin.math.max
import kotlin.math.min

/**
 * Turns the bass down a little when the gain would make it distort badly, and back up once it
 * wouldn't. The gain itself stays as set. (Full engine; the Simple engine approximates it with
 * Android's multiband compressor.)
 *
 * Distortion here is bass (below ~120 Hz) that the gain pushes past full scale, so it clips. Some
 * of that is allowed ([ALLOWED_DB]); a single 0.1 s spike is ignored: it acts on the second-highest
 * of the last [WINDOW] metering windows. What goes beyond is taken off with a low shelf at
 * [SHELF_HZ] after the EQ, by at most [MAX_CUT_DB]. It cuts at once; after [HOLD] seconds without
 * needing more it gives the bass back at [RELEASE_PER_SECOND].
 */
class DistortionGuard {
    companion object {
        const val ALLOWED_DB = 5.0
        const val MAX_CUT_DB = 4.0
        const val SHELF_HZ = 120.0
        const val WINDOW = 5
        const val HOLD = 3.0
        const val RELEASE_PER_SECOND = 0.5
    }

    /** How far the guard wants the bass down now, dB (0…MAX_CUT_DB). */
    var bassCutDB = 0.0
        private set
    private var sinceHit = 0.0
    private val recent = ArrayDeque<Double>()

    /** The cut as applied: in 0.25 dB steps, so the EQ is only updated now and then. */
    val appliedCutDB: Double get() = (bassCutDB * 4).roundHalfAway() / 4

    /** The low shelf that makes the cut; null while there is none. */
    val shelf: EQBand?
        get() = if (appliedCutDB > 0) EQBand(id = "guard", type = FilterType.LOW_SHELF, frequency = SHELF_HZ, gain = -appliedCutDB, q = 0.7) else null

    /**
     * Feed one metering window. [bassPeakDB] is the bass peak (dBFS) after the EQ, before the gain,
     * measured with [appliedCutDB] in place (it is added back); [gainDB] is the gain.
     */
    fun update(bassPeakDB: Double, gainDB: Double, dt: Double): Double {
        val over = bassPeakDB + appliedCutDB + gainDB
        val needed = min(MAX_CUT_DB, max(0.0, over - ALLOWED_DB))
        recent.addLast(needed)
        if (recent.size > WINDOW) recent.removeFirst()
        val sustained = if (recent.size < 2) 0.0 else recent.sortedDescending()[1]

        sinceHit += dt
        if (sustained > bassCutDB) {
            bassCutDB = sustained
            sinceHit = 0.0
        } else if (sinceHit >= HOLD) {
            bassCutDB = max(sustained, bassCutDB - RELEASE_PER_SECOND * dt)
        }
        return bassCutDB
    }

    fun reset() {
        bassCutDB = 0.0
        sinceHit = 0.0
        recent.clear()
    }
}
