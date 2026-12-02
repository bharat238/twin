package com.example.twin.platform.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Procedural 44.1 kHz 16-bit Stereo ambient-electronic soundtrack generator.
 * Produces an 8-bar (20.0s @ 96 BPM) seamless loop in Dm9 / Bbmaj7 / Fmaj9 / C6/9
 * with lush detuned pads, warm sub-bass, stereo Twin arpeggio bells, soft pulse,
 * and circular stereo shimmer delay so loop boundaries are completely clickless.
 */
object MusicComposer {

    const val SAMPLE_RATE: Int = 44100
    const val CHANNELS: Int = 2
    const val DURATION_SEC: Double = 20.0 // 8 bars @ 96 BPM (2.5s per bar)
    const val TOTAL_FRAMES: Int = 44100 * 20 // 882,000 stereo frames

    private const val TWO_PI = 2.0 * PI

    // Chord voicing frequencies (Hz) for 8 bars:
    // 0: Dm9 | 1: Bbmaj7 | 2: Fmaj9 | 3: C6/9 | 4: Dm9 | 5: Gm9 | 6: Bbmaj7 | 7: C9sus4->C9
    private val padChords = arrayOf(
        doubleArrayOf(146.83, 174.61, 220.00, 261.63, 329.63), // Dm9
        doubleArrayOf(116.54, 174.61, 220.00, 293.66, 349.23), // Bbmaj7
        doubleArrayOf(174.61, 261.63, 329.63, 392.00, 440.00), // Fmaj9
        doubleArrayOf(130.81, 196.00, 220.00, 293.66, 329.63), // C6/9
        doubleArrayOf(146.83, 174.61, 220.00, 261.63, 329.63), // Dm9
        doubleArrayOf(196.00, 233.08, 293.66, 349.23, 440.00), // Gm9
        doubleArrayOf(116.54, 146.83, 174.61, 220.00, 261.63), // Bbmaj7 (warm lower)
        doubleArrayOf(130.81, 196.00, 233.08, 293.66, 329.63)  // C9
    )

    private val bassRoots = doubleArrayOf(
        73.42, // D2
        58.27, // Bb1
        87.31, // F2
        65.41, // C2
        73.42, // D2
        98.00, // G2
        58.27, // Bb1
        65.41  // C2
    )

    // Interlocking 8-step arpeggio/motif degrees per bar (indices into high palette per chord)
    private val arpNotes = arrayOf(
        doubleArrayOf(440.00, 523.25, 659.25, 587.33, 523.25, 440.00, 659.25, 523.25), // Dm9
        doubleArrayOf(466.16, 587.33, 698.46, 587.33, 440.00, 587.33, 698.46, 880.00), // Bbmaj7
        doubleArrayOf(523.25, 659.25, 783.99, 659.25, 587.33, 659.25, 880.00, 783.99), // Fmaj9
        doubleArrayOf(523.25, 587.33, 659.25, 783.99, 659.25, 587.33, 523.25, 440.00), // C6/9
        doubleArrayOf(587.33, 659.25, 880.00, 783.99, 659.25, 523.25, 587.33, 440.00), // Dm9 lift
        doubleArrayOf(587.33, 698.46, 880.00, 783.99, 698.46, 587.33, 466.16, 587.33), // Gm9
        doubleArrayOf(440.00, 587.33, 698.46, 880.00, 698.46, 587.33, 523.25, 440.00), // Bbmaj7
        doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.00, 783.99, 659.25, 587.33)  // C9 turnaround
    )

    fun composeInterleavedStereo(): ShortArray {
        val dryL = DoubleArray(TOTAL_FRAMES)
        val dryR = DoubleArray(TOTAL_FRAMES)

        val framesPerBar = TOTAL_FRAMES / 8 // 110,250 frames = 2.500s
        val framesPerBeat = framesPerBar / 4 // 27,562 frames
        val framesPerEighth = framesPerBar / 8 // 13,781 frames

        // 1. Lush stereo analog pad with crossfaded bar envelopes (wraps cleanly across bar boundaries)
        renderPads(dryL, dryR, framesPerBar)

        // 2. Warm sidechained sub-bass groove
        renderBass(dryL, dryR, framesPerBar, framesPerBeat)

        // 3. Stereo "Twin" felt-bell / Rhodes arpeggio + gentle melodic shimmer
        renderArpeggio(dryL, dryR, framesPerBar, framesPerEighth)

        // 4. Pillowy soft pulse (low thump + silky offbeat shaker)
        renderSoftPulse(dryL, dryR, framesPerBar, framesPerBeat, framesPerEighth)

        // 5. Circular stereo ping-pong delay + multi-tap ambient reverb (zero loop-seam cutoff)
        val wetL = DoubleArray(TOTAL_FRAMES)
        val wetR = DoubleArray(TOTAL_FRAMES)
        applyCircularSpace(dryL, dryR, wetL, wetR)

        // 6. Soft low-pass warmth, gentle analog saturation, and interleaved 16-bit mastering
        return masterToStereoPcm(wetL, wetR)
    }

    private fun renderPads(outL: DoubleArray, outR: DoubleArray, framesPerBar: Int) {
        // Overlap each chord by 0.6s on each side so transitions glue together smoothly
        val overlap = (0.60 * SAMPLE_RATE).toInt()
        val totalChordFrames = framesPerBar + overlap * 2
        val detuneRatio = 1.0026 // ~4.5 cents stereo chorus detune

        for (bar in 0 until 8) {
            val chord = padChords[bar]
            val startGlobal = bar * framesPerBar - overlap
            for (vIdx in chord.indices) {
                val freq = chord[vIdx]
                val wL = TWO_PI * freq * detuneRatio / SAMPLE_RATE
                val wR = TWO_PI * (freq / detuneRatio) / SAMPLE_RATE
                val voiceGain = when (vIdx) {
                    0 -> 0.14
                    1, 2 -> 0.11
                    else -> 0.085
                }
                val pan = 0.5 + ((vIdx % 2) * 2 - 1) * 0.18
                val gL = voiceGain * (1.0 - pan * 0.35)
                val gR = voiceGain * (0.65 + pan * 0.35)

                var phL = (bar * 1.1 + vIdx * 0.7) % TWO_PI
                var phR = (bar * 0.5 + vIdx * 1.3) % TWO_PI

                for (k in 0 until totalChordFrames) {
                    // Smooth raised-cosine fade-in/out over overlap regions
                    val env = when {
                        k < overlap -> 0.5 - 0.5 * kotlin.math.cos(PI * k / overlap)
                        k >= totalChordFrames - overlap -> {
                            val tail = totalChordFrames - k
                            0.5 - 0.5 * kotlin.math.cos(PI * tail / overlap)
                        }
                        else -> 1.0
                    }
                    // Breathing filter-like LFO over the 20s loop (integer cycles = 4)
                    val idx = ((startGlobal + k) % TOTAL_FRAMES + TOTAL_FRAMES) % TOTAL_FRAMES
                    val lfo = 0.78 + 0.22 * sin(TWO_PI * 4.0 * idx / TOTAL_FRAMES)

                    val sL = (sin(phL) + 0.18 * sin(phL * 2.0) * lfo + 0.05 * sin(phL * 3.0) * lfo) * env * gL
                    val sR = (sin(phR) + 0.18 * sin(phR * 2.0) * lfo + 0.05 * sin(phR * 3.0) * lfo) * env * gR

                    outL[idx] += sL
                    outR[idx] += sR

                    phL += wL
                    if (phL >= TWO_PI) phL -= TWO_PI
                    phR += wR
                    if (phR >= TWO_PI) phR -= TWO_PI
                }
            }
        }
    }

    private fun renderBass(
        outL: DoubleArray,
        outR: DoubleArray,
        framesPerBar: Int,
        framesPerBeat: Int
    ) {
        val attackSamples = (0.045 * SAMPLE_RATE).toInt()
        for (bar in 0 until 8) {
            val root = bassRoots[bar]
            // Play two warm sustained notes per bar: Beat 1 (1.5 beats) + dotted-quarter syncopation (2.5 beats)
            val hits = arrayOf(
                0 to (framesPerBeat * 3) / 2,
                (framesPerBeat * 3) / 2 to framesPerBar - (framesPerBeat * 3) / 2
            )
            for ((offset, len) in hits) {
                val freq = if (offset > 0 && bar % 2 == 1) root * 1.5 else root // subtle fifth bounce on odd bars
                val w = TWO_PI * freq / SAMPLE_RATE
                var ph = 0.0
                for (k in 0 until len) {
                    val t = k.toDouble() / SAMPLE_RATE
                    val atk = if (k < attackSamples) k.toDouble() / attackSamples else 1.0
                    val rel = if (k > len - attackSamples) (len - k).toDouble() / attackSamples else 1.0
                    val duck = minOf(1.0, k.toDouble() / (0.06 * SAMPLE_RATE))
                    val env = atk * rel * (0.45 + 0.55 * duck) * exp(-t * 0.45)
                    val s = (sin(ph) * 0.85 + sin(ph * 2.0) * 0.15) * env * 0.24
                    val idx = (bar * framesPerBar + offset + k) % TOTAL_FRAMES
                    outL[idx] += s
                    outR[idx] += s
                    ph += w
                    if (ph >= TWO_PI) ph -= TWO_PI
                }
            }
        }
    }

    private fun renderArpeggio(
        outL: DoubleArray,
        outR: DoubleArray,
        framesPerBar: Int,
        framesPerEighth: Int
    ) {
        val noteLen = (0.58 * SAMPLE_RATE).toInt()
        val attackSamples = (0.008 * SAMPLE_RATE).toInt()

        for (bar in 0 until 8) {
            val notes = arpNotes[bar]
            for (step in notes.indices) {
                // Skip step 6 occasionally for breathing space
                if (step == 6 && bar % 2 == 0) continue

                val freq = notes[step]
                val w = TWO_PI * freq / SAMPLE_RATE
                val accent = if (step % 2 == 0) 1.0 else 0.72
                // Mirror L/R stereo ping-pong between steps ("Twin" stereo dialogue)
                val pan = if (step % 2 == 0) 0.30 else 0.70
                val gL = 0.14 * accent * (1.0 - pan * 0.65)
                val gR = 0.14 * accent * (0.35 + pan * 0.65)

                val start = bar * framesPerBar + step * framesPerEighth
                var ph = 0.0
                for (k in 0 until noteLen) {
                    val t = k.toDouble() / SAMPLE_RATE
                    val atk = if (k < attackSamples) k.toDouble() / attackSamples else 1.0
                    val tailFade = if (k > noteLen - 400) (noteLen - k) / 400.0 else 1.0
                    val env = atk * tailFade * exp(-t * 4.4)
                    val bellHarm = exp(-t * 11.0)
                    val s = (sin(ph) * 0.76 +
                        sin(ph * 2.0) * 0.18 * bellHarm +
                        sin(ph * 3.0) * 0.06 * bellHarm * bellHarm) * env

                    val idx = (start + k) % TOTAL_FRAMES
                    outL[idx] += s * gL
                    outR[idx] += s * gR
                    ph += w
                    if (ph >= TWO_PI) ph -= TWO_PI
                }
            }
        }
    }

    private fun renderSoftPulse(
        outL: DoubleArray,
        outR: DoubleArray,
        framesPerBar: Int,
        framesPerBeat: Int,
        framesPerEighth: Int
    ) {
        val kickLen = (0.14 * SAMPLE_RATE).toInt()
        val hatLen = (0.045 * SAMPLE_RATE).toInt()
        val rnd = Random(2026)

        for (bar in 0 until 8) {
            // Pillowy kick on beats 1 and 3
            for (beat in intArrayOf(0, 2)) {
                val start = bar * framesPerBar + beat * framesPerBeat
                var ph = 0.0
                for (k in 0 until kickLen) {
                    val t = k.toDouble() / SAMPLE_RATE
                    val freq = 46.0 + 62.0 * exp(-t * 28.0)
                    ph += TWO_PI * freq / SAMPLE_RATE
                    val atk = minOf(1.0, t / 0.004)
                    val env = atk * exp(-t * 20.0)
                    val s = sin(ph) * env * 0.16
                    val idx = (start + k) % TOTAL_FRAMES
                    outL[idx] += s
                    outR[idx] += s
                }
            }

            // Silky brushed offbeat shaker on the '+' of each beat
            for (step in intArrayOf(1, 3, 5, 7)) {
                val start = bar * framesPerBar + step * framesPerEighth
                var prev = 0.0
                for (k in 0 until hatLen) {
                    val t = k.toDouble() / SAMPLE_RATE
                    val white = rnd.nextDouble() * 2.0 - 1.0
                    val hp = white - prev * 0.72
                    prev = white
                    val atk = minOf(1.0, t / 0.003)
                    val env = atk * exp(-t * 62.0)
                    val s = hp * env * 0.022
                    val pan = if (step % 4 == 1) 0.42 else 0.58
                    val idx = (start + k) % TOTAL_FRAMES
                    outL[idx] += s * (1.0 - pan * 0.3)
                    outR[idx] += s * (0.7 + pan * 0.3)
                }
            }
        }
    }

    private fun applyCircularSpace(
        dryL: DoubleArray,
        dryR: DoubleArray,
        outL: DoubleArray,
        outR: DoubleArray
    ) {
        // Dotted-eighth & half-beat stereo delay + prime-number diffuser taps wrapped modulo TOTAL_FRAMES
        val delayL = (0.46875 * SAMPLE_RATE).toInt() // 20,672
        val delayR = (0.31250 * SAMPLE_RATE).toInt() // 13,781
        val rev1 = 1619
        val rev2 = 2741
        val rev3 = 4127
        val rev4 = 6211

        for (i in 0 until TOTAL_FRAMES) {
            val dL = dryL[i]
            val dR = dryR[i]

            val tapDelayL = dryR[(i - delayL + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.24 +
                dryL[(i - delayL * 2 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.11
            val tapDelayR = dryL[(i - delayR + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.24 +
                dryR[(i - delayR * 2 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.11

            val diffL = (dryL[(i - rev1 + TOTAL_FRAMES) % TOTAL_FRAMES] +
                dryR[(i - rev2 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.75 +
                dryL[(i - rev3 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.55 +
                dryR[(i - rev4 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.40) * 0.12

            val diffR = (dryR[(i - rev1 + TOTAL_FRAMES) % TOTAL_FRAMES] +
                dryL[(i - rev2 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.75 +
                dryR[(i - rev3 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.55 +
                dryL[(i - rev4 + TOTAL_FRAMES) % TOTAL_FRAMES] * 0.40) * 0.12

            outL[i] = dL * 0.84 + tapDelayL + diffL
            outR[i] = dR * 0.84 + tapDelayR + diffR
        }
    }

    private fun masterToStereoPcm(inL: DoubleArray, inR: DoubleArray): ShortArray {
        // Warm smoothing pass + soft saturation + normalize peak to ~22500 (-3.2 dBFS)
        val procL = DoubleArray(TOTAL_FRAMES)
        val procR = DoubleArray(TOTAL_FRAMES)
        var lpL = inL[TOTAL_FRAMES - 1]
        var lpR = inR[TOTAL_FRAMES - 1]
        var peak = 1e-6

        for (i in 0 until TOTAL_FRAMES) {
            // Gentle 1-pole warmth filter (~11 kHz)
            lpL = lpL * 0.22 + inL[i] * 0.78
            lpR = lpR * 0.22 + inR[i] * 0.78
            val satL = tanh(lpL * 1.15)
            val satR = tanh(lpR * 1.15)
            procL[i] = satL
            procR[i] = satR
            peak = max(peak, max(abs(satL), abs(satR)))
        }

        val scale = min(23000.0 / peak, 32000.0)
        val out = ShortArray(TOTAL_FRAMES * 2)
        for (i in 0 until TOTAL_FRAMES) {
            out[i * 2] = (procL[i] * scale).toInt().coerceIn(-32767, 32767).toShort()
            out[i * 2 + 1] = (procR[i] * scale).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}
