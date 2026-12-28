package dev.losku.volna

import kotlin.math.*

val frequencies = listOf(60, 230, 910, 3600, 14000)
val profiles = linkedMapOf(
    "Ровно" to listOf(0, 0, 0, 0, 0),
    "Бас" to listOf(6, 3, 0, 0, 1),
    "Голос" to listOf(-4, -2, 2, 4, 0),
    "Детали" to listOf(0, -1, 0, 3, 5)
)

data class Tone(val enabled: Boolean = false, val gains: List<Int> = profiles.getValue("Ровно")) {
    init { require(gains.size == frequencies.size && gains.all { it in -12..12 }) }
}

// Cascaded peaking biquads, transposed direct form II. Each channel has its own delay line.
class FilterBank(rate: Int, channels: Int, tone: Tone) {
    private class Peak(hz: Int, rate: Int, gain: Int, channels: Int) {
        private val a = 10.0.pow(gain / 40.0)
        private val w = 2.0 * PI * hz / rate
        private val alpha = sin(w) / 1.8
        private val a0 = 1 + alpha / a
        private val b0 = (1 + alpha * a) / a0
        private val b1 = -2 * cos(w) / a0
        private val b2 = (1 - alpha * a) / a0
        private val a2 = (1 - alpha / a) / a0
        private val z1 = DoubleArray(channels)
        private val z2 = DoubleArray(channels)

        fun tick(input: Double, ch: Int): Double {
            val out = b0 * input + z1[ch]
            z1[ch] = b1 * (input - out) + z2[ch]
            z2[ch] = b2 * input - a2 * out
            return out
        }
    }

    private val peaks = frequencies.mapIndexedNotNull { i, hz ->
        if (tone.enabled && hz < rate * .49 && tone.gains[i] != 0)
            Peak(hz, rate, tone.gains[i], channels) else null
    }.toTypedArray()
    val bypass = peaks.isEmpty()
    private val trim = if (bypass) 1.0 else 10.0.pow(-tone.gains.max().coerceAtLeast(0) / 20.0)

    fun process(value: Short, channel: Int): Short {
        var sample = value * trim
        for (peak in peaks) sample = peak.tick(sample, channel)
        return sample.roundToInt().coerceIn(-32768, 32767).toShort()
    }
}
