package com.srd.core

import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {

    @Test
    fun dungeonIsFullyReachable() {
        for (seed in 1L..150L) {
            val g = Game(seed)
            assertTrue(g.rooms.size >= 9, "seed $seed produced only ${g.rooms.size} rooms")
            val dist = g.distancesFromPlayer()
            for (r in g.rooms) {
                assertTrue(dist[r.cy * g.map.w + r.cx] >= 0, "seed $seed: room unreachable")
            }
            for (e in g.extractions) {
                assertTrue(dist[e.y * g.map.w + e.x] >= 0, "seed $seed: extraction unreachable")
            }
            for (c in g.containers) {
                assertTrue(g.map.passable(c.x, c.y), "seed $seed: container in a wall")
                assertTrue(dist[c.y * g.map.w + c.x] >= 0, "seed $seed: container unreachable")
            }
            for (e in g.enemies) {
                assertTrue(g.map.passable(e.x, e.y), "seed $seed: enemy in a wall")
            }
            assertTrue(g.extractions.size == 2, "seed $seed: expected 2 extractions")
        }
    }

    @Test
    fun randomPlayNeverCrashes() {
        var extracted = 0
        var dead = 0
        for (seed in 1L..300L) {
            val g = Game(seed)
            for (t in 0 until 300) {
                if (g.status != Status.RUNNING) break
                val a = if (g.rng.chance(0.7)) {
                    val d = Game.DIRS[g.rng.int(4)]
                    PlayerAction.Step(d[0], d[1])
                } else {
                    g.rng.pick(
                        listOf(PlayerAction.Wait, PlayerAction.Search, PlayerAction.Extract)
                    )
                }
                g.act(a)
                g.events.clear()
            }
            when (g.status) {
                Status.EXTRACTED -> extracted++
                Status.DEAD -> {
                    dead++
                    assertTrue(g.player.inventory.usedCells == 0, "seed $seed: dead player still holds items")
                    assertTrue(g.player.hp <= 0 || g.collapseWarn > 10, "seed $seed: died with hp ${g.player.hp}")
                }
                Status.RUNNING -> {}
            }
        }
        println("random play: extracted=$extracted dead=$dead")
    }

    @Test
    fun pathfindingFollowsPassableCells() {
        val g = Game(7L)
        val start = g.cell(g.player.x, g.player.y)
        val goal = g.cell(g.extractions[1].x, g.extractions[1].y)
        val path = Pathfinding.findPath(
            g.map.w, g.map.h, start, goal
        ) { g.map.passable(it) && g.enemyAtCell(it) == null }
        assertTrue(path.isNotEmpty())
        assertEquals(goal, path.last())
        var prev = start
        for (c in path) {
            assertEquals(1, manhattan(prev, c, g.map.w))
            assertTrue(g.map.passable(c))
            prev = c
        }
    }

    @Test
    fun inventoryPlacesShapedItems() {
        val inv = Inventory(6, 4)
        assertTrue(inv.add(Items.get("lantern")))   // 1x2
        assertTrue(inv.add(Items.get("silvercup"))) // 2x2
        assertTrue(inv.add(Items.get("bread")))
        assertEquals(7, inv.usedCells)
        assertEquals(495, inv.totalValue)
        val lanternCell = inv.entries().first { it.def.id == "lantern" }.cell
        assertEquals(lanternCell, inv.anchorOf(lanternCell + 6))
        inv.remove(lanternCell)
        assertEquals(5, inv.usedCells)
        val full = Inventory(2, 2)
        assertTrue(full.add(Items.get("silvercup")))
        assertTrue(!full.add(Items.get("bread")))
    }

    @Test
    fun extractionWorksAfterThreeTurns() {
        var extracted = 0
        for (seed in 1L..40L) {
            val g = Game(seed)
            val ex = g.extractions[0]
            val path = Pathfinding.findPath(
                g.map.w, g.map.h, g.cell(g.player.x, g.player.y), g.cell(ex.x, ex.y)
            ) { g.map.passable(it) }
            assertTrue(path.isNotEmpty(), "seed $seed: no path to extraction")
            for (c in path) {
                if (g.status != Status.RUNNING) break
                val dx = c % g.map.w - g.player.x
                val dy = c / g.map.w - g.player.y
                if (abs(dx) + abs(dy) != 1) continue
                val before = g.turn
                assertTrue(g.act(PlayerAction.Step(dx, dy)), "seed $seed: step was rejected")
                assertEquals(before + 1, g.turn)
            }
            if (g.status != Status.RUNNING || !g.isOnExtraction()) continue
            assertTrue(g.act(PlayerAction.Extract))
            assertTrue(g.player.channel == Game.CHANNEL_TURNS - 1)
            assertTrue(g.act(PlayerAction.Wait))
            assertTrue(g.status == Status.RUNNING)
            g.act(PlayerAction.Wait)
            if (g.status == Status.EXTRACTED) {
                extracted++
                assertTrue(g.extractedItems.size == 5, "seed $seed: should carry 5 starting items")
                assertEquals(g.player.inventory.items(), g.extractedItems)
            }
        }
        println("extraction test: extracted=$extracted of 40")
        assertTrue(extracted >= 30, "too few successful extractions: $extracted")
    }

    @Test
    fun movingCancelsExtraction() {
        val g = Game(3L)
        val ex = g.extractions[0]
        // 直接把玩家放到撤离点上，只测规则
        g.player.x = ex.x
        g.player.y = ex.y
        g.act(PlayerAction.Extract)
        assertTrue(g.player.channel > 0)
        val d = Game.DIRS.first { g.map.passable(g.player.x + it[0], g.player.y + it[1]) }
        g.act(PlayerAction.Step(d[0], d[1]))
        assertEquals(0, g.player.channel)
        assertEquals(Status.RUNNING, g.status)
    }

    private fun manhattan(a: Int, b: Int, w: Int): Int =
        kotlin.math.abs(a % w - b % w) + kotlin.math.abs(a / w - b / w)
}
