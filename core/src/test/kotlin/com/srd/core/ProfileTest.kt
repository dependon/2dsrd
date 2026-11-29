package com.srd.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileTest {

    /** 让一局游戏撤离成功；死在半路上返回 null。 */
    private fun extractWith(seed: Long): Game? {
        val g = Game(seed, listOf(Items.get("lantern"), Items.get("iron")))
        val ex = g.extractions[0]
        val path = Pathfinding.findPath(
            g.map.w, g.map.h, g.cell(g.player.x, g.player.y), g.cell(ex.x, ex.y)
        ) { g.map.passable(it) }
        for (c in path) {
            if (g.status != Status.RUNNING) return null
            val dx = c % g.map.w - g.player.x
            val dy = c / g.map.w - g.player.y
            if (kotlin.math.abs(dx) + kotlin.math.abs(dy) == 1) g.act(PlayerAction.Step(dx, dy))
        }
        if (!g.isOnExtraction() || g.status != Status.RUNNING) return null
        g.act(PlayerAction.Extract)
        g.act(PlayerAction.Wait)
        g.act(PlayerAction.Wait)
        return if (g.status == Status.EXTRACTED) g else null
    }

    private fun firstExtractedGame(): Game {
        for (seed in 1L..60L) extractWith(seed)?.let { return it }
        throw AssertionError("no seed produced a successful extraction")
    }

    @Test
    fun extractedItemsGoToStashAndSurviveSaveLoad() {
        val p = Profile()
        val g = firstExtractedGame()
        val result = p.settle(g)
        assertEquals(1, p.extracts)
        assertEquals(g.extractedItems.size, result.stored)
        assertEquals(0, result.sold)
        assertEquals(g.intel, p.intel)
        // 结算后局内背包被清空，东西都在仓库里
        assertEquals(0, g.player.inventory.usedCells)
        assertEquals(g.extractedItems.sumOf { it.w * it.h }, p.stash.usedCells)
        assertTrue(p.stash.items().contains(Items.get("lantern")))

        // 存成文本再读回来，仓库一格不差
        val loaded = Profile.fromText(p.toText())
        requireNotNull(loaded)
        assertEquals(p.intel, loaded.intel)
        assertEquals(p.extracts, loaded.extracts)
        assertEquals(p.stash.entries(), loaded.stash.entries())
    }

    @Test
    fun deathBringsNothingHome() {
        var p = Profile()
        for (seed in 1L..40L) {
            val g = Game(seed)
            var t = 0
            while (t < 300 && g.status == Status.RUNNING) {
                g.act(PlayerAction.Wait)
                g.events.clear()
                t++
            }
            if (g.status != Status.DEAD) continue
            val intelBefore = p.intel
            val r = p.settle(g)
            assertEquals(0, r.stored)
            assertEquals(0, p.stash.usedCells)
            // 新手保护：前 5 局死亡返还一半门票
            assertTrue(p.gold >= 0)
            assertEquals(intelBefore + g.intel, p.intel)
            p = p
        }
    }

    @Test
    fun buyAndSellUseFairPrices() {
        val p = Profile()
        p.gold = 1000
        assertTrue(p.buy("potion"))
        assertEquals(920, p.gold)
        val cell = p.stash.entries().single().cell
        assertEquals(40, p.sell(cell))
        assertEquals(960, p.gold)
        assertEquals(0, p.stash.usedCells)
        p.gold = 10
        assertFalse(p.buy("bread"))
        assertEquals(10, p.gold)
    }

    @Test
    fun corruptedTextIsRejected() {
        assertNull(Profile.fromText(""))
        assertNull(Profile.fromText("SRD1\nGOLD abc\n"))
        assertNull(Profile.fromText("SRD1\nSTASH 10 8\nno_such_item 0 0\n"))
        assertNull(Profile.fromText("GOLD 5\n"))
    }

    @Test
    fun customKitIsCarriedIntoTheRun() {
        val kit = listOf(Items.get("silvercup"), Items.get("ration"))
        val g = Game(5L, kit)
        assertEquals(kit, g.player.inventory.items())
        assertTrue(Game(5L).player.inventory.items().contains(Items.get("bread")))
    }
}
