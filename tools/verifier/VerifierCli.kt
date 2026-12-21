package com.example.twin.verifier

import com.example.twin.domain.anticheat.ReplayVerificationOptions
import com.example.twin.domain.anticheat.ReplayVerificationResult
import com.example.twin.domain.anticheat.RunRecordCodec
import com.example.twin.domain.anticheat.RunReplayVerifier
import java.io.File
import kotlin.system.exitProcess

/**
 * Standalone Kotlin/JVM CLI wrapper around [RunReplayVerifier] (P8 / G7).
 *
 * Usage:
 *   java -jar twin-verifier.jar path/to/run_record.json [--reduced-motion] [--tolerance N] [--no-exact-pass-ticks]
 *   cat run_record.json | java -jar twin-verifier.jar -
 *
 * Exit codes:
 *   0 -> VERIFIED
 *   2 -> REJECTED
 *   1 -> invalid arguments or malformed JSON
 */
fun main(args: Array<String>) {
    var inputPath: String? = null
    var reducedMotion = false
    var tolerance = 0
    var exactPassTicks = true

    var i = 0
    while (i < args.size) {
        when (val arg = args[i]) {
            "--reduced-motion" -> reducedMotion = true
            "--no-exact-pass-ticks" -> exactPassTicks = false
            "--tolerance" -> {
                if (i + 1 >= args.size) {
                    System.err.println("Missing value for --tolerance")
                    exitProcess(1)
                }
                tolerance = args[++i].toIntOrNull()?.takeIf { it >= 0 } ?: run {
                    System.err.println("Invalid --tolerance value")
                    exitProcess(1)
                }
            }
            else -> {
                if (inputPath == null) {
                    inputPath = arg
                } else {
                    System.err.println("Unexpected argument: $arg")
                    exitProcess(1)
                }
            }
        }
        i++
    }

    val rawJson = try {
        when (inputPath) {
            null, "-" -> System.`in`.bufferedReader(Charsets.UTF_8).readText()
            else -> File(inputPath).readText(Charsets.UTF_8)
        }
    } catch (e: Exception) {
        System.err.println("Failed to read input: ${e.message}")
        exitProcess(1)
    }

    val record = try {
        RunRecordCodec.decodeJson(rawJson)
    } catch (e: Exception) {
        System.err.println("Invalid RunRecord JSON: ${e.message}")
        exitProcess(1)
    }

    val result = RunReplayVerifier.verify(
        record = record,
        options = ReplayVerificationOptions(
            reducedMotion = reducedMotion,
            scoreTolerance = tolerance,
            requireExactPassTicks = exactPassTicks
        )
    )
    println(RunRecordCodec.encodeResultJson(result))
    when (result) {
        is ReplayVerificationResult.Verified -> exitProcess(0)
        is ReplayVerificationResult.Rejected -> exitProcess(2)
    }
}
