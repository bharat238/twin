package com.example.twin.domain.social

/**
 * Central social & anti-cheat caps and storage key constants for Twin v5.
 */
object SocialConfig {
    const val SOCIAL_DATASTORE_NAME = "twin_social"
    const val SOCIAL_DATASTORE_BACKUP_PATH = "datastore/twin_social.preferences_pb"

    const val FRIENDS_MAX = 300
    const val SQUAD_MAX = 500
    const val SQUADS_PER_USER_MAX = 5
    const val SQUAD_TOP_LIMIT = 50
    const val FIRESTORE_IN_CHUNK_SIZE = 10

    const val NICKNAME_MIN_LENGTH = 3
    const val NICKNAME_MAX_LENGTH = 16
    const val SQUAD_NAME_MIN_LENGTH = 3
    const val SQUAD_NAME_MAX_LENGTH = 24

    const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val FRIEND_CODE_LENGTH = 6
    const val SQUAD_CODE_LENGTH = 4
    const val CHALLENGE_CODE_LENGTH = 4
    const val CODE_COLLISION_RETRIES = 5

    const val CHALLENGE_MIN_SCORE = 10
    const val CHALLENGE_MAX_ATTEMPTS = 3
    const val CHALLENGE_TTL_MS = 48L * 60L * 60L * 1000L
    const val CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR = 5
    const val CHALLENGE_RATE_LIMIT_WINDOW_MS = 60L * 60L * 1000L
    const val FRIEND_REQUEST_DECLINE_COOLDOWN_MS = 24L * 60L * 60L * 1000L

    const val NAME_SEARCH_MIN_CHARS = 3
    const val NAME_SEARCH_LIMIT = 10
    const val NAME_SEARCH_DEBOUNCE_MS = 400L
    const val NAME_SEARCH_RATE_LIMIT_PER_MIN = 10
    const val NAME_SEARCH_RATE_WINDOW_MS = 60_000L
    const val DEFAULT_COUNTRY_CODE = "IN"

    const val MAX_PLAUSIBLE_SCORE = com.example.twin.engine.Config.SCORE_CAP
    const val WRITE_COOLDOWN_MS = 5_000L
    const val FRIENDS_CACHE_TTL_MS = 60_000L
    const val FRIENDS_FETCH_BATCH_LIMIT = 50
    const val FRIENDS_FETCH_CONCURRENCY = 5
    const val FRIENDS_FETCH_TIMEOUT_MS = 3_000L
    const val WORLD_BOARD_LIMIT = 50
    const val WORLD_CACHE_TTL_MS = 60_000L

    const val CHALLENGE_WIN_MILESTONE = 5
    const val RIVAL_SLAYER_ORB_ID = "orb_rival_slayer"

    const val REMINDER_QUIET_START_HOUR = 22
    const val REMINDER_QUIET_END_HOUR = 8
    const val REMINDER_MAX_IGNORED_STREAK = 3
    const val REMINDER_STALE_DATA_MS = 48L * 60L * 60L * 1000L
    const val REMINDER_EXPIRING_SOON_MS = 6L * 60L * 60L * 1000L
    const val REMINDER_COMEBACK_IDLE_MS = 3L * 24L * 60L * 60L * 1000L

    const val GIFT_COIN_AMOUNT = 25
    const val GIFT_MAX_SENDS_PER_DAY = 10
    const val GIFT_LIST_LIMIT = 20
}
