package com.example.twin.domain

import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeRole
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.ChallengeWaitingFor
import com.example.twin.domain.social.ChallengeWinner
import com.example.twin.domain.social.challengeView
import com.example.twin.domain.social.countActionableIncomingChallenges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChallengeViewTest {

    private val now = 1_800_000_000_000L
    private val exp = now + 48L * 3_600_000L

    private fun sampleRecord(
        toUid: String? = "bob",
        toName: String? = null,
        targetScore: Int = 40,
        status: ChallengeStatus = ChallengeStatus.OPEN,
        createdAtMs: Long = now - 10_000L,
        expiresAtMs: Long = exp,
        attemptsByUid: Map<String, List<Int>> = emptyMap(),
        attemptTimestampsByUid: Map<String, List<Long>> = emptyMap()
    ) = ChallengeRecord(
        id = "ch_1",
        code = "TW-CH-1234",
        fromUid = "alice",
        fromName = "Alice",
        fromOrb = "orb_classic",
        targetScore = targetScore,
        toUid = toUid,
        toName = toName,
        toOrb = null,
        status = status,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        attemptsByUid = attemptsByUid,
        attemptTimestampsByUid = attemptTimestampsByUid
    )

    @Test
    fun `unplayed incoming targeted challenge waits on receiver with 3 tries`() {
        val view = challengeView(sampleRecord(), myUid = "bob", nowMs = now)
        assertEquals(ChallengeRole.RECEIVER, view.role)
        assertEquals(3, view.triesLeft)
        assertFalse(view.expired)
        assertEquals(ChallengeWinner.NONE, view.winner)
        assertEquals(ChallengeWaitingFor.ME, view.waitingFor)
        assertNull(view.myBest)
        assertEquals(40, view.theirBest)
    }

    @Test
    fun `sent challenge waiting on friend reports waitingFor THEM`() {
        val rec = sampleRecord(
            attemptsByUid = mapOf("bob" to listOf(22)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 2_000L)),
            status = ChallengeStatus.ACCEPTED
        )
        val view = challengeView(rec, myUid = "alice", nowMs = now)
        assertEquals(ChallengeRole.SENDER, view.role)
        assertEquals(2, view.triesLeft)
        assertEquals(ChallengeWinner.NONE, view.winner)
        assertEquals(ChallengeWaitingFor.THEM, view.waitingFor)
        assertEquals(40, view.myBest)
        assertEquals(22, view.theirBest)
    }

    @Test
    fun `beaten target makes receiver winner and sender loser`() {
        val rec = sampleRecord(
            toName = "Bob",
            status = ChallengeStatus.DONE,
            attemptsByUid = mapOf("bob" to listOf(18, 45)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 5_000L, now - 1_000L))
        )
        val bobView = challengeView(rec, myUid = "bob", nowMs = now)
        assertEquals(ChallengeWinner.ME, bobView.winner)
        assertEquals(ChallengeWaitingFor.DONE, bobView.waitingFor)
        assertEquals(1, bobView.triesLeft)
        assertEquals(45, bobView.myBest)
        assertEquals(40, bobView.theirBest)

        val aliceView = challengeView(rec, myUid = "alice", nowMs = now)
        assertEquals(ChallengeWinner.THEM, aliceView.winner)
        assertEquals(ChallengeWaitingFor.DONE, aliceView.waitingFor)
        assertEquals(40, aliceView.myBest)
        assertEquals(45, aliceView.theirBest)
    }

    @Test
    fun `three failed attempts below target awards win to sender`() {
        val rec = sampleRecord(
            toName = "Bob",
            status = ChallengeStatus.DONE,
            attemptsByUid = mapOf("bob" to listOf(12, 30, 39)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 5_000L, now - 3_000L, now - 1_000L))
        )
        val aliceView = challengeView(rec, myUid = "alice", nowMs = now)
        assertEquals(ChallengeWinner.ME, aliceView.winner)
        assertEquals(ChallengeWaitingFor.DONE, aliceView.waitingFor)
        assertEquals(0, aliceView.triesLeft)

        val bobView = challengeView(rec, myUid = "bob", nowMs = now)
        assertEquals(ChallengeWinner.THEM, bobView.winner)
        assertEquals(ChallengeWaitingFor.DONE, bobView.waitingFor)
        assertEquals(0, bobView.triesLeft)
    }

    @Test
    fun `equal best score breaks tie by earlier timestamp and ties when equal`() {
        val createdAt = now - 50_000L
        val senderFirstRec = sampleRecord(
            createdAtMs = createdAt,
            attemptsByUid = mapOf("bob" to listOf(30, 40, 25)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 30_000L, now - 10_000L, now - 5_000L))
        )
        val aliceWinsTie = challengeView(senderFirstRec, myUid = "alice", nowMs = now)
        assertEquals(ChallengeWinner.ME, aliceWinsTie.winner)
        assertEquals(ChallengeWaitingFor.DONE, aliceWinsTie.waitingFor)

        val sameTimeRec = sampleRecord(
            createdAtMs = createdAt,
            attemptsByUid = mapOf("alice" to listOf(40), "bob" to listOf(40, 10, 12)),
            attemptTimestampsByUid = mapOf(
                "alice" to listOf(createdAt),
                "bob" to listOf(createdAt, createdAt + 1_000L, createdAt + 2_000L)
            )
        )
        val exactTie = challengeView(sameTimeRec, myUid = "bob", nowMs = now)
        assertEquals(ChallengeWinner.TIE, exactTie.winner)
        assertEquals(ChallengeWaitingFor.DONE, exactTie.waitingFor)
    }

    @Test
    fun `expired unplayed challenge sets expired true and waitingFor EXPIRED`() {
        val view = challengeView(sampleRecord(expiresAtMs = now - 1_000L), myUid = "bob", nowMs = now)
        assertTrue(view.expired)
        assertEquals(ChallengeWinner.NONE, view.winner)
        assertEquals(ChallengeWaitingFor.EXPIRED, view.waitingFor)
    }

    @Test
    fun `expired challenge with partial attempts below target awards sender win`() {
        val rec = sampleRecord(
            expiresAtMs = now - 1_000L,
            attemptsByUid = mapOf("bob" to listOf(28)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 5_000L))
        )
        val aliceView = challengeView(rec, myUid = "alice", nowMs = now)
        assertTrue(aliceView.expired)
        assertEquals(ChallengeWinner.ME, aliceView.winner)
        assertEquals(ChallengeWaitingFor.DONE, aliceView.waitingFor)
    }

    @Test
    fun `countActionableIncomingChallenges excludes sent, expired, beaten, and exhausted items`() {
        val actionable = sampleRecord(toUid = "bob")
        val sentByMe = sampleRecord(toUid = "charlie").copy(id = "ch_sent", fromUid = "bob")
        val expired = sampleRecord(toUid = "bob", expiresAtMs = now - 1L).copy(id = "ch_exp")
        val beaten = sampleRecord(
            toUid = "bob",
            status = ChallengeStatus.DONE,
            attemptsByUid = mapOf("bob" to listOf(55))
        ).copy(id = "ch_won")
        val count = countActionableIncomingChallenges(
            challenges = listOf(actionable, sentByMe, expired, beaten),
            myUid = "bob",
            nowMs = now
        )
        assertEquals(1, count)
    }
}
