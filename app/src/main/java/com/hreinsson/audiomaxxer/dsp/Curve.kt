package com.hreinsson.audiomaxxer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Normalised biquad coefficients (a0 == 1). The native engine designs the same ones (amx_design.c). */
data class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {

    /** Magnitude response in dB at `frequency`. */
    fun magnitudeDB(frequency: Double, sampleRate: Double): Double {
        val w = 2 * PI * frequency / sampleRate
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        val num = nr * nr + ni * ni; val den = dr * dr + di * di
        if (num <= 0 || den <= 0) return -200.0
        return 10 * log10(num / den)
    }

    companion object {
        /** RBJ Audio EQ Cookbook designs, with Q used directly for shelves (as AutoEq does). */
        fun design(type: FilterType, frequency: Double, gainDB: Double, q: Double, sampleRate: Double): Biquad {
            val f = frequency.coerceIn(1.0, sampleRate * 0.499)
            val qq = max(q, 0.01)
            val w0 = 2 * PI * f / sampleRate
            val cw = cos(w0); val sw = sin(w0)
            val alpha = sw / (2 * qq)
            val a = 10.0.pow(gainDB / 40)
            var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a0 = 1.0; var a1 = 0.0; var a2 = 0.0
            when (type) {
                FilterType.PEAK -> {
                    b0 = 1 + alpha * a; b1 = -2 * cw; b2 = 1 - alpha * a
                    a0 = 1 + alpha / a; a1 = -2 * cw; a2 = 1 - alpha / a
                }
                FilterType.LOW_SHELF -> {
                    val s = 2 * sqrt(a) * alpha
                    b0 = a * ((a + 1) - (a - 1) * cw + s)
                    b1 = 2 * a * ((a - 1) - (a + 1) * cw)
                    b2 = a * ((a + 1) - (a - 1) * cw - s)
                    a0 = (a + 1) + (a - 1) * cw + s
                    a1 = -2 * ((a - 1) + (a + 1) * cw)
                    a2 = (a + 1) + (a - 1) * cw - s
                }
                FilterType.HIGH_SHELF -> {
                    val s = 2 * sqrt(a) * alpha
                    b0 = a * ((a + 1) + (a - 1) * cw + s)
                    b1 = -2 * a * ((a - 1) + (a + 1) * cw)
                    b2 = a * ((a + 1) + (a - 1) * cw - s)
                    a0 = (a + 1) - (a - 1) * cw + s
                    a1 = 2 * ((a - 1) - (a + 1) * cw)
                    a2 = (a + 1) - (a - 1) * cw - s
                }
                FilterType.LOW_PASS -> {
                    b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2
                    a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha
                }
                FilterType.HIGH_PASS -> {
                    b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2
                    a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha
                }
            }
            return Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
    }
}

/** Combined response of a set of filters. */
class EQCurve(bands: List<EQBand>, val sampleRate: Double) {
    val coefficients: List<Biquad> = bands.map { Biquad.design(it.type, it.frequency, it.gain, it.q, sampleRate) }

    fun gainDB(f: Double): Double {
        if (coefficients.isEmpty()) return 0.0
        val w = 2 * PI * f / sampleRate
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        var product = 1.0
        var db = 0.0
        for (c in coefficients) {
            val nr = c.b0 + c.b1 * c1 + c.b2 * c2; val ni = -(c.b1 * s1 + c.b2 * s2)
            val dr = 1 + c.a1 * c1 + c.a2 * c2; val di = -(c.a1 * s1 + c.a2 * s2)
            val num = nr * nr + ni * ni; val den = dr * dr + di * di
            if (num <= 0 || den <= 0) return -200.0
            product *= num / den
            // Fold into dB now and then so the product can't overflow or underflow.
            if (product > 1e100 || product < 1e-100) { db += 10 * log10(product); product = 1.0 }
        }
        return db + 10 * log10(product)
    }

    /** Log-spaced points for drawing: frequency, dB. */
    fun points(count: Int = 200, lo: Double = 20.0, hi: Double = 20000.0): List<Pair<Double, Double>> {
        val top = min(hi, sampleRate * 0.49)
        return (0 until count).map { i ->
            val f = lo * (top / lo).pow(i.toDouble() / (count - 1))
            f to gainDB(f)
        }
    }

    /** Highest gain anywhere in the audible band (dB, may be negative). */
    val peakDB: Double
        get() {
            if (coefficients.isEmpty()) return 0.0
            val lo = 10.0; val hi = min(22000.0, sampleRate * 0.49)
            val n = 2048
            var bestI = 0
            var best = Double.NEGATIVE_INFINITY
            val grid = DoubleArray(n)
            for (i in 0 until n) {
                grid[i] = lo * (hi / lo).pow(i.toDouble() / (n - 1))
                val g = gainDB(grid[i])
                if (g > best) { best = g; bestI = i }
            }
            var a = grid[max(bestI - 1, 0)]; var b = grid[min(bestI + 1, n - 1)]
            val phi = (sqrt(5.0) - 1) / 2
            repeat(40) {
                val c = b - phi * (b - a); val d = a + phi * (b - a)
                if (gainDB(c) > gainDB(d)) b = d else a = c
            }
            return max(best, gainDB((a + b) / 2))
        }
}
