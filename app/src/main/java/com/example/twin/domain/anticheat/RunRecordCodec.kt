package com.example.twin.domain.anticheat

/**
 * Zero-dependency pure Kotlin/JVM JSON + Base64 codec for [RunRecord] and [ReplayVerificationResult].
 * Used by both Android tests and the standalone Kotlin/JVM verifier CLI (`tools/verifier/VerifierCli.kt`).
 */
object RunRecordCodec {

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encodeJson(record: RunRecord): String {
        val b64Trace = encodeBase64(record.traceBytes)
        val passTicksJson = record.passTicks.joinToString(prefix = "[", postfix = "]", separator = ",")
        return buildString {
            append('{')
            append("\"seed\":").append(record.seed).append(',')
            append("\"rulesVersion\":").append(record.rulesVersion).append(',')
            append("\"traceBase64\":\"").append(b64Trace).append("\",")
            append("\"passTicks\":").append(passTicksJson).append(',')
            append("\"finalScore\":").append(record.finalScore).append(',')
            append("\"durationMs\":").append(record.durationMs).append(',')
            append("\"runHash\":\"").append(escapeJson(record.runHash)).append("\",")
            append("\"recordedAtMs\":").append(record.recordedAtMs)
            append('}')
        }
    }

    fun decodeJson(json: String): RunRecord {
        val trimmed = json.trim()
        require(trimmed.startsWith('{') && trimmed.endsWith('}')) { "RunRecord JSON must be an object" }

        val seed = requireLong(trimmed, "seed")
        val rulesVersion = requireInt(trimmed, "rulesVersion")
        val traceBase64 = requireString(trimmed, "traceBase64")
        val traceBytes = decodeBase64(traceBase64)
        val passTicks = requireIntArray(trimmed, "passTicks")
        val finalScore = requireInt(trimmed, "finalScore")
        val durationMs = requireLong(trimmed, "durationMs")
        val runHash = requireString(trimmed, "runHash")
        val recordedAtMs = optionalLong(trimmed, "recordedAtMs") ?: 0L

        return RunRecord(
            seed = seed,
            rulesVersion = rulesVersion,
            traceBytes = traceBytes,
            passTicks = passTicks,
            finalScore = finalScore,
            durationMs = durationMs,
            runHash = runHash,
            recordedAtMs = recordedAtMs
        )
    }

    fun encodeResultJson(result: ReplayVerificationResult): String = when (result) {
        is ReplayVerificationResult.Verified -> buildString {
            append('{')
            append("\"status\":\"VERIFIED\",")
            append("\"replayedScore\":").append(result.replayedScore).append(',')
            append("\"claimedScore\":").append(result.claimedScore).append(',')
            append("\"replayedPassCount\":").append(result.replayedPassCount).append(',')
            append("\"claimedPassCount\":").append(result.claimedPassCount).append(',')
            append("\"replayedTicks\":").append(result.replayedTicks).append(',')
            append("\"replayedDurationMs\":").append(result.replayedDurationMs).append(',')
            append("\"claimedDurationMs\":").append(result.claimedDurationMs).append(',')
            append("\"endReason\":\"").append(result.endReason.name).append("\",")
            append("\"endedNaturally\":").append(result.endedNaturally)
            append('}')
        }
        is ReplayVerificationResult.Rejected -> buildString {
            append('{')
            append("\"status\":\"REJECTED\",")
            append("\"reason\":\"").append(result.reason.name).append("\",")
            append("\"message\":\"").append(escapeJson(result.message)).append("\",")
            append("\"replayedScore\":").append(result.replayedScore?.toString() ?: "null").append(',')
            append("\"claimedScore\":").append(result.claimedScore).append(',')
            append("\"replayedPassCount\":").append(result.replayedPassCount?.toString() ?: "null").append(',')
            append("\"claimedPassCount\":").append(result.claimedPassCount).append(',')
            append("\"replayedTicks\":").append(result.replayedTicks).append(',')
            append("\"replayedDurationMs\":").append(result.replayedDurationMs).append(',')
            append("\"claimedDurationMs\":").append(result.claimedDurationMs)
            append('}')
        }
    }

    fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
            out.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) B64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decodeBase64(encoded: String): ByteArray {
        val clean = encoded.filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        var padding = 0
        if (clean.endsWith("==")) padding = 2
        else if (clean.endsWith('=')) padding = 1
        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = base64Value(clean[i])
            val c1 = base64Value(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') 0 else base64Value(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') 0 else base64Value(clean[i + 3])
            require(c0 >= 0 && c1 >= 0 && c2 >= 0 && c3 >= 0) { "Invalid Base64 character" }
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun base64Value(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch - 'A'
        in 'a'..'z' -> ch - 'a' + 26
        in '0'..'9' -> ch - '0' + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }

    private fun escapeJson(value: String): String = buildString {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun requireString(json: String, key: String): String {
        val m = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json)
            ?: throw IllegalArgumentException("Missing string field '$key'")
        return m.groupValues[1]
    }

    private fun optionalLong(json: String, key: String): Long? {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json) ?: return null
        return m.groupValues[1].toLong()
    }

    private fun requireLong(json: String, key: String): Long =
        optionalLong(json, key) ?: throw IllegalArgumentException("Missing long field '$key'")

    private fun requireInt(json: String, key: String): Int {
        val value = requireLong(json, key)
        require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Field '$key' out of Int range" }
        return value.toInt()
    }

    private fun requireIntArray(json: String, key: String): IntArray {
        val m = Regex("\"$key\"\\s*:\\s*\\[([^]]*)]").find(json)
            ?: throw IllegalArgumentException("Missing array field '$key'")
        val body = m.groupValues[1].trim()
        if (body.isEmpty()) return IntArray(0)
        return body.split(',')
            .map { token ->
                val trimmed = token.trim()
                require(trimmed.isNotEmpty()) { "Empty element in '$key'" }
                trimmed.toInt()
            }
            .toIntArray()
    }
}
