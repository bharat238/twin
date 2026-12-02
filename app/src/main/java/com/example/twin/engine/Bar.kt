package com.example.twin.engine

/**
 * Preallocated mutable obstacle bar in logical board coordinates (D07).
 */
class Bar {
    var lane: Int = 0
    var y: Double = 0.0
    var prevY: Double = 0.0
    var gapCentre: Double = 25.0
    var gapWidth: Double = 22.0
    var passed: Boolean = false
    var nearMissChecked: Boolean = false
    var perfectChecked: Boolean = false
    var zenBounced: Boolean = false
    var active: Boolean = false

    fun reset(lane: Int, y: Double, gapCentre: Double, gapWidth: Double) {
        this.lane = lane
        this.y = y
        this.prevY = y
        this.gapCentre = gapCentre
        this.gapWidth = gapWidth
        this.passed = false
        this.nearMissChecked = false
        this.perfectChecked = false
        this.zenBounced = false
        this.active = true
    }
}

/**
 * Fixed-capacity pool of [capacity] Bar instances. Zero per-frame allocations (D07).
 */
class BarPool(val capacity: Int = 16) {
    val items: Array<Bar> = Array(capacity) { Bar() }

    fun acquire(lane: Int, y: Double, gapCentre: Double, gapWidth: Double): Bar? {
        for (i in 0 until capacity) {
            val bar = items[i]
            if (!bar.active) {
                bar.reset(lane, y, gapCentre, gapWidth)
                return bar
            }
        }
        return null
    }

    fun clear() {
        for (i in 0 until capacity) {
            items[i].active = false
        }
    }
}

/**
 * Fixed-capacity ring buffer of orb trail samples over the last [Config.TRAIL_DURATION_SEC].
 */
class TrailBuffer(val capacity: Int = 24) {
    val ax: DoubleArray = DoubleArray(capacity)
    val bx: DoubleArray = DoubleArray(capacity)
    val timeSec: DoubleArray = DoubleArray(capacity)
    var head: Int = 0
    var count: Int = 0

    fun push(orbAX: Double, orbBX: Double, tSec: Double) {
        val idx = (head + count) % capacity
        if (count == capacity) {
            head = (head + 1) % capacity
        } else {
            count++
        }
        ax[idx] = orbAX
        bx[idx] = orbBX
        timeSec[idx] = tSec
    }

    fun pruneOlderThan(minTimeSec: Double) {
        while (count > 0 && timeSec[head] < minTimeSec) {
            head = (head + 1) % capacity
            count--
        }
    }

    fun clear() {
        head = 0
        count = 0
    }
}

/**
 * Preallocated particle for pass pulses, perfect sparkles, and death bursts.
 */
class Particle {
    var active: Boolean = false
    var kind: Int = 0 // 0 = burst, 1 = pulse ring, 2 = near-miss flash
    var x: Double = 0.0
    var y: Double = 0.0
    var vx: Double = 0.0
    var vy: Double = 0.0
    var radius: Double = 1.0
    var ageSec: Double = 0.0
    var lifeSec: Double = 0.3
    var lane: Int = 0
}

class ParticlePool(val capacity: Int = 64) {
    val items: Array<Particle> = Array(capacity) { Particle() }

    fun spawn(
        kind: Int,
        x: Double,
        y: Double,
        vx: Double,
        vy: Double,
        radius: Double,
        lifeSec: Double,
        lane: Int
    ) {
        for (i in 0 until capacity) {
            val p = items[i]
            if (!p.active) {
                p.active = true
                p.kind = kind
                p.x = x
                p.y = y
                p.vx = vx
                p.vy = vy
                p.radius = radius
                p.ageSec = 0.0
                p.lifeSec = lifeSec
                p.lane = lane
                return
            }
        }
    }

    fun step(dtSec: Double) {
        for (i in 0 until capacity) {
            val p = items[i]
            if (p.active) {
                p.ageSec += dtSec
                if (p.ageSec >= p.lifeSec) {
                    p.active = false
                } else {
                    p.x += p.vx * dtSec
                    p.y += p.vy * dtSec
                }
            }
        }
    }

    fun clear() {
        for (i in 0 until capacity) {
            items[i].active = false
        }
    }
}
