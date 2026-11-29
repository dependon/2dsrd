package com.srd.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class Tile(val passable: Boolean, val transparent: Boolean) {
    WALL(false, false),
    FLOOR(true, true);
}

class GameMap(val w: Int, val h: Int) {
    private val tiles = ByteArray(w * h)

    fun inBounds(x: Int, y: Int): Boolean = x in 0 until w && y in 0 until h

    fun tile(x: Int, y: Int): Tile {
        if (!inBounds(x, y)) return Tile.WALL
        return if (tiles[y * w + x].toInt() == 0) Tile.WALL else Tile.FLOOR
    }

    fun tile(idx: Int): Tile = tile(idx % w, idx / w)

    fun set(x: Int, y: Int, t: Tile) {
        if (inBounds(x, y)) tiles[y * w + x] = t.ordinal.toByte()
    }

    fun passable(x: Int, y: Int): Boolean = tile(x, y).passable

    fun passable(idx: Int): Boolean = tile(idx).passable
}

class Room(val x: Int, val y: Int, val w: Int, val h: Int) {
    val cx: Int get() = x + w / 2
    val cy: Int get() = y + h / 2
}

class Dungeon(val map: GameMap, val rooms: List<Room>)

/** 房间 + 走廊的地牢生成器。骨架随机，内容随后由 Game 投放。 */
object DungeonGen {

    fun generate(rng: Rng, w: Int, h: Int, targetRooms: Int): Dungeon {
        val map = GameMap(w, h)
        val rooms = ArrayList<Room>()
        var attempts = 0
        while (rooms.size < targetRooms && attempts < 500) {
            attempts++
            val rw = rng.range(5, 9)
            val rh = rng.range(4, 7)
            val x = rng.range(1, w - rw - 2)
            val y = rng.range(1, h - rh - 2)
            val room = Room(x, y, rw, rh)
            if (rooms.any { overlaps(it, room) }) continue
            rooms.add(room)
            for (yy in y until y + rh) for (xx in x until x + rw) map.set(xx, yy, Tile.FLOOR)
        }
        for (i in 0 until rooms.size - 1) connect(map, rng, rooms[i], rooms[i + 1])
        repeat(2 + rng.int(2)) {
            val a = rng.pick(rooms)
            val b = rng.pick(rooms)
            if (a !== b) connect(map, rng, a, b)
        }
        return Dungeon(map, rooms)
    }

    /** 两个房间之间留至少 1 格墙。 */
    private fun overlaps(a: Room, b: Room): Boolean =
        a.x - 1 < b.x + b.w && b.x < a.x + a.w + 1 &&
            a.y - 1 < b.y + b.h && b.y < a.y + a.h + 1

    private fun connect(map: GameMap, rng: Rng, a: Room, b: Room) {
        val x1 = a.cx
        val y1 = a.cy
        val x2 = b.cx
        val y2 = b.cy
        if (rng.chance(0.5)) {
            hCorridor(map, x1, x2, y1)
            vCorridor(map, y1, y2, x2)
        } else {
            vCorridor(map, y1, y2, x1)
            hCorridor(map, x1, x2, y2)
        }
    }

    private fun hCorridor(map: GameMap, x1: Int, x2: Int, y: Int) {
        for (x in min(x1, x2)..max(x1, x2)) map.set(x, y, Tile.FLOOR)
    }

    private fun vCorridor(map: GameMap, y1: Int, y2: Int, x: Int) {
        for (y in min(y1, y2)..max(y1, y2)) map.set(x, y, Tile.FLOOR)
    }
}

/** 视野：从玩家向四周投射线，被墙挡住就停。 */
object Fov {
    fun compute(map: GameMap, ox: Int, oy: Int, radius: Int, visible: BooleanArray) {
        java.util.Arrays.fill(visible, false)
        val limit = (radius + 0.5) * (radius + 0.5)
        for (dy in -radius..radius) for (dx in -radius..radius) {
            if (dx * dx + dy * dy <= limit) cast(map, ox, oy, ox + dx, oy + dy, visible)
        }
    }

    fun hasLine(map: GameMap, x0: Int, y0: Int, x1: Int, y1: Int): Boolean {
        var x = x0
        var y = y0
        val sx = if (x1 > x0) 1 else -1
        val sy = if (y1 > y0) 1 else -1
        val dx = abs(x1 - x0)
        val dy = -abs(y1 - y0)
        var err = dx + dy
        while (true) {
            if (x == x1 && y == y1) return true
            if (!(x == x0 && y == y0) && !map.tile(x, y).transparent) return false
            val e2 = 2 * err
            if (e2 >= dy) {
                err += dy
                x += sx
            }
            if (e2 <= dx) {
                err += dx
                y += sy
            }
        }
    }

    private fun cast(map: GameMap, x0: Int, y0: Int, x1: Int, y1: Int, visible: BooleanArray) {
        var x = x0
        var y = y0
        val sx = if (x1 > x0) 1 else -1
        val sy = if (y1 > y0) 1 else -1
        val dx = abs(x1 - x0)
        val dy = -abs(y1 - y0)
        var err = dx + dy
        while (true) {
            if (map.inBounds(x, y)) visible[y * map.w + x] = true else return
            if (x == x1 && y == y1) return
            if (!(x == x0 && y == y0) && !map.tile(x, y).transparent) return
            val e2 = 2 * err
            if (e2 >= dy) {
                err += dy
                x += sx
            }
            if (e2 <= dx) {
                err += dx
                y += sy
            }
        }
    }
}

/** A* 寻路（四方向）。既给玩家点击移动用，也给敌人追击用。 */
object Pathfinding {

    /** 注意：passable 放在最后，调用时可以直接写尾随 lambda。 */
    fun findPath(
        w: Int, h: Int, start: Int, goal: Int,
        maxExpand: Int = 5000, passable: (Int) -> Boolean
    ): List<Int> {
        if (start == goal || !passable(goal) || !passable(start)) return emptyList()
        return Search(w, h, passable, goal % w, goal / w).run(start, goal, maxExpand)
    }

    private class Search(
        val w: Int, val h: Int, val passable: (Int) -> Boolean,
        val gx: Int, val gy: Int
    ) {
        val n = w * h
        val g = IntArray(n) { Int.MAX_VALUE }
        val came = IntArray(n) { -1 }
        val closed = BooleanArray(n)
        val hf = IntArray(n + 1)
        val hi = IntArray(n + 1)
        var size = 0

        fun heur(i: Int) = abs(i % w - gx) + abs(i / w - gy)

        fun push(f: Int, i: Int) {
            size++
            hf[size] = f
            hi[size] = i
            var c = size
            while (c > 1) {
                val p = c / 2
                if (hf[p] <= hf[c]) break
                swap(p, c)
                c = p
            }
        }

        fun pop(): Int {
            val top = hi[1]
            hf[1] = hf[size]
            hi[1] = hi[size]
            size--
            var p = 1
            while (true) {
                var m = p
                if (2 * p <= size && hf[2 * p] < hf[m]) m = 2 * p
                if (2 * p + 1 <= size && hf[2 * p + 1] < hf[m]) m = 2 * p + 1
                if (m == p) break
                swap(p, m)
                p = m
            }
            return top
        }

        private fun swap(a: Int, b: Int) {
            val f = hf[a]; hf[a] = hf[b]; hf[b] = f
            val i = hi[a]; hi[a] = hi[b]; hi[b] = i
        }

        fun run(start: Int, goal: Int, maxExpand: Int): List<Int> {
            g[start] = 0
            push(heur(start), start)
            var expanded = 0
            while (size > 0) {
                val cur = pop()
                if (closed[cur]) continue
                if (cur == goal) break
                closed[cur] = true
                if (++expanded > maxExpand) break
                val cx = cur % w
                val cy = cur / w
                if (cx > 0) relax(cur, cur - 1)
                if (cx < w - 1) relax(cur, cur + 1)
                if (cy > 0) relax(cur, cur - w)
                if (cy < h - 1) relax(cur, cur + w)
            }
            if (came[goal] == -1) return emptyList()
            val path = ArrayList<Int>()
            var c = goal
            while (c != start) {
                path.add(c)
                c = came[c]
            }
            path.reverse()
            return path
        }

        private fun relax(cur: Int, next: Int) {
            if (closed[next] || !passable(next)) return
            val ng = g[cur] + 1
            if (ng < g[next]) {
                g[next] = ng
                came[next] = cur
                push(ng + heur(next), next)
            }
        }
    }
}
