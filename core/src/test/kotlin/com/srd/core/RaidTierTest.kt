package com.srd.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RaidTierTest {

    @Test
    fun ticketPrices() {
        val p = Profile()
        assertEquals(0, p.ticketPrice(1, RaidTier.NORMAL))
        assertEquals(150, p.ticketPrice(1, RaidTier.SECRET))
        assertEquals(450, p.ticketPrice(1, RaidTier.TOP_SECRET))
        assertEquals(0, p.ticketPrice(3, RaidTier.NORMAL))
        assertEquals(600, p.ticketPrice(3, RaidTier.SECRET))
        assertEquals(1800, p.ticketPrice(3, RaidTier.TOP_SECRET))
    }

    @Test
    fun lootAmountAndDangerScaleWithTier() {
        val seed = 20261128L
        val normal = Game(seed, emptyList(), 2, null, 0, RaidTier.NORMAL)
        val secret = Game(seed, emptyList(), 2, null, 0, RaidTier.SECRET)
        val top = Game(seed, emptyList(), 2, null, 0, RaidTier.TOP_SECRET)
        assertTrue("普通档容器应更少: ${normal.containers.size} vs ${secret.containers.size}",
            normal.containers.size < secret.containers.size)
        assertTrue("绝密档容器应更多: ${top.containers.size} vs ${secret.containers.size}",
            top.containers.size > secret.containers.size)
        assertTrue("普通档敌人应更少: ${normal.enemies.size} vs ${secret.enemies.size}",
            normal.enemies.size <= secret.enemies.size)
        assertTrue("绝密档敌人应更多: ${top.enemies.size} vs ${secret.enemies.size}",
            top.enemies.size >= secret.enemies.size)
        assertTrue("普通档不该有保险柜", normal.containers.none { it.kind == ContainerKind.SAFE })
    }

    @Test
    fun rareLootMoreCommonInTopSecret() {
        fun rareCount(raid: RaidTier): Int {
            val rng = Rng(1234567L)
            var rare = 0
            repeat(600) {
                for (def in Loot.roll(rng, ContainerKind.SAFE, 3, 5, raid)) {
                    if (def.rarity == Rarity.EPIC || def.rarity == Rarity.LEGENDARY) rare++
                }
            }
            return rare
        }
        val normal = rareCount(RaidTier.NORMAL)
        val secret = rareCount(RaidTier.SECRET)
        val top = rareCount(RaidTier.TOP_SECRET)
        assertTrue("稀有物应随档位上升: $normal / $secret / $top", normal < secret && secret < top)
    }

    @Test
    fun snapshotKeepsTierAndPaid() {
        val g = Game(99L, emptyList(), 2, null, 0, RaidTier.TOP_SECRET, 900)
        g.act(PlayerAction.Wait)
        val loaded = Game.fromText(g.toText())
        assertTrue("快照应能读回", loaded != null)
        assertEquals(RaidTier.TOP_SECRET, loaded!!.raid)
        assertEquals(900, loaded.ticketPaid)
        assertEquals(g.turn, loaded.turn)
    }

    @Test
    fun deathRefundUsesActuallyPaidTicket() {
        fun refund(raid: RaidTier, paid: Int): Int {
            val p = Profile()
            p.gold = 0
            p.runs = 1
            val g = Game(7L, emptyList(), 1, null, 0, raid, paid)
            g.status = Status.DEAD
            p.settle(g)
            return p.gold
        }
        assertEquals(0, refund(RaidTier.NORMAL, 0))
        assertEquals(75, refund(RaidTier.SECRET, 150))
        assertEquals(225, refund(RaidTier.TOP_SECRET, 450))
    }
}
