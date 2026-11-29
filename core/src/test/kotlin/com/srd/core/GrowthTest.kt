package com.srd.core

import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GrowthTest {

    private fun training(vararg levels: Int): IntArray {
        val t = IntArray(Training.COUNT)
        for (i in levels.indices) t[i] = levels[i]
        return t
    }

    @Test
    fun equipmentRaisesStatsAndPenetratesArmor() {
        val g = Game(11L, listOf(Items.get("ironsword"), Items.get("leather")))
        val p = g.player
        assertEquals(8, p.atk)
        assertEquals(2, p.armor)
        assertEquals(0, p.pen)
        assertEquals(7, p.inventory.usedCells)   // 铁剑 1×3 加皮甲 2×2
        assertTrue(g.act(PlayerAction.Equip(0)))
        assertTrue(g.act(PlayerAction.Equip(1)))   // 皮甲是 2×2，锚点在 (1,0)
        assertEquals(12, p.atk)
        assertEquals(6, p.armor)
        assertEquals(1, p.pen)
        // 装备不占背包格
        assertEquals(0, p.inventory.usedCells)
        assertEquals(2, p.carried().size)
        g.act(PlayerAction.Unequip(EquipSlot.WEAPON))   // 卸下不消耗回合，所以 act 返回 false
        assertNull(p.weapon)
        assertEquals(8, p.atk)
        assertEquals(3, p.inventory.usedCells)
    }

    @Test
    fun swappingEquipmentPutsTheOldOneBackInTheBag() {
        val g = Game(12L, listOf(Items.get("ironsword"), Items.get("steelaxe")))
        g.act(PlayerAction.Equip(0))
        g.act(PlayerAction.Equip(1))
        assertEquals(16, g.player.atk)
        assertEquals(2, g.player.pen)
        assertEquals(1, g.player.inventory.count("ironsword"))
        g.act(PlayerAction.Unequip(EquipSlot.ARMOR))   // 本来就没穿护甲
        assertNull(g.player.armorItem)
    }

    @Test
    fun deathDropsEquipmentToo() {
        val g = Game(13L, listOf(Items.get("ironsword")))
        g.act(PlayerAction.Equip(0))
        assertNull(g.player.inventory.itemAt(0))
        var t = 0
        while (g.status == Status.RUNNING && t < 400) {
            g.act(PlayerAction.Wait)
            g.events.clear()
            t++
        }
        assertEquals(Status.DEAD, g.status)
        assertTrue(g.lostItems.contains(Items.get("ironsword")))
        assertNull(g.player.weapon)
        assertEquals(0, g.player.inventory.usedCells)
    }

    @Test
    fun deeperFloorsHaveStrongerEnemiesLongerBudgetsAndBetterLoot() {
        val d1 = Game(21L, depth = 1)
        val d5 = Game(21L, depth = 5)
        assertEquals(160, d1.turnBudget)
        assertEquals(240, d5.turnBudget)
        val guards1 = d1.enemies.filter { it.type == EnemyType.GUARD }
        val guards5 = d5.enemies.filter { it.type == EnemyType.GUARD }
        if (guards1.isNotEmpty() && guards5.isNotEmpty()) {
            assertTrue(guards5[0].hp > guards1[0].hp)
            assertEquals(guards1[0].armor + 8, guards5[0].armor)
        }
        assertTrue(d5.rooms.size >= d1.rooms.size)
        assertTrue(d5.enemies.none { it.type.minDepth > 5 })
        // 深层专属材料不会在第 1 层出现
        for (seed in 1L..60L) {
            val g = Game(seed, depth = 1)
            repeat(400) { roll ->
                Loot.roll(g.rng, ContainerKind.entries[roll % 3], 3, 1).forEach {
                    assertTrue(it.id != "refined" && it.id != "gear", "depth-1 loot contained ${it.id}")
                }
            }
        }
    }

    @Test
    fun trainingChangesStartingStatsAndSurvivesSaveLoad() {
        val p = Profile()
        p.intel = 100
        assertTrue(p.trainUp(Training.HP))
        assertTrue(p.trainUp(Training.ATK))
        assertTrue(p.trainUp(Training.ARMOR))
        assertEquals(100 - 5 - 5 - 5, p.intel)
        val loaded = Profile.fromText(p.toText())
        requireNotNull(loaded)
        val g = Game(31L, depth = 1, training = loaded.train)
        assertEquals(68, g.player.maxHp)
        assertEquals(9, g.player.atk)
        assertEquals(3, g.player.armor)
        assertFalse(loaded.trainUp(Training.LOOT) && loaded.trainUp(Training.LOOT) && loaded.trainUp(Training.LOOT))
    }

    @Test
    fun craftingConsumesMaterialsAndProducesEquipment() {
        val p = Profile()
        repeat(3) { p.stash.add(Items.get("iron")) }
        repeat(2) { p.stash.add(Items.get("scrap")) }
        val sword = Recipes.ALL.first { it.id == "ironsword" }
        assertTrue(p.canCraft(sword))
        assertTrue(p.craft(sword))
        assertEquals(0, p.stash.count("iron"))
        assertEquals(0, p.stash.count("scrap"))
        assertEquals(1, p.stash.count("ironsword"))
        assertFalse(p.craft(sword))
        val plate = Recipes.ALL.first { it.id == "plate" }
        assertFalse(p.canCraft(plate))
        assertFalse(p.craft(plate))
    }

    @Test
    fun deeperFloorsUnlockOnlyAfterExtractingThere() {
        val p = Profile()
        assertEquals(1, p.unlockedDepth)
        assertEquals(150, p.ticketPrice(1))
        assertEquals(300, p.ticketPrice(2))
        assertEquals(2400, p.ticketPrice(5))
        // 造一个"在第 2 层撤离成功"的局
        for (seed in 1L..80L) {
            val g = Game(seed, depth = 2)
            val ex = g.extractions[0]
            val path = Pathfinding.findPath(
                g.map.w, g.map.h, g.cell(g.player.x, g.player.y), g.cell(ex.x, ex.y)
            ) { g.map.passable(it) }
            for (c in path) {
                if (g.status != Status.RUNNING) break
                val dx = c % g.map.w - g.player.x
                val dy = c / g.map.w - g.player.y
                if (abs(dx) + abs(dy) == 1) g.act(PlayerAction.Step(dx, dy))
            }
            if (!g.isOnExtraction() || g.status != Status.RUNNING) continue
            g.act(PlayerAction.Extract)
            g.act(PlayerAction.Wait)
            g.act(PlayerAction.Wait)
            if (g.status != Status.EXTRACTED) continue
            p.settle(g)
            break
        }
        assertEquals(2, p.bestDepth)
        assertEquals(3, p.unlockedDepth)
        val reloaded = Profile.fromText(p.toText())
        requireNotNull(reloaded)
        assertEquals(3, reloaded.unlockedDepth)
    }

    @Test
    fun equippedGearIsCarriedHomeOnExtraction() {
        val p = Profile()
        for (seed in 1L..80L) {
            val g = Game(seed, listOf(Items.get("ironsword")))
            g.act(PlayerAction.Equip(0))
            val ex = g.extractions[0]
            val path = Pathfinding.findPath(
                g.map.w, g.map.h, g.cell(g.player.x, g.player.y), g.cell(ex.x, ex.y)
            ) { g.map.passable(it) }
            for (c in path) {
                if (g.status != Status.RUNNING) break
                val dx = c % g.map.w - g.player.x
                val dy = c / g.map.w - g.player.y
                if (abs(dx) + abs(dy) == 1) g.act(PlayerAction.Step(dx, dy))
            }
            if (!g.isOnExtraction() || g.status != Status.RUNNING) continue
            g.act(PlayerAction.Extract)
            g.act(PlayerAction.Wait)
            g.act(PlayerAction.Wait)
            if (g.status != Status.EXTRACTED) continue
            p.settle(g)
            assertEquals(1, p.stash.count("ironsword"))
            assertNull(g.player.weapon)
            assertEquals(0, g.player.inventory.usedCells)
            return
        }
        throw AssertionError("no extraction happened")
    }

    @Test
    fun hungerTrainingSlowsTheClock() {
        fun satietyAfter(turns: Int, training: IntArray): Int {
            val g = Game(41L, emptyList(), training = training)
            repeat(turns) {
                if (g.player.satiety <= 0 || g.status != Status.RUNNING) return@repeat
                g.act(PlayerAction.Wait)
                g.events.clear()
            }
            return g.player.satiety
        }
        val plain = satietyAfter(20, Game.DEFAULT_TRAINING)
        val trained = satietyAfter(20, training(0, 0, 0, 0, 3))
        assertEquals(60, plain)
        // 耐饿 3 级：每回合只掉 1.1 点，20 回合共掉 22 点
        assertEquals(78, trained)
        assertNotEquals(plain, trained)
    }
}
