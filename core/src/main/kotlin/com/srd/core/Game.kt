package com.srd.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Status { RUNNING, EXTRACTED, DEAD }

sealed class PlayerAction {
    data class Step(val dx: Int, val dy: Int) : PlayerAction()
    object Wait : PlayerAction()
    object Search : PlayerAction()
    object Extract : PlayerAction()
    data class UseItem(val cell: Int) : PlayerAction()
    data class DropItem(val cell: Int) : PlayerAction()
    data class Equip(val cell: Int) : PlayerAction()
    data class Unequip(val slot: EquipSlot) : PlayerAction()
}

/**
 * 一局游戏的全部状态与规则。纯 Kotlin，不引用任何 Android 类。
 * 表现层只做两件事：调用 act() 提交玩家行动，读取状态并播放事件。
 *
 * @param depth    地牢层数 1–5，越深敌人越强、战利品越好
 * @param kit      开局背包里的东西
 * @param training 行会训练等级，来自跨局存档
 */
class Game(
    val seed: Long,
    private val kit: List<ItemDef>? = null,
    val depth: Int = DEPTH_MIN,
    training: IntArray? = null,
    wallet: Int = 0,
    val raid: RaidTier = RaidTier.SECRET,
    /** 本局实际支付的门票，死亡时按它的一半返还（新手保护）。 */
    val ticketPaid: Int = 0
) {

    companion object {
        const val MAP_W = 48
        const val MAP_H = 30
        const val FOV_RADIUS = 7
        const val TURN_BUDGET = 160
        const val CHANNEL_TURNS = 3
        const val ARMOR_K = 20.0
        const val HIT_CHANCE = 0.88
        const val CRIT_CHANCE = 0.05
        const val DEPTH_MIN = 1
        const val DEPTH_MAX = 5
        val DIRS = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        val DEFAULT_TRAINING = IntArray(Training.COUNT)

        /** 地图由种子重建，房间数也由种子决定，不单独存地图瓦片。 */
        fun roomTarget(seed: Long, depth: Int): Int {
            val d = depth.coerceIn(DEPTH_MIN, DEPTH_MAX)
            return min(16, Rng(seed).range(9, 12) + 2 * (d - 1))
        }

        /** 读回一局快照。任何字段不合法都返回 null，调用方回退到城镇。 */
        fun fromText(text: String): Game? {
            return try {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            if (lines.isEmpty() || lines[0] != "SRDRUN1") return null
            var seed = 0L
            var depth = 1
            var rngState = 0L
            var turn = 0
            var status = Status.RUNNING
            var intel = 0
            var kills = 0
            var searches = 0
            var endReason = ""
            var walletVal = 0
            var spentVal = 0
            var collapseWarn = 0
            var nextId = 1
            var drain = 0.0
            var raid = RaidTier.SECRET
            var paid = 0
            var px = -1
            var py = -1
            var hp = 0
            var satiety = 0
            var hunger = 0
            var bleed = 0
            var channel = 0
            val train = IntArray(Training.COUNT)
            var weaponId: String? = null
            var armorId: String? = null
            val inv = ArrayList<Pair<Int, String>>()
            val enes = ArrayList<List<String>>()
            val cons = ArrayList<List<String>>()
            val exts = ArrayList<List<String>>()
            val grds = ArrayList<List<String>>()
            var exploredText = ""
            val lost = ArrayList<String>()
            val taken = ArrayList<String>()

            for (line in lines.drop(1)) {
                val p = line.split(' ')
                when (p[0]) {
                    "SEED" -> seed = p[1].toLong()
                    "DEPTH" -> depth = p[1].toInt()
                    "RNG" -> rngState = p[1].toLong()
                    "TURN" -> turn = p[1].toInt()
                    "STATUS" -> status = Status.valueOf(p[1])
                    "INTEL" -> intel = p[1].toInt()
                    "KILLS" -> kills = p[1].toInt()
                    "SEARCHES" -> searches = p[1].toInt()
                    "END" -> if (p.size > 1) endReason = p[1].replace('_', ' ')
                    "WALLET" -> walletVal = p[1].toInt()
                    "SPENT" -> spentVal = p[1].toInt()
                    "WARN" -> collapseWarn = p[1].toInt()
                    "NEXTID" -> nextId = p[1].toInt()
                    "DRAIN" -> drain = p[1].toDouble()
                    "RAID" -> raid = RaidTier.fromName(p[1])
                    "PAID" -> paid = p[1].toInt()
                    "PLAYER" -> {
                        px = p[1].toInt(); py = p[2].toInt(); hp = p[3].toInt()
                        satiety = p[4].toInt(); hunger = p[5].toInt()
                        bleed = p[6].toInt(); channel = p[7].toInt()
                    }
                    "TRAIN" -> for (i in 0 until Training.COUNT) train[i] = p[i + 1].toInt()
                    "GEAR" -> {
                        weaponId = if (p[1] == "-") null else p[1]
                        armorId = if (p[2] == "-") null else p[2]
                    }
                    "INV" -> inv.add(p[1].toInt() to p[2])
                    "ENE" -> enes.add(p)
                    "CON" -> cons.add(p)
                    "EXT" -> exts.add(p)
                    "GRD" -> grds.add(p)
                    "EXPLORED" -> exploredText = p[1]
                    "LOST" -> if (p.size > 1) lost.addAll(p.drop(1))
                    "TAKEN" -> if (p.size > 1) taken.addAll(p.drop(1))
                    else -> return null
                }
            }
            if (status != Status.RUNNING || px < 0 || py < 0) return null

            val g = Game(seed, emptyList<ItemDef>(), depth, train, walletVal, raid, paid)
            g.events.clear()
            g.goldSpent = spentVal
            g.rng.state = rngState
            g.turn = turn
            g.status = status
            g.intel = intel
            g.kills = kills
            g.searches = searches
            g.endReason = endReason
            g.collapseWarn = collapseWarn
            g.nextEntityId = nextId
            g.drainAcc = drain
            val p = g.player
            p.x = px; p.y = py; p.hp = hp; p.satiety = satiety
            p.hunger = hunger; p.bleedTurns = bleed; p.channel = channel
            p.weapon = weaponId?.let { Items.byId[it] ?: return null }
            p.armorItem = armorId?.let { Items.byId[it] ?: return null }
            for ((cell, id) in inv) {
                val def = Items.byId[id] ?: return null
                if (!p.inventory.addAt(def, cell % p.inventory.w, cell / p.inventory.w)) return null
            }
            g.enemies.clear()
            for (p2 in enes) {
                val type = EnemyType.values().firstOrNull { it.id == p2[1] } ?: return null
                val e = Enemy(type, p2[2].toInt(), p2[3].toInt(), p2[4].toInt(), depth)
                e.hp = p2[5].toInt()
                e.alert = p2[6].toInt()
                e.tx = p2[7].toInt()
                e.ty = p2[8].toInt()
                g.enemies.add(e)
            }
            g.containers.clear()
            for (p2 in cons) {
                val c = Container(p2[1].toInt(), ContainerKind.valueOf(p2[2]), p2[3].toInt(), p2[4].toInt())
                c.progress = p2[5].toInt()
                c.searched = p2[6].toInt() != 0
                c.turnsNeeded = p2[7].toInt()
                g.containers.add(c)
            }
            g.extractions.clear()
            for (p2 in exts) {
                val kind = if (p2.size > 4) ExtractionKind.valueOf(p2[4]) else ExtractionKind.FREE
                val fee = if (p2.size > 5) p2[5].toInt() else 0
                val need = if (p2.size > 6 && p2[6] != "-") p2[6] else null
                g.extractions.add(Extraction(p2[1].toInt(), p2[2].toInt(), p2[3].toInt(), kind, fee, need))
            }
            g.ground.clear()
            for (p2 in grds) {
                val def = Items.byId[p2[3]] ?: return null
                g.ground.add(GroundItem(p2[1].toInt(), p2[2].toInt(), def))
            }
            if (exploredText.length != g.explored.size) return null
            for (i in g.explored.indices) g.explored[i] = exploredText[i] == '1'
            g.lostItems = lost.mapNotNull { Items.byId[it] }
            g.extractedItems = taken.mapNotNull { Items.byId[it] }
            g.rebuildExploredRooms()
            g.computeFov()
            g
            } catch (e: Exception) {
                null
            }
        }
    }

    val rng = Rng(seed)
    private val d = depth.coerceIn(DEPTH_MIN, DEPTH_MAX)
    private val train: IntArray
    private val dungeon = DungeonGen.generate(rng, MAP_W, MAP_H, roomTarget(seed, d))
    val map: GameMap = dungeon.map
    val rooms: List<Room> = dungeon.rooms

    val player: Player
    val enemies = ArrayList<Enemy>()
    val containers = ArrayList<Container>()
    val extractions = ArrayList<Extraction>()
    val ground = ArrayList<GroundItem>()

    val visible = BooleanArray(map.w * map.h)
    val explored = BooleanArray(map.w * map.h)
    private val exploredRooms = BooleanArray(rooms.size)

    /** 表现层每回合来这里取事件并播放。 */
    val events = ArrayList<GameEvent>(32)

    var turn = 0
    /** 回合预算：耗尽后地牢开始坍塌。每深一层 +20。 */
    val turnBudget = TURN_BUDGET + 20 * (d - 1)
    var status = Status.RUNNING
    var intel = 0
    var kills = 0
    var searches = 0
    var endReason = ""
    var lostItems: List<ItemDef> = emptyList()
    var extractedItems: List<ItemDef> = emptyList()

    /** 撤离时支付的金币由本局持有，结算时同步回 Profile。 */
    private var wallet = wallet
    var goldSpent = 0

    var collapseWarn = 0

    private var nextEntityId = 1
    private var startDist: IntArray? = null
    private var drainAcc = 0.0

    init {
        train = IntArray(Training.COUNT)
        if (training != null) for (i in train.indices) train[i] = training[i]
        player = Player(rooms[0].cx, rooms[0].cy, train)

        computeFov()
        markExploredRooms()

        val occ = HashSet<Int>()
        occ.add(cell(player.x, player.y))
        val dist = distancesFromPlayer()
        fun roomDist(r: Room): Int = dist[r.cy * map.w + r.cx].let { if (it < 0) 9999 else it }

        val others = rooms.drop(1)
        val nearRoom = if (others.isEmpty()) rooms[0] else others.minByOrNull { roomDist(it) }!!
        val farRoom = if (others.isEmpty()) rooms[0] else others.maxByOrNull { roomDist(it) }!!

        val farKind = when {
            d >= Game.DEPTH_MAX -> ExtractionKind.ENDING
            d >= 2 -> if (rng.chance(0.5)) ExtractionKind.CONDITION else ExtractionKind.TIMED
            else -> ExtractionKind.PAID
        }
        val farFee = (100 * Math.pow(1.5, d - 1.0)).toInt()
        freeCellIn(nearRoom, occ)?.let {
            extractions.add(Extraction(9000, it % map.w, it / map.w, ExtractionKind.FREE))
        }
        freeCellIn(farRoom, occ)?.let {
            extractions.add(
                Extraction(
                    9001, it % map.w, it / map.w, farKind, farFee,
                    if (farKind == ExtractionKind.CONDITION) "lantern" else null
                )
            )
        }

        for (ri in rooms.indices) {
            val r = rooms[ri]
            if (ri == 0) continue
            val tier = tierOf(roomDist(r))

            for (k in adjustContainers(containerKindsFor(tier))) {
                val c = freeCellIn(r, occ) ?: continue
                occ.add(c)
                val ct = Container(1000 + containers.size, k, c % map.w, c / map.w)
                ct.turnsNeeded = (k.turns - train[Training.LOOT]).coerceAtLeast(1)
                containers.add(ct)
            }

            for (t in adjustEnemies(enemyTypesFor(tier))) {
                val c = freeCellIn(r, occ) ?: continue
                occ.add(c)
                enemies.add(Enemy(t, nextEntityId++, c % map.w, c / map.w, d))
            }
        }

        for (def in kit ?: Profile.starterKit()) player.inventory.add(def)

        if (kit == null) {
            msg("行会给了你 3 份硬面包和 2 卷绷带。")
        } else {
            msg(if (kit.isEmpty()) "你两手空空地下了地牢。" else "你带着 ${kit.size} 件物品下潜。")
        }
        msg("这里是第 $d 层 · ${raid.label}。点击地面移动，走到绿色撤离点坚持 ${CHANNEL_TURNS} 回合即可撤离。")
    }

    // ---------------------------------------------------------------- 投放规则

    /** 普通档容器更少、没有保险柜；绝密档每个房间多一个保险柜。 */
    private fun adjustContainers(base: List<ContainerKind>): List<ContainerKind> = when (raid) {
        RaidTier.NORMAL -> base.dropLast(1)
            .map { if (it == ContainerKind.SAFE) ContainerKind.CABINET else it }
            .ifEmpty { listOf(ContainerKind.CRATE) }
        RaidTier.SECRET -> base
        RaidTier.TOP_SECRET -> base + ContainerKind.SAFE
    }

    /** 普通档少一只敌人；绝密档多一只同类敌人。 */
    private fun adjustEnemies(base: List<EnemyType>): List<EnemyType> = when (raid) {
        RaidTier.NORMAL -> if (base.size > 1) base.dropLast(1) else base
        RaidTier.SECRET -> base
        RaidTier.TOP_SECRET -> base + base.last()
    }

    private fun containerKindsFor(tier: Int): List<ContainerKind> {
        val base: List<ContainerKind> = when (tier) {
            0 -> if (d >= 3) listOf(ContainerKind.CRATE, ContainerKind.CRATE, ContainerKind.CRATE)
            else listOf(ContainerKind.CRATE, ContainerKind.CRATE)
            1 -> if (d >= 2) listOf(ContainerKind.CRATE, ContainerKind.CABINET, ContainerKind.CABINET)
            else listOf(ContainerKind.CRATE, ContainerKind.CABINET)
            2 -> if (d >= 2) listOf(ContainerKind.CABINET, ContainerKind.CRATE, ContainerKind.CABINET, ContainerKind.SAFE)
            else listOf(ContainerKind.CABINET, ContainerKind.CRATE, ContainerKind.CABINET)
            else -> {
                val out = ArrayList<ContainerKind>()
                out.add(ContainerKind.SAFE)
                out.add(ContainerKind.CABINET)
                if (d >= 2) out.add(ContainerKind.SAFE)
                if (d >= 3) out.add(ContainerKind.SAFE)
                out
            }
        }
        return base
    }

    /** 每个房间的敌人构成，随离入口的距离（档位）和层数变化。 */
    private fun enemyTypesFor(tier: Int): List<EnemyType> = when (tier) {
        0 -> if (d >= 2 && rng.chance(0.4)) listOf(EnemyType.WASP) else listOf(EnemyType.RAT)
        1 -> when (d) {
            1 -> if (rng.chance(0.5)) listOf(EnemyType.GHOUL) else listOf(EnemyType.RAT, EnemyType.RAT)
            2 -> rng.pick(
                listOf(
                    listOf(EnemyType.WASP, EnemyType.WASP),
                    listOf(EnemyType.GHOUL),
                    listOf(EnemyType.GHOUL, EnemyType.WASP)
                )
            )
            else -> rng.pick(
                listOf(
                    listOf(EnemyType.GHOUL, EnemyType.WASP),
                    listOf(EnemyType.WASP, EnemyType.WASP),
                    listOf(EnemyType.GHOUL, EnemyType.GHOUL)
                )
            )
        }
        2 -> {
            val extra = when {
                d >= 3 && rng.chance(0.4) -> listOf(EnemyType.GOLEM)
                rng.chance(0.5) -> listOf(EnemyType.GUARD)
                d >= 2 -> listOf(EnemyType.WASP)
                else -> emptyList()
            }
            listOf(EnemyType.GHOUL) + extra
        }
        else -> {
            val extra = when {
                d >= 3 && rng.chance(0.5) -> listOf(EnemyType.GOLEM)
                rng.chance(0.5) -> listOf(EnemyType.GHOUL)
                d >= 2 -> listOf(EnemyType.WASP)
                else -> emptyList()
            }
            listOf(EnemyType.GUARD) + extra
        }
    }

    // ---------------------------------------------------------------- 查询

    fun cell(x: Int, y: Int): Int = y * map.w + x

    fun enemyAt(x: Int, y: Int): Enemy? = enemies.firstOrNull { it.hp > 0 && it.x == x && it.y == y }

    fun enemyAtCell(idx: Int): Enemy? = enemyAt(idx % map.w, idx / map.w)

    fun containerAt(x: Int, y: Int): Container? = containers.firstOrNull { it.x == x && it.y == y }

    fun extractionAt(x: Int, y: Int): Extraction? = extractions.firstOrNull { it.x == x && it.y == y }

    fun isOnExtraction(): Boolean = extractionAt(player.x, player.y) != null

    fun isVisible(x: Int, y: Int): Boolean = map.inBounds(x, y) && visible[y * map.w + x]

    /** 玩家点击寻路的可走判定：只走已经探索过、且没有敌人站着的地板。 */
    fun walkableForPlayer(idx: Int): Boolean = explored[idx] && map.passable(idx) && enemyAtCell(idx) == null

    fun distancesFromPlayer(): IntArray {
        val n = map.w * map.h
        val dArr = IntArray(n) { -1 }
        val q = IntArray(n)
        var head = 0
        var tail = 0
        val s = cell(player.x, player.y)
        dArr[s] = 0
        q[tail++] = s
        while (head < tail) {
            val cur = q[head++]
            val cx = cur % map.w
            val cy = cur / map.w
            for (dir in DIRS) {
                val nx = cx + dir[0]
                val ny = cy + dir[1]
                if (!map.passable(nx, ny)) continue
                val nIdx = ny * map.w + nx
                if (dArr[nIdx] >= 0) continue
                dArr[nIdx] = dArr[cur] + 1
                q[tail++] = nIdx
            }
        }
        return dArr
    }

    // ---------------------------------------------------------------- 行动

    /** 返回 true 表示这个行动消耗了一回合。 */
    fun act(action: PlayerAction): Boolean {
        if (status != Status.RUNNING) return false
        val spent = when (action) {
            is PlayerAction.Step -> if (abs(action.dx) + abs(action.dy) == 1) doStep(action.dx, action.dy) else false
            PlayerAction.Wait -> true
            PlayerAction.Search -> doSearch()
            PlayerAction.Extract -> doExtract()
            is PlayerAction.UseItem -> doUse(action.cell)
            is PlayerAction.Equip -> doEquip(action.cell)
            is PlayerAction.Unequip -> {
                doUnequip(action.slot)
                false
            }
            is PlayerAction.DropItem -> {
                doDrop(action.cell)
                false
            }
        }
        if (spent) endTurn()
        return spent
    }

    private fun doStep(dx: Int, dy: Int): Boolean {
        val nx = player.x + dx
        val ny = player.y + dy
        val enemy = enemyAt(nx, ny)
        if (enemy != null) {
            cancelChannel()
            attack(player, enemy)
            return true
        }
        if (!map.passable(nx, ny)) {
            msg("那边过不去。")
            return false
        }
        cancelChannel()
        moveEntity(player, nx, ny)
        pickUpAt(nx, ny)
        return true
    }

    private fun cancelChannel() {
        if (player.channel > 0) {
            player.channel = 0
            msg("你中断了撤离。")
        }
    }

    private fun moveEntity(f: Fighter, nx: Int, ny: Int) {
        val ox = f.x
        val oy = f.y
        f.x = nx
        f.y = ny
        events.add(GameEvent.Moved(f.id, ox, oy, nx, ny))
    }

    private fun pickUpAt(x: Int, y: Int) {
        val here = ground.filter { it.x == x && it.y == y }
        for (g in here) {
            if (player.inventory.add(g.def)) {
                ground.remove(g)
                msg("拾取了${g.def.name}。")
            } else {
                msg("背包放不下${g.def.name}，它留在了地上。")
            }
        }
    }

    private fun doSearch(): Boolean {
        val c = containerAt(player.x, player.y)
        if (c == null) {
            msg("这里没有可以搜索的东西。")
            return false
        }
        if (c.searched) {
            msg("${c.kind.label}已经被搜空了。")
            return false
        }
        cancelChannel()
        c.progress++
        events.add(GameEvent.SearchProgress(c.id, c.progress, c.turnsNeeded))
        // 搜索会发出噪音，这是本作最核心的风险来源。
        emitNoise(player.x, player.y, 6)

        if (c.progress < c.turnsNeeded) {
            msg("翻找${c.kind.label}……（${c.progress}/${c.turnsNeeded}）")
            return true
        }

        c.searched = true
        searches++
        intel += 1
        val drops = Loot.roll(rng, c.kind, tierOf(distanceToStart(c.x, c.y)), d, raid)
        var placed = 0
        var dropped = 0
        for (def in drops) {
            if (player.inventory.add(def)) placed++ else {
                ground.add(GroundItem(player.x, player.y, def))
                dropped++
            }
        }
        events.add(GameEvent.Looted(drops.map { it.name }, placed, dropped))
        val text = "搜到了：" + drops.joinToString("、") { it.name }
        msg(if (dropped > 0) "$text（背包已满，$dropped 件掉在地上）" else text)
        return true
    }

    /** 撤离点的门槛。返回 null 表示可以撤离，否则是不能走的原因。 */
    fun extractionIssue(ex: Extraction): String? = when (ex.kind) {
        ExtractionKind.FREE -> null
        ExtractionKind.PAID ->
            if (wallet < ex.fee) "这个出口要收 ${ex.fee} G，你只有 $wallet G。" else null
        ExtractionKind.CONDITION -> {
            val has = player.inventory.items().any { it.id == ex.need } ||
                player.weapon?.id == ex.need || player.armorItem?.id == ex.need
            if (has) null else "这个出口需要${ex.need?.let { Items.byId[it]?.name ?: it }}。"
        }
        ExtractionKind.TIMED ->
            if (turn % 40 < 15) null else "这个出口每 40 回合开放 15 回合，现在关闭。"
        ExtractionKind.ENDING -> null
    }

    private fun doExtract(): Boolean {
        val ex = extractionAt(player.x, player.y)
        if (ex == null) {
            msg("这里不是撤离点。")
            return false
        }
        val issue = extractionIssue(ex)
        if (issue != null) {
            msg(issue)
            return false
        }
        if (player.channel <= 0) {
            player.channel = CHANNEL_TURNS
            msg("开始撤离：原地坚持 $CHANNEL_TURNS 个回合，移动会中断。")
        }
        return true
    }

    private fun doUse(cellIdx: Int): Boolean {
        val anchor = player.inventory.anchorOf(cellIdx) ?: return false
        val def = player.inventory.itemAt(anchor) ?: return false
        when (def.kind) {
            ItemKind.LOOT, ItemKind.EQUIP -> {
                msg("${def.name}不能直接使用。")
                return false
            }
            ItemKind.RATION -> {
                player.inventory.remove(anchor)
                player.satiety = min(100, player.satiety + def.satiety)
                if (def.heal > 0) player.hp = min(player.maxHp, player.hp + def.heal)
                msg("你吃了${def.name}。")
            }
            ItemKind.MED -> {
                val canHeal = def.heal > 0 && player.hp < player.maxHp
                val canCure = def.cureBleed && player.bleedTurns > 0
                if (!canHeal && !canCure) {
                    msg("现在用不上${def.name}。")
                    return false
                }
                player.inventory.remove(anchor)
                if (def.heal > 0) player.hp = min(player.maxHp, player.hp + def.heal)
                if (def.cureBleed) player.bleedTurns = 0
                msg("使用了${def.name}。")
            }
        }
        return true
    }

    /** 装备：消耗一回合。原来装着的装备会放回背包，背包没空位则换不了。 */
    private fun doEquip(cellIdx: Int): Boolean {
        val anchor = player.inventory.anchorOf(cellIdx) ?: return false
        val def = player.inventory.itemAt(anchor) ?: return false
        val slot = def.slot
        if (def.kind != ItemKind.EQUIP || slot == null) {
            msg("${def.name}不是能装备的东西。")
            return false
        }
        cancelChannel()
        val old = player.equipmentOf(slot)
        player.inventory.remove(anchor)
        if (old != null && !player.inventory.add(old)) {
            player.inventory.add(def)
            msg("背包没有空位放回原来的装备。")
            return false
        }
        player.setEquipment(slot, def)
        msg("装备了${def.name}（${def.statLine}）。")
        return true
    }

    private fun doUnequip(slot: EquipSlot) {
        val def = player.equipmentOf(slot) ?: run {
            msg("这个部位没有装备。")
            return
        }
        cancelChannel()
        if (!player.inventory.add(def)) {
            msg("背包放不下${def.name}。")
            return
        }
        player.setEquipment(slot, null)
        msg("卸下了${def.name}。")
    }

    private fun doDrop(cellIdx: Int) {
        val anchor = player.inventory.anchorOf(cellIdx) ?: return
        val def = player.inventory.remove(anchor) ?: return
        ground.add(GroundItem(player.x, player.y, def))
        msg("丢掉了${def.name}。")
    }

    // ---------------------------------------------------------------- 回合结算

    private fun endTurn() {
        turn++

        if (player.channel > 0) {
            player.channel--
            if (player.channel <= 0) {
                if (isOnExtraction()) {
                    finishExtract()
                    return
                }
                player.channel = 0
            } else {
                events.add(GameEvent.ExtractProgress(player.channel))
            }
            emitNoise(player.x, player.y, 8)
        }

        // 饱食度是地牢里的时钟；训练"耐饿"可以放慢它
        drainAcc += 2.0 * (1 - 0.15 * train[Training.HUNGER])
        val drain = drainAcc.toInt()
        drainAcc -= drain
        player.satiety = max(0, player.satiety - drain)
        if (player.satiety <= 20) autoEat()
        if (player.satiety <= 0) {
            if (turn % 5 == 0 && player.hunger < 3) {
                player.hunger++
                msg(if (player.hunger < 3) "你饿得发慌（饥饿 ${player.hunger} 级，攻击下降）。" else "你快饿晕了（饥饿 3 级，开始掉血）！")
            }
            if (player.hunger >= 3) {
                player.hp -= 1
                if (player.hp <= 0) {
                    player.hp = 0
                    die("饿死在地牢里")
                    return
                }
            }
        }

        if (player.bleedTurns > 0) {
            player.bleedTurns--
            player.hp -= 2
            if (player.hp <= 0) {
                player.hp = 0
                die("流血过多而死")
                return
            }
        }

        if (turn >= turnBudget) {
            if (collapseWarn == 0) msg("地牢开始坍塌！落石不断，尽快撤离。")
            collapseWarn++
            player.hp -= 3
            if (player.hp <= 0) {
                player.hp = 0
                die("被落石砸死")
                return
            }
            if (collapseWarn > 10) {
                die("没能及时撤离，被埋在了坍塌里")
                return
            }
        }

        val order = enemies.sortedWith(compareByDescending<Enemy> { it.spd }.thenBy { it.id })
        for (e in order) {
            if (status != Status.RUNNING) break
            if (e.hp > 0) enemyTurn(e)
        }
        enemies.removeAll { it.hp <= 0 }

        computeFov()
        markExploredRooms()
    }

    private fun autoEat() {
        val r = player.inventory.entries()
            .filter { it.def.kind == ItemKind.RATION }
            .minByOrNull { it.def.value } ?: return
        player.inventory.remove(r.cell)
        player.satiety = min(100, player.satiety + r.def.satiety)
        if (r.def.heal > 0) player.hp = min(player.maxHp, player.hp + r.def.heal)
        msg("你吃掉了${r.def.name}（饱食度 +${r.def.satiety}）。")
    }

    private fun finishExtract() {
        val ex = extractionAt(player.x, player.y)
        if (ex?.kind == ExtractionKind.PAID && wallet >= ex.fee) {
            wallet -= ex.fee
            goldSpent += ex.fee
        }
        player.channel = 0
        status = Status.EXTRACTED
        extractedItems = player.carried()
        endReason = "撤离成功"
        msg("你带着战利品回到了地面。")
    }

    private fun die(reason: String) {
        player.channel = 0
        status = Status.DEAD
        endReason = reason
        // 死亡惩罚：身上所有物品全部掉落，包括已装备的
        lostItems = player.carried()
        for (e in player.inventory.entries()) player.inventory.remove(e.cell)
        player.weapon = null
        player.armorItem = null
        msg(reason + "。身上的东西全丢在了下面。")
    }

    // ---------------------------------------------------------------- 战斗

    private fun nameOf(f: Fighter): String = if (f === player) "你" else (f as Enemy).type.label

    private fun attack(attacker: Fighter, defender: Fighter) {
        val aName = nameOf(attacker)
        val dName = nameOf(defender)

        if (!rng.chance(HIT_CHANCE)) {
            events.add(GameEvent.Attack(attacker.id, defender.id, false, 0, false, false))
            if (attacker === player) msg("你挥空了。")
            return
        }

        val atk = if (attacker === player) player.effectiveAtk() else attacker.atk
        // 甲弹对抗：武器的破甲每点抵消 5 点护甲
        val effArmor = max(0, defender.armor - (if (attacker === player) player.pen * 5 else 0))
        var dmg = (atk * (1.0 - effArmor / (effArmor + ARMOR_K))).roundToInt()
        dmg = max(1, dmg + rng.range(-1, 1))
        val crit = rng.chance(CRIT_CHANCE)
        if (crit) dmg = (dmg * 1.5).roundToInt()

        defender.hp -= dmg

        if (defender === player && player.bleedTurns <= 0 && dmg >= 3 && rng.chance(0.2)) {
            player.bleedTurns = 5
            msg("你开始流血了（每回合 -2，需要绷带）。")
        }

        val killed = defender.hp <= 0
        events.add(GameEvent.Attack(attacker.id, defender.id, true, dmg, crit, killed))

        when {
            attacker === player && killed -> msg("你击杀了${dName}。")
            attacker === player -> msg(if (crit) "暴击！你对${dName}造成 $dmg 点伤害。" else "你对${dName}造成 $dmg 点伤害。")
            killed -> {}
            else -> msg("${dName}对你造成 $dmg 点伤害。")
        }

        if (!killed) return
        if (defender === player) {
            player.hp = 0
            die("被${aName}杀死")
        } else {
            killEnemy(defender as Enemy)
        }
    }

    private fun killEnemy(e: Enemy) {
        kills++
        intel += 2
        if (rng.chance(e.type.dropChance)) {
            val drop = Loot.enemyDrop(rng, e.type, d)
            ground.add(GroundItem(e.x, e.y, drop))
            msg("${e.type.label}掉落了${drop.name}。")
        }
    }

    // ---------------------------------------------------------------- 敌人

    private fun emitNoise(x: Int, y: Int, radius: Int) {
        for (e in enemies) {
            if (e.hp <= 0) continue
            if (max(abs(e.x - x), abs(e.y - y)) <= radius) {
                e.alert = max(e.alert, 8)
                e.tx = x
                e.ty = y
            }
        }
    }

    private fun enemyTurn(e: Enemy) {
        val dist = max(abs(e.x - player.x), abs(e.y - player.y))
        val sees = dist <= e.type.sight && Fov.hasLine(map, e.x, e.y, player.x, player.y)
        if (sees) {
            e.alert = 10
            e.tx = player.x
            e.ty = player.y
        }
        if (e.alert > 0) {
            e.alert--
            if (abs(e.x - player.x) + abs(e.y - player.y) == 1) {
                attack(e, player)
                return
            }
            stepToward(e)
        } else if (rng.chance(0.3)) {
            randomStep(e)
        }
    }

    private fun stepToward(e: Enemy) {
        val from = cell(e.x, e.y)
        val to = cell(e.tx, e.ty)
        if (from == to) return
        val playerCell = cell(player.x, player.y)
        val path = Pathfinding.findPath(map.w, map.h, from, to, 900) { idx ->
            (idx == playerCell || enemyAtCell(idx) == null) && map.passable(idx)
        }
        if (path.isEmpty()) return
        val n = path[0]
        moveEntity(e, n % map.w, n / map.w)
    }

    private fun randomStep(e: Enemy) {
        val order = DIRS.indices.toMutableList()
        rng.shuffle(order)
        for (i in order) {
            val dir = DIRS[i]
            val nx = e.x + dir[0]
            val ny = e.y + dir[1]
            if (!map.passable(nx, ny)) continue
            if (enemyAt(nx, ny) != null) continue
            if (nx == player.x && ny == player.y) continue
            moveEntity(e, nx, ny)
            return
        }
    }

    // ---------------------------------------------------------------- 视野与辅助

    private fun computeFov() {
        Fov.compute(map, player.x, player.y, FOV_RADIUS, visible)
        for (i in visible.indices) if (visible[i]) explored[i] = true
    }

    private fun markExploredRooms() {
        for (ri in rooms.indices) {
            if (exploredRooms[ri]) continue
            val r = rooms[ri]
            var any = false
            loop@ for (y in r.y until r.y + r.h) {
                for (x in r.x until r.x + r.w) {
                    if (explored[y * map.w + x]) {
                        any = true
                        break@loop
                    }
                }
            }
            if (any) {
                exploredRooms[ri] = true
                if (ri != 0) {
                    intel += 1
                    msg("发现新的房间（情报 +1）。")
                }
            }
        }
    }

    private fun tierOf(dist: Int): Int = when {
        dist <= 8 -> 0
        dist <= 16 -> 1
        dist <= 24 -> 2
        else -> 3
    }

    private fun distanceToStart(x: Int, y: Int): Int {
        var s = startDist
        if (s == null) {
            s = distancesFromPlayer()
            startDist = s
        }
        return s[y * map.w + x]
    }

    private fun freeCellIn(r: Room, occ: MutableSet<Int>): Int? {
        for (i in 0 until 40) {
            val x = rng.range(r.x + 1, r.x + r.w - 2)
            val y = rng.range(r.y + 1, r.y + r.h - 2)
            if (!map.passable(x, y)) continue
            val c = cell(x, y)
            if (c in occ) continue
            return c
        }
        return null
    }

    private fun msg(text: String) {
        events.add(GameEvent.Message(text))
    }

    /** 恢复时重建"房间是否已发现"，避免重复发情报。 */
    private fun rebuildExploredRooms() {
        for (ri in rooms.indices) {
            val r = rooms[ri]
            loop@ for (y in r.y until r.y + r.h) {
                for (x in r.x until r.x + r.w) {
                    if (explored[y * map.w + x]) {
                        exploredRooms[ri] = true
                        break@loop
                    }
                }
            }
        }
    }

    /**
     * 一局的完整快照。地图由种子和层数重建，其余状态逐项写入。
     * 快照只能前进：读档后从这一步继续，不能回滚。
     */
    fun toText(): String {
        val sb = StringBuilder()
        sb.append("SRDRUN1\n")
        sb.append("SEED $seed\n")
        sb.append("DEPTH $depth\n")
        sb.append("RNG ${rng.state}\n")
        sb.append("TURN $turn\n")
        sb.append("STATUS ${status.name}\n")
        sb.append("INTEL $intel\n")
        sb.append("KILLS $kills\nSEARCHES $searches\n")
        sb.append("END ${endReason.replace(' ', '_')}\n")
        sb.append("WALLET $wallet\nSPENT $goldSpent\n")
        sb.append("WARN $collapseWarn\nNEXTID $nextEntityId\nDRAIN $drainAcc\n")
        sb.append("RAID ${raid.name}\nPAID $ticketPaid\n")
        val p = player
        sb.append("PLAYER ${p.x} ${p.y} ${p.hp} ${p.satiety} ${p.hunger} ${p.bleedTurns} ${p.channel}\n")
        sb.append("TRAIN ${train.joinToString(" ")}\n")
        sb.append("GEAR ${p.weapon?.id ?: "-"} ${p.armorItem?.id ?: "-"}\n")
        for (e in p.inventory.entries()) sb.append("INV ${e.cell} ${e.def.id}\n")
        for (e in enemies) sb.append("ENE ${e.type.id} ${e.id} ${e.x} ${e.y} ${e.hp} ${e.alert} ${e.tx} ${e.ty}\n")
        for (c in containers) {
            sb.append("CON ${c.id} ${c.kind.name} ${c.x} ${c.y} ${c.progress} ${if (c.searched) 1 else 0} ${c.turnsNeeded}\n")
        }
        for (x in extractions) {
            sb.append("EXT ${x.id} ${x.x} ${x.y} ${x.kind.name} ${x.fee} ${x.need ?: "-"}\n")
        }
        for (g in ground) sb.append("GRD ${g.x} ${g.y} ${g.def.id}\n")
        sb.append(buildString {
            append("EXPLORED ")
            for (b in explored) append(if (b) '1' else '0')
            append('\n')
        })
        sb.append("LOST ${lostItems.joinToString(" ") { it.id }}\n")
        sb.append("TAKEN ${extractedItems.joinToString(" ") { it.id }}\n")
        return sb.toString()
    }
}
