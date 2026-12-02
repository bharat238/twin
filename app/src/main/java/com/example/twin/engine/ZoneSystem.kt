package com.example.twin.engine

/**
 * Cosmetic Zone progression system (F2, D06).
 * Transitions every [Config.ZONE_EVERY_PASSES] passes over [Config.ZONE_BLEND_SEC].
 */
enum class ZoneId(val index: Int, val displayName: String) {
    DAWN(0, "Dawn"),
    DUSK(1, "Dusk"),
    NEON(2, "Neon"),
    VOID(3, "Void"),
    PRISM(4, "Prism");

    companion object {
        fun forIndex(idx: Int): ZoneId {
            val wrapped = ((idx % entries.size) + entries.size) % entries.size
            return entries[wrapped]
        }
    }
}

class ZoneSystem {
    var currentZoneIndex: Int = 0
        private set
    var prevZoneIndex: Int = 0
        private set
    var blendProgress: Double = 1.0
        private set
    var loopCycle: Int = 0
        private set

    fun reset() {
        currentZoneIndex = 0
        prevZoneIndex = 0
        blendProgress = 1.0
        loopCycle = 0
    }

    /** Updates zone based on [passes]. Returns the new [ZoneId] if a transition began. */
    fun onPassesChanged(passes: Int): ZoneId? {
        val totalZoneStep = passes / Config.ZONE_EVERY_PASSES
        val targetZone = totalZoneStep % ZoneId.entries.size
        val targetCycle = totalZoneStep / ZoneId.entries.size
        if (targetZone != currentZoneIndex || targetCycle != loopCycle) {
            prevZoneIndex = currentZoneIndex
            currentZoneIndex = targetZone
            loopCycle = targetCycle
            blendProgress = 0.0
            return ZoneId.forIndex(currentZoneIndex)
        }
        return null
    }

    fun stepBlend(dtSec: Double, reducedMotion: Boolean) {
        if (blendProgress < 1.0) {
            blendProgress = if (reducedMotion) {
                1.0
            } else {
                (blendProgress + dtSec / Config.ZONE_BLEND_SEC).coerceAtMost(1.0)
            }
        }
    }
}
