package com.srd.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtectionTest {

    private fun findExtraction(kind: ExtractionKind, depth: Int, wallet: Int = 0): Pair<Game, Extraction> {
        for (seed in 1L..80L) {
            val g = Game(seed, depth = depth, wallet = wallet)
            val ex = g.extractions.firstOrNull { it.kind == kind } ?: continue
            return g to ex
        }
        throw AssertionError("no $kind extraction in depth $depth")
    }

    @Test
    fun extractionKindsByDepth() {
        val g1 = Game(3L, depth = 1)
        assertEquals(ExtractionKind.FREE, g1.extractions[0].kind)
        assertEquals(ExtractionKind.PAID, g1.extractions[1].kind)
        assertEquals(100, g1.extractions[1].fee)

        val g5 = Game(3L, depth = 5)
        assertTrue(g5.extractions.any { it.kind == ExtractionKind.ENDING })

        var sawCondition = false
        var sawTimed = false
        for (seed in 1L..30L) {
            val kinds = Game(seed, depth = 2).extractions.map { it.kind }
            sawCondition = sawCondition || ExtractionKind.CONDITION in kinds
            sawTimed = sawTimed || ExtractionKind.TIMED in kinds
        }
        assertTrue(sawCondition && sawTimed)
    }

    @Test
    fun paidExtractionNeedsGold() {
        val (poor, ex) = findExtraction(ExtractionKind.PAID, 1)
        poor.player.x = ex.x
        poor.player.y = ex.y
        assertFalse(poor.act(PlayerAction.Extract))
        assertNotNull(poor.extractionIssue(ex))

        val (rich, ex2) = findExtraction(ExtractionKind.PAID, 1, 1000)
        rich.player.x = ex2.x
        rich.player.y = ex2.y
        assertNull(rich.extractionIssue(ex2))
        assertTrue(rich.act(PlayerAction.Extract))
        rich.enemies.clear()
        repeat(3) { rich.act(PlayerAction.Wait) }
        assertEquals(Status.EXTRACTED, rich.status)
        assertEquals(ex2.fee, rich.goldSpent)
    }

    @Test
    fun conditionAndTimedExtractionRules() {
        val (g, ex) = findExtraction(ExtractionKind.CONDITION, 2)
        g.player.x = ex.x
        g.player.y = ex.y
        assertNotNull(g.extractionIssue(ex))
        g.player.inventory.add(Items.get("lantern"))
        assertNull(g.extractionIssue(ex))

        val (t, timed) = findExtraction(ExtractionKind.TIMED, 2)
        t.turn = 10
        assertNull(t.extractionIssue(timed))
        t.turn = 20
        assertNotNull(t.extractionIssue(timed))
    }

    @Test
    fun newbieRefundAndLoseStreakBonus() {
        val p = Profile()
        p.runs = 2
        p.gold = 0
        val g = Game(5L, depth = 1)
        g.status = Status.DEAD
        p.settle(g)
        assertEquals(75, p.gold)
        assertEquals(1, p.lossStreak)

        p.runs = 10
        p.lossStreak = 2
        val g2 = Game(6L, depth = 1)
        g2.status = Status.DEAD
        p.settle(g2)
        assertEquals(3, p.lossStreak)
        assertEquals(3, p.takeStreakBonus().size)
        assertEquals(0, p.lossStreak)
        assertEquals(0, p.takeStreakBonus().size)
    }

    @Test
    fun extractionFeeIsDeductedAtSettlement() {
        val p = Profile()
        p.gold = 1000
        val g = Game(9L, depth = 1, wallet = p.gold)
        val ex = g.extractions.first { it.kind == ExtractionKind.PAID }
        g.player.x = ex.x
        g.player.y = ex.y
        g.enemies.clear()
        g.act(PlayerAction.Extract)
        repeat(3) { g.act(PlayerAction.Wait) }
        assertEquals(Status.EXTRACTED, g.status)
        p.settle(g)
        assertEquals(900, p.gold)
        assertEquals(0, p.lossStreak)
    }
}
