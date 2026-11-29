package com.srd.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunSaveTest {

    private fun fingerprint(g: Game): String = buildString {
        append(g.seed).append('|').append(g.depth).append('|').append(g.turn).append('|')
        append(g.rng.state).append('|').append(g.status.name).append('|')
        append(g.intel).append('|').append(g.kills).append('|').append(g.searches).append('|')
        append(g.player.x).append(',').append(g.player.y).append(',')
        append(g.player.hp).append(',').append(g.player.satiety).append(',')
        append(g.player.hunger).append(',').append(g.player.bleedTurns).append(',')
        append(g.player.channel).append('|')
        append(g.player.inventory.entries().joinToString(";") { "${it.cell}:${it.def.id}" }).append('|')
        append(g.player.weapon?.id).append(',').append(g.player.armorItem?.id).append('|')
        append(g.enemies.joinToString(";") { "${it.type.id}:${it.id}:${it.x}:${it.y}:${it.hp}:${it.alert}:${it.tx}:${it.ty}" }).append('|')
        append(g.containers.joinToString(";") { "${it.id}:${it.progress}:${it.searched}:${it.turnsNeeded}" }).append('|')
        append(g.ground.joinToString(";") { "${it.x}:${it.y}:${it.def.id}" }).append('|')
        append(g.explored.count { it })
    }

    @Test
    fun snapshotRoundTripAndContinuesDeterministically() {
        val g = Game(4242L, depth = 2, training = intArrayOf(1, 1, 0, 1, 0))
        repeat(12) { t ->
            val d = Game.DIRS[g.rng.int(4)]
            g.act(PlayerAction.Step(d[0], d[1]))
            g.events.clear()
        }
        val container = g.containers.first()
        g.player.x = container.x
        g.player.y = container.y
        g.act(PlayerAction.Search)
        g.events.clear()

        val text = g.toText()
        val h = Game.fromText(text) ?: throw AssertionError("valid snapshot rejected")
        assertEquals(fingerprint(g), fingerprint(h), "restored run differs from saved run")

        val actions = listOf(
            PlayerAction.Search, PlayerAction.Wait, PlayerAction.Wait,
            PlayerAction.Search, PlayerAction.Wait, PlayerAction.Extract
        )
        for (a in actions) {
            g.act(a)
            h.act(a)
            g.events.clear()
            h.events.clear()
        }
        assertEquals(fingerprint(g), fingerprint(h), "restored run diverged after continuing")
        assertTrue(g.turn > 12)
    }

    @Test
    fun brokenSnapshotsAreRejected() {
        assertNull(Game.fromText("not a snapshot"))
        val g = Game(17L)
        assertNull(Game.fromText(g.toText().replace("STATUS RUNNING", "STATUS NOPE")))
        assertNull(Game.fromText(g.toText().replace("SEED 17", "SEED abc")))
        assertNull(Game.fromText(g.toText().replace("EXPLORED ", "EXPLORED x")))
    }
}
