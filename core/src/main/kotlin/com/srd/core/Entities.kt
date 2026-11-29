package com.srd.core

interface Fighter {
    val id: Int
    var x: Int
    var y: Int
    var hp: Int
    val maxHp: Int
    val atk: Int
    val armor: Int
    val spd: Int
}

class Player(startX: Int, startY: Int, training: IntArray) : Fighter {
    override val id = 0
    override var x = startX
    override var y = startY

    private val baseHp = 60 + 8 * training[Training.HP]
    override var hp = baseHp
    override val maxHp = baseHp
    private val baseAtk = 8 + training[Training.ATK]
    private val baseArmor = 2 + training[Training.ARMOR]
    override val atk: Int get() = baseAtk + (weapon?.atk ?: 0)
    override val armor: Int get() = baseArmor + (armorItem?.armor ?: 0)
    override val spd = 10

    /** 武器破甲：抵消敌人护甲，每点抵消 5 点。 */
    val pen: Int get() = weapon?.pen ?: 0

    var weapon: ItemDef? = null
    var armorItem: ItemDef? = null

    var satiety = 100
    var hunger = 0
    var bleedTurns = 0

    /** 撤离吟唱剩余回合，0 表示没有在撤离。 */
    var channel = 0

    val inventory = Inventory(6, 4)

    /** 饥饿会削弱攻击。 */
    fun effectiveAtk(): Int = (atk * (1 - 0.1 * hunger)).toInt().coerceAtLeast(1)

    /** 身上带着的全部东西：背包加已装备的。死亡时全部掉落。 */
    fun carried(): List<ItemDef> {
        val out = ArrayList<ItemDef>()
        out.addAll(inventory.items())
        weapon?.let { out.add(it) }
        armorItem?.let { out.add(it) }
        return out
    }

    fun equipmentOf(slot: EquipSlot): ItemDef? = when (slot) {
        EquipSlot.WEAPON -> weapon
        EquipSlot.ARMOR -> armorItem
    }

    fun setEquipment(slot: EquipSlot, def: ItemDef?) {
        when (slot) {
            EquipSlot.WEAPON -> weapon = def
            EquipSlot.ARMOR -> armorItem = def
        }
    }
}

enum class EnemyType(
    val id: String,
    val label: String,
    val hp: Int,
    val atk: Int,
    val armor: Int,
    val spd: Int,
    val sight: Int,
    val dropChance: Double,
    /** 这种敌人最早出现的地牢层数。 */
    val minDepth: Int = 1
) {
    RAT("rat", "地窖鼠", 8, 3, 0, 12, 5, 0.5),
    GHOUL("ghoul", "游荡饿鬼", 20, 6, 2, 8, 6, 0.7),
    GUARD("guard", "地窖看守", 30, 7, 6, 9, 7, 1.0),
    WASP("wasp", "灰烬飞虫", 10, 7, 0, 14, 8, 0.4, minDepth = 2),
    GOLEM("golem", "岩壳傀儡", 40, 9, 12, 5, 6, 1.0, minDepth = 3)
}

/**
 * 敌人。层数越深越强：生命每层 +30%，攻击和护甲每层 +2。
 * 护甲的增长是逼玩家升级破甲武器的硬门槛。
 */
class Enemy(val type: EnemyType, override val id: Int, x: Int, y: Int, depth: Int) : Fighter {
    override var x = x
    override var y = y
    private val d = (depth - 1).coerceAtLeast(0)
    override var hp = kotlin.math.ceil(type.hp * (1 + 0.3 * d)).toInt()
    override val maxHp = hp
    override val atk = type.atk + 2 * d
    override val armor = type.armor + 2 * d
    override val spd = type.spd

    /** 还剩多少回合保持警觉（朝最后听到的位置追）。 */
    var alert = 0
    var tx = x
    var ty = y
}

class Container(val id: Int, val kind: ContainerKind, val x: Int, val y: Int) {
    var progress = 0
    var searched = false

    /** 实际搜索耗时（训练可以缩短，但不低于 1）。 */
    var turnsNeeded = kind.turns
}

/** 撤离点类型：免费 / 收费 / 条件 / 限时 / 结局。 */
enum class ExtractionKind(val label: String) {
    FREE("免费出口"),
    PAID("收费出口"),
    CONDITION("条件出口"),
    TIMED("限时出口"),
    ENDING("结局出口")
}

class Extraction(
    val id: Int,
    val x: Int,
    val y: Int,
    val kind: ExtractionKind = ExtractionKind.FREE,
    val fee: Int = 0,
    val need: String? = null
)

class GroundItem(val x: Int, val y: Int, val def: ItemDef)

sealed class GameEvent {
    data class Message(val text: String) : GameEvent()
    data class Moved(
        val id: Int, val fromX: Int, val fromY: Int, val toX: Int, val toY: Int
    ) : GameEvent()

    data class Attack(
        val attackerId: Int,
        val targetId: Int,
        val hit: Boolean,
        val damage: Int,
        val crit: Boolean,
        val killed: Boolean
    ) : GameEvent()

    data class SearchProgress(val containerId: Int, val progress: Int, val needed: Int) : GameEvent()
    data class Looted(val names: List<String>, val placed: Int, val dropped: Int) : GameEvent()
    data class ExtractProgress(val left: Int) : GameEvent()
}

/** 训练项目：用情报换永久属性。情报死亡也不丢，所以这是"输了也不白输"的成长线。 */
object Training {
    const val HP = 0
    const val ATK = 1
    const val ARMOR = 2
    const val LOOT = 3
    const val HUNGER = 4
    const val COUNT = 5

    val NAMES = arrayOf("体质", "力量", "坚韧", "熟练", "耐饿")
    val EFFECTS = arrayOf(
        "生命上限 +8 / 级",
        "攻击 +1 / 级",
        "护甲 +1 / 级",
        "搜索耗时 -1 回合 / 级（最低 1）",
        "饱食度消耗 -15% / 级"
    )
    val MAX = intArrayOf(3, 3, 3, 2, 3)
    val COSTS = arrayOf(
        intArrayOf(5, 12, 30),
        intArrayOf(5, 12, 30),
        intArrayOf(5, 12, 30),
        intArrayOf(6, 15),
        intArrayOf(4, 10, 24)
    )

    /** 当前升到下一级要花的情报；已满级返回 -1。 */
    fun nextCost(index: Int, level: Int): Int =
        if (level >= MAX[index]) -1 else COSTS[index][level]
}
