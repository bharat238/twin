package com.example.twin.domain.social

import android.content.Context
import android.net.Uri
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Random

object WeekClock {
    val IST_ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

    fun weekId(nowMs: Long = System.currentTimeMillis()): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), IST_ZONE)
        return weekIdForZonedDateTime(zdt)
    }

    fun previousWeekId(nowMs: Long = System.currentTimeMillis()): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), IST_ZONE).minusWeeks(1)
        return weekIdForZonedDateTime(zdt)
    }

    private fun weekIdForZonedDateTime(zdt: ZonedDateTime): String {
        val weekFields = WeekFields.ISO
        val week = zdt.get(weekFields.weekOfWeekBasedYear())
        val year = zdt.get(weekFields.weekBasedYear())
        return "%04d-W%02d".format(java.util.Locale.US, year, week)
    }

    fun msUntilNextMondayIst(nowMs: Long = System.currentTimeMillis()): Long {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), IST_ZONE)
        val nextMondayStart = zdt.toLocalDate()
            .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            .atStartOfDay(IST_ZONE)
            .toInstant()
            .toEpochMilli()
        return (nextMondayStart - nowMs).coerceAtLeast(0L)
    }

    fun dayKeyIst(nowMs: Long = System.currentTimeMillis()): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), IST_ZONE)
        return "%04d-%02d-%02d".format(java.util.Locale.US, zdt.year, zdt.monthValue, zdt.dayOfMonth)
    }

    fun localHour(nowMs: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault()): Int {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId).hour
    }

    fun formatResetCountdown(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalMinutes = clamped / 60_000L
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L -> "${days}d ${hours}h"
            hours > 0L -> "${hours}h ${minutes}m"
            else -> "${minutes.coerceAtLeast(1L)}m"
        }
    }

    fun formatDurationMs(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSec = clamped / 1000.0
        if (totalSec < 60.0) {
            return "%.1fs".format(java.util.Locale.US, totalSec)
        }
        val wholeSec = (clamped / 1000L).toInt()
        val mins = wholeSec / 60
        val secs = wholeSec % 60
        return "%dm %02ds".format(java.util.Locale.US, mins, secs)
    }
}

object CodeUtils {
    private val secureRandom = SecureRandom()
    private val alphabetSet = SocialConfig.CODE_ALPHABET.toSet()

    fun generateFriendCode(random: Random = secureRandom): String =
        "TW-${generateToken(SocialConfig.FRIEND_CODE_LENGTH, random)}"

    fun generateSquadCode(random: Random = secureRandom): String =
        "TW-${generateToken(SocialConfig.SQUAD_CODE_LENGTH, random)}"

    fun generateChallengeCode(random: Random = secureRandom): String =
        "TW-CH-${generateToken(SocialConfig.CHALLENGE_CODE_LENGTH, random)}"

    private fun generateToken(length: Int, random: Random): String {
        val alphabet = SocialConfig.CODE_ALPHABET
        val sb = StringBuilder(length)
        for (i in 0 until length) {
            sb.append(alphabet[random.nextInt(alphabet.length)])
        }
        return sb.toString()
    }

    fun isValidCodeChars(token: String): Boolean =
        token.isNotEmpty() && token.all { it in alphabetSet }

    fun normalizeFriendCode(raw: String): String? {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        if (cleaned.startsWith("TW-CH-") || cleaned.startsWith("CH-")) return null
        val body = when {
            cleaned.startsWith("TW-") -> cleaned.removePrefix("TW-")
            cleaned.startsWith("TW") && cleaned.length == SocialConfig.FRIEND_CODE_LENGTH + 2 ->
                cleaned.removePrefix("TW")
            else -> cleaned
        }
        if (body.length != SocialConfig.FRIEND_CODE_LENGTH || !isValidCodeChars(body)) return null
        return "TW-$body"
    }

    fun normalizeSquadCode(raw: String): String? {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        if (cleaned.startsWith("TW-CH-") || cleaned.startsWith("CH-")) return null
        val body = when {
            cleaned.startsWith("TW-") -> cleaned.removePrefix("TW-")
            cleaned.startsWith("TW") && cleaned.length == SocialConfig.SQUAD_CODE_LENGTH + 2 ->
                cleaned.removePrefix("TW")
            else -> cleaned
        }
        if (body.length != SocialConfig.SQUAD_CODE_LENGTH || !isValidCodeChars(body)) return null
        return "TW-$body"
    }

    fun normalizeChallengeCode(raw: String): String? {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        val body = when {
            cleaned.startsWith("TW-CH-") -> cleaned.removePrefix("TW-CH-")
            cleaned.startsWith("CH-") -> cleaned.removePrefix("CH-")
            cleaned.startsWith("TWCH") && cleaned.length == SocialConfig.CHALLENGE_CODE_LENGTH + 4 ->
                cleaned.removePrefix("TWCH")
            cleaned.startsWith("CH") && cleaned.length == SocialConfig.CHALLENGE_CODE_LENGTH + 2 ->
                cleaned.removePrefix("CH")
            else -> cleaned
        }
        if (body.length != SocialConfig.CHALLENGE_CODE_LENGTH || !isValidCodeChars(body)) return null
        return "TW-CH-$body"
    }

    fun parseInviteFromInput(raw: String?): PendingInvite? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val isLinkOrReferrer = text.contains("://") ||
            text.contains("referrer=", ignoreCase = true) ||
            text.uppercase().startsWith("TWIN_")
        val candidate = extractCandidateToken(text) ?: text
        val upper = candidate.trim().uppercase()

        return when {
            upper.startsWith("TWIN_CH_") -> {
                normalizeChallengeCode(upper.removePrefix("TWIN_CH_"))?.let { PendingInvite.Challenge(it) }
            }
            upper.startsWith("TWIN_SQ_") -> {
                normalizeSquadCode(upper.removePrefix("TWIN_SQ_"))?.let { PendingInvite.Squad(it) }
            }
            upper.startsWith("TWIN_") -> {
                val tail = upper.removePrefix("TWIN_")
                normalizeChallengeCode(tail)?.let { PendingInvite.Challenge(it) }
                    ?: normalizeFriendCode(tail)?.let { PendingInvite.Friend(it) }
                    ?: normalizeSquadCode(tail)?.let { PendingInvite.Squad(it) }
            }
            upper.startsWith("TW-CH-") || upper.startsWith("CH-") -> {
                normalizeChallengeCode(upper)?.let { PendingInvite.Challenge(it) }
            }
            isLinkOrReferrer -> {
                normalizeFriendCode(upper)?.let { PendingInvite.Friend(it) }
                    ?: normalizeChallengeCode(upper)?.let { PendingInvite.Challenge(it) }
                    ?: normalizeSquadCode(upper)?.let { PendingInvite.Squad(it) }
            }
            else -> {
                // Only unambiguous 6-char friend codes (or explicit TW-CH- above) parse generically without a link/prefix.
                normalizeFriendCode(upper)?.let { PendingInvite.Friend(it) }
            }
        }
    }

    private fun extractCandidateToken(raw: String): String? {
        if (!raw.contains("://") && !raw.contains("referrer=")) return raw
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val refParam = runCatching { uri?.getQueryParameter("referrer") }.getOrNull()
        if (!refParam.isNullOrBlank()) return refParam
        val codeParam = runCatching { uri?.getQueryParameter("code") }.getOrNull()
        if (!codeParam.isNullOrBlank()) return codeParam
        val lastSeg = runCatching { uri?.lastPathSegment }.getOrNull()
        if (!lastSeg.isNullOrBlank()) return lastSeg
        val idx = raw.indexOf("referrer=")
        if (idx >= 0) {
            return raw.substring(idx + "referrer=".length).substringBefore('&')
        }
        val codeMatch = Regex("[?&]code=([^&]+)").find(raw)
        if (codeMatch != null) {
            return codeMatch.groupValues[1]
        }
        return raw.substringAfterLast('/')
    }

    fun buildFriendShareLink(appId: String, friendCode: String): String =
        "https://play.google.com/store/apps/details?id=$appId&referrer=twin_$friendCode"

    fun buildSquadShareLink(appId: String, squadCode: String): String {
        val shortCode = squadCode.removePrefix("TW-")
        return "https://play.google.com/store/apps/details?id=$appId&referrer=twin_sq_$shortCode"
    }

    fun buildChallengeShareLink(appId: String, challengeCode: String): String {
        val shortCode = challengeCode.removePrefix("TW-CH-")
        return "https://play.google.com/store/apps/details?id=$appId&referrer=twin_ch_$shortCode"
    }
}

sealed interface NicknameValidationResult {
    data class Valid(val cleaned: String) : NicknameValidationResult
    data object Empty : NicknameValidationResult
    data object TooShort : NicknameValidationResult
    data object TooLong : NicknameValidationResult
    data object InvalidChars : NicknameValidationResult
    data object RepeatedChars : NicknameValidationResult
    data object BlockedWord : NicknameValidationResult
}

object NicknameValidator {
    val fallbackBlockedWords: Set<String> = setOf(
        "fuck", "shit", "bitch", "asshole", "bastard", "dick", "cock", "pussy",
        "cunt", "whore", "slut", "fag", "faggot", "nigger", "nigga", "retard",
        "porn", "nude", "sex", "rape", "nazi", "hitler", "chutiya", "madarchod",
        "bhenchod", "bhosdike", "gandu", "harami", "kamina", "randi", "lauda",
        "sulemaga", "bolimaga", "thevdiya", "punda"
    )

    @Volatile
    private var cachedWords: Set<String>? = null

    fun loadBlockedWords(context: Context): Set<String> {
        cachedWords?.let { return it }
        val loaded = runCatching {
            context.assets.open("blocked_words.txt").bufferedReader().useLines { lines ->
                lines.map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toSet()
            }
        }.getOrNull()
        val resolved = if (!loaded.isNullOrEmpty()) loaded else fallbackBlockedWords
        cachedWords = resolved
        return resolved
    }

    fun validate(
        raw: String,
        blockedWords: Set<String> = cachedWords ?: fallbackBlockedWords
    ): NicknameValidationResult {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return NicknameValidationResult.Empty
        if (cleaned.length < SocialConfig.NICKNAME_MIN_LENGTH) return NicknameValidationResult.TooShort
        if (cleaned.length > SocialConfig.NICKNAME_MAX_LENGTH) return NicknameValidationResult.TooLong

        val allowed = cleaned.all { ch ->
            ch.isLetterOrDigit() || ch == ' ' || ch == '_' || ch == '-' || ch == '.'
        }
        if (!allowed) return NicknameValidationResult.InvalidChars

        val nonSpace = cleaned.filter { !it.isWhitespace() }.lowercase()
        if (nonSpace.length < SocialConfig.NICKNAME_MIN_LENGTH) return NicknameValidationResult.TooShort
        if (nonSpace.toSet().size < 2) return NicknameValidationResult.RepeatedChars
        if (hasRepeatedRun(nonSpace, maxRun = 4)) return NicknameValidationResult.RepeatedChars

        val tokens = cleaned.lowercase().split(' ', '_', '-', '.')
            .map { it.filter { c -> c.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
        val compact = nonSpace.filter { it.isLetterOrDigit() }
        val hit = blockedWords.any { bad ->
            bad.isNotEmpty() && (tokens.any { it == bad } || (bad.length >= 4 && compact.contains(bad)))
        }
        if (hit) return NicknameValidationResult.BlockedWord

        return NicknameValidationResult.Valid(cleaned)
    }

    fun validateSquadName(
        raw: String,
        blockedWords: Set<String> = cachedWords ?: fallbackBlockedWords
    ): NicknameValidationResult {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return NicknameValidationResult.Empty
        if (cleaned.length < SocialConfig.SQUAD_NAME_MIN_LENGTH) return NicknameValidationResult.TooShort
        if (cleaned.length > SocialConfig.SQUAD_NAME_MAX_LENGTH) return NicknameValidationResult.TooLong
        val allowed = cleaned.all { ch ->
            ch.isLetterOrDigit() || ch == ' ' || ch == '_' || ch == '-' || ch == '.'
        }
        if (!allowed) return NicknameValidationResult.InvalidChars
        val nonSpace = cleaned.filter { !it.isWhitespace() }.lowercase()
        if (nonSpace.toSet().size < 2 || hasRepeatedRun(nonSpace, maxRun = 5)) {
            return NicknameValidationResult.RepeatedChars
        }
        val compact = nonSpace.filter { it.isLetterOrDigit() }
        val tokens = cleaned.lowercase().split(' ', '_', '-', '.')
            .map { it.filter { c -> c.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
        if (blockedWords.any { bad -> bad.isNotEmpty() && (tokens.any { it == bad } || (bad.length >= 4 && compact.contains(bad))) }) {
            return NicknameValidationResult.BlockedWord
        }
        return NicknameValidationResult.Valid(cleaned)
    }

    private fun hasRepeatedRun(s: String, maxRun: Int): Boolean {
        var count = 1
        for (i in 1 until s.length) {
            if (s[i] == s[i - 1]) {
                count++
                if (count >= maxRun) return true
            } else {
                count = 1
            }
        }
        return false
    }

    fun normalizeSearchQuery(raw: String): String? {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length < SocialConfig.NAME_SEARCH_MIN_CHARS) return null
        if (cleaned.length > SocialConfig.NICKNAME_MAX_LENGTH) {
            return cleaned.take(SocialConfig.NICKNAME_MAX_LENGTH).lowercase()
        }
        val allowed = cleaned.all { ch ->
            ch.isLetterOrDigit() || ch == ' ' || ch == '_' || ch == '-' || ch == '.'
        }
        if (!allowed) return null
        val nonSpace = cleaned.filter { !it.isWhitespace() }
        if (nonSpace.length < SocialConfig.NAME_SEARCH_MIN_CHARS) return null
        return cleaned.lowercase()
    }
}

object CountryUtils {
    private val isoRegex = Regex("^[A-Z]{2}$")

    fun defaultCountryCode(locale: java.util.Locale = java.util.Locale.getDefault()): String {
        val code = locale.country.trim().uppercase()
        return if (isoRegex.matches(code)) code else SocialConfig.DEFAULT_COUNTRY_CODE
    }

    fun normalizeCountryCode(raw: String?): String {
        val code = raw?.trim()?.uppercase().orEmpty()
        return if (isoRegex.matches(code)) code else defaultCountryCode()
    }

    fun flagEmoji(countryCode: String): String {
        val code = normalizeCountryCode(countryCode)
        val first = Character.codePointAt(code, 0) - 'A'.code + 0x1F1E6
        val second = Character.codePointAt(code, 1) - 'A'.code + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun displayName(countryCode: String): String {
        val norm = normalizeCountryCode(countryCode)
        return runCatching {
            java.util.Locale("", norm).getDisplayCountry(java.util.Locale.ENGLISH)
                .takeIf { it.isNotBlank() } ?: norm
        }.getOrDefault(norm)
    }

    fun selectableCountries(): List<Pair<String, String>> {
        val featured = listOf("IN", "US", "GB", "CA", "AU", "SG", "DE", "FR", "JP", "KR", "BR", "ID", "PH", "AE", "ZA")
        val allIso = java.util.Locale.getISOCountries().toList()
        val ordered = (featured + allIso.filterNot { it in featured }).distinct()
        return ordered.map { code -> code to displayName(code) }
    }
}
