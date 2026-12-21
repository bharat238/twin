package com.example.twin.platform

import com.example.twin.domain.anticheat.ReplayRejectReason
import com.example.twin.domain.anticheat.ReplayVerificationOptions
import com.example.twin.domain.anticheat.ReplayVerificationResult
import com.example.twin.domain.anticheat.RunRecord
import com.example.twin.domain.anticheat.RunRecordCodec
import com.example.twin.domain.anticheat.RunRecorder
import com.example.twin.domain.anticheat.RunReplayVerifier
import com.example.twin.engine.Config
import com.example.twin.engine.Engine
import com.example.twin.engine.EngineEvent
import com.example.twin.engine.GameRules
import com.example.twin.engine.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RunReplayVerifierTest {

    private fun recordRealRun(
        seed: Int,
        reducedMotion: Boolean = false,
        maxTicks: Int = 2400,
        targetForTick: (Int) -> Double
    ): RunRecord {
        val engine = Engine()
        engine.configure(GameRules(fairnessEnabled = true, reducedMotion = reducedMotion), seed)
        engine.start(seed)

        val recorder = RunRecorder(seed = seed.toLong())
        val events = ArrayList<EngineEvent>(8)
        var lastScore = 0

        while (engine.phase == Phase.PLAYING && engine.currentTick() < maxTicks) {
            val tick = engine.currentTick().toInt()
            if (tick % RunRecorder.SAMPLE_INTERVAL_TICKS == 0) {
                val rawTarget = targetForTick(tick).coerceIn(0.0, 1.0)
                // Quantize identically to RunRecorder's 8-bit sample for deterministic replay parity
                val q = Math.round(rawTarget * 255.0).toInt().coerceIn(0, 255)
                val qTarget = q / 255.0
                engine.setTarget(qTarget)
                recorder.recordInputSample(tick, qTarget)
            }
            engine.step(Config.STEP_SEC + 1e-12)
            events.clear()
            engine.drainEvents(events)
            for (event in events) {
                if (event is EngineEvent.Passed) {
                    lastScore = event.score
                    recorder.recordPass(engine.currentTick().toInt())
                }
            }
        }
        val durationMs = (engine.currentTick() * 1_000L) / Config.STEP_HZ.toLong()
        return recorder.finalize(
            finalScore = lastScore,
            durationMs = durationMs,
            recordedAtMs = 1_767_225_600_000L
        )
    }

    private fun rehash(record: RunRecord): RunRecord = record.copy(
        runHash = RunRecorder.computeRunHash(
            seed = record.seed,
            rulesVersion = record.rulesVersion,
            finalScore = record.finalScore,
            durationMs = record.durationMs,
            traceBytes = record.traceBytes,
            passTicks = record.passTicks
        )
    )

    @Test
    fun verify_acceptsAuthenticQuantizedEngineRun() {
        val record = recordRealRun(seed = 42, targetForTick = { tick ->
            if ((tick / 40) % 2 == 0) 0.5 else 0.35
        })
        val result = RunReplayVerifier.verify(record)
        assertTrue("Expected Verified, got $result", result is ReplayVerificationResult.Verified)
        val verified = result as ReplayVerificationResult.Verified
        assertEquals(record.finalScore, verified.replayedScore)
        assertEquals(record.passTicks.size, verified.replayedPassCount)
        assertTrue(verified.endedNaturally)
    }

    @Test
    fun verify_acceptsAuthenticRunWithReducedMotion() {
        val record = recordRealRun(seed = 99, reducedMotion = true, targetForTick = { 0.5 })
        val result = RunReplayVerifier.verify(
            record,
            ReplayVerificationOptions(reducedMotion = true)
        )
        assertTrue("Expected Verified, got $result", result is ReplayVerificationResult.Verified)
    }

    @Test
    fun verify_rejectsTamperedScoreEvenWhenHashIsRecomputed() {
        val authentic = recordRealRun(seed = 42, targetForTick = { 0.5 })
        val fakeScore = authentic.finalScore + 15
        val fakeDuration = maxOf(authentic.durationMs, fakeScore.toLong() * Config.MIN_MS_PER_POINT + 1_000L)
        val forged = rehash(authentic.copy(finalScore = fakeScore, durationMs = fakeDuration))

        assertTrue("Integrity alone passes forged record", RunRecorder.verifyIntegrity(forged))
        val result = RunReplayVerifier.verify(forged)
        assertTrue("Expected Rejected, got $result", result is ReplayVerificationResult.Rejected)
        assertEquals(ReplayRejectReason.SCORE_MISMATCH, (result as ReplayVerificationResult.Rejected).reason)
    }

    @Test
    fun verify_rejectsTamperedPassTicksEvenWhenHashIsRecomputed() {
        val authentic = recordRealRun(seed = 42, targetForTick = { 0.5 })
        val forgedTicks = if (authentic.passTicks.isEmpty()) intArrayOf(120) else authentic.passTicks.copyOf().also {
            it[0] = it[0] + 10
        }
        val forged = rehash(authentic.copy(passTicks = forgedTicks))

        assertTrue(RunRecorder.verifyIntegrity(forged))
        val result = RunReplayVerifier.verify(forged)
        assertTrue("Expected Rejected, got $result", result is ReplayVerificationResult.Rejected)
        assertEquals(ReplayRejectReason.PASS_TICKS_MISMATCH, (result as ReplayVerificationResult.Rejected).reason)
    }

    @Test
    fun verify_rejectsHashMismatchUnsupportedVersionImplausibleAndEmptyTrace() {
        val authentic = recordRealRun(seed = 17, targetForTick = { 0.5 })

        val badHash = authentic.copy(finalScore = authentic.finalScore + 1)
        assertEquals(
            ReplayRejectReason.INTEGRITY_INVALID,
            (RunReplayVerifier.verify(badHash) as ReplayVerificationResult.Rejected).reason
        )

        val badVersion = rehash(authentic.copy(rulesVersion = 99))
        assertEquals(
            ReplayRejectReason.UNSUPPORTED_RULES_VERSION,
            (RunReplayVerifier.verify(badVersion) as ReplayVerificationResult.Rejected).reason
        )

        val implausible = rehash(authentic.copy(finalScore = 500, durationMs = 1_000L))
        assertEquals(
            ReplayRejectReason.IMPLAUSIBLE_BOUNDS,
            (RunReplayVerifier.verify(implausible) as ReplayVerificationResult.Rejected).reason
        )

        val emptyTrace = rehash(authentic.copy(traceBytes = ByteArray(0), passTicks = IntArray(0), finalScore = 0, durationMs = 0L))
        assertEquals(
            ReplayRejectReason.EMPTY_TRACE,
            (RunReplayVerifier.verify(emptyTrace) as ReplayVerificationResult.Rejected).reason
        )
    }

    @Test
    fun codec_roundTripsRunRecordAndEncodesVerificationResults() {
        val authentic = recordRealRun(seed = 123, targetForTick = { tick -> ((tick % 120) / 120.0) })
        val json = RunRecordCodec.encodeJson(authentic)
        val decoded = RunRecordCodec.decodeJson(json)
        assertEquals(authentic, decoded)

        val verified = RunReplayVerifier.verify(decoded)
        val verifiedJson = RunRecordCodec.encodeResultJson(verified)
        assertTrue(verifiedJson.contains("\"status\":\"VERIFIED\""))

        val rejected = RunReplayVerifier.verify(rehash(decoded.copy(rulesVersion = 2)))
        val rejectedJson = RunRecordCodec.encodeResultJson(rejected)
        assertTrue(rejectedJson.contains("\"status\":\"REJECTED\""))
        assertTrue(rejectedJson.contains("\"reason\":\"UNSUPPORTED_RULES_VERSION\""))

        var threw = false
        try {
            RunRecordCodec.decodeJson("not json")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun engineAndAnticheatPackages_containZeroAndroidImports() {
        val dirs = listOf(
            File("src/main/java/com/example/twin/engine"),
            File("src/main/java/com/example/twin/domain/anticheat")
        )
        for (dir in dirs) {
            assertTrue("Missing dir: ${dir.path}", dir.exists())
            val ktFiles = dir.listFiles { f -> f.extension == "kt" }.orEmpty()
            assertTrue("Expected kotlin files in ${dir.path}", ktFiles.isNotEmpty())
            for (file in ktFiles) {
                val text = file.readText()
                assertFalse(
                    "Pure Kotlin file ${file.name} must not import android.*",
                    text.contains("import android.")
                )
            }
        }
    }
}
