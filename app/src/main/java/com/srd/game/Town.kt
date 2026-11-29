package com.srd.game

import com.srd.core.Pathfinding

/** 城镇场景：一张固定小地图，角色可以点击寻路走到 NPC 面前交谈。 */
object Town {
    const val W = 32
    const val H = 14

    data class Building(val x: Int, val y: Int, val w: Int, val h: Int, val label: String, val doorX: Int, val doorY: Int)
    data class Npc(val id: Int, val name: String, val role: String, val x: Int, val y: Int, val kind: Int)

    val buildings = listOf(
        Building(2, 1, 7, 4, "行会商行", 5, 5),
        Building(11, 1, 6, 4, "铁匠铺", 14, 5),
        Building(19, 1, 6, 4, "训练场", 22, 5),
        Building(26, 7, 5, 3, "下潜井", 28, 10)
    )

    val npcs = listOf(
        Npc(1, "秤婆", "收购 · 补给 · 仓库", 5, 6, 0),
        Npc(2, "炉头", "装备合成", 14, 6, 1),
        Npc(3, "老兵", "情报训练", 22, 6, 2),
        Npc(4, "守井人", "选择层数 · 下潜", 28, 10, 3)
    )

    val startX = 16
    val startY = 10

    private val blocked = BooleanArray(W * H).also { arr ->
        for (b in buildings) {
            for (y in b.y until b.y + b.h) for (x in b.x until b.x + b.w) arr[y * W + x] = true
        }
        // NPC 所占的格子也不能走
        for (n in npcs) arr[n.y * W + n.x] = true
    }

    fun passable(x: Int, y: Int): Boolean =
        x in 0 until W && y in 0 until H && !blocked[y * W + x]

    fun npcAt(x: Int, y: Int): Npc? = npcs.firstOrNull { it.x == x && it.y == y }

    /** 找 NPC 身边可站立的格子，并从玩家当前位置寻路过去。 */
    fun pathToNpc(npc: Npc, fromX: Int, fromY: Int): List<Int> {
        val dirs = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        var best: List<Int> = emptyList()
        for (d in dirs) {
            val gx = npc.x + d[0]
            val gy = npc.y + d[1]
            if (!passable(gx, gy)) continue
            val goal = gy * W + gx
            val p = Pathfinding.findPath(W, H, fromY * W + fromX, goal, 900) { passable(it % W, it / W) }
            if (p.isNotEmpty() && (best.isEmpty() || p.size < best.size)) best = p
        }
        return best
    }

    fun pathTo(x: Int, y: Int, fromX: Int, fromY: Int): List<Int> {
        if (!passable(x, y)) return emptyList()
        return Pathfinding.findPath(W, H, fromY * W + fromX, y * W + x, 900) { passable(it % W, it / W) }
    }
}
