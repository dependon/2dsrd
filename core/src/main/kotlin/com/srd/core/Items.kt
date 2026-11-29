package com.srd.core

import kotlin.math.roundToInt

enum class ItemKind { LOOT, RATION, MED, EQUIP }

enum class EquipSlot { WEAPON, ARMOR }

enum class Rarity { COMMON, UNCOMMON, RARE, EPIC, LEGENDARY }

data class ItemDef(
    val id: String,
    val name: String,
    val w: Int,
    val h: Int,
    val value: Int,
    val kind: ItemKind,
    val rarity: Rarity,
    /** 吃了以后回复的饱食度。 */
    val satiety: Int = 0,
    val heal: Int = 0,
    val cureBleed: Boolean = false,
    // 装备属性
    val atk: Int = 0,
    val armor: Int = 0,
    val pen: Int = 0,
    val slot: EquipSlot? = null,
    val desc: String = ""
) {
    /** 装备效果的简短描述，例如"攻击 +4 · 破甲 1"。 */
    val statLine: String
        get() {
            val parts = ArrayList<String>()
            if (atk > 0) parts.add("攻击 +$atk")
            if (armor > 0) parts.add("护甲 +$armor")
            if (pen > 0) parts.add("破甲 $pen")
            return parts.joinToString(" · ")
        }
}

/** 物品目录。首版先写在代码里，之后会迁到 data/ 下的表格。 */
object Items {
    private val list = listOf(
        // 材料
        ItemDef("scrap", "废铁", 1, 1, 15, ItemKind.LOOT, Rarity.COMMON, desc = "不值钱，但铁匠肯收。"),
        ItemDef("herb", "草药", 1, 1, 20, ItemKind.LOOT, Rarity.COMMON, desc = "带着土腥味的草根。"),
        ItemDef("iron", "铁矿石", 1, 1, 35, ItemKind.LOOT, Rarity.UNCOMMON, desc = "沉甸甸的一块，能打成兵器。"),
        ItemDef("hide", "兽皮", 1, 1, 30, ItemKind.LOOT, Rarity.COMMON, desc = "从地窖鼠和飞虫身上剥下来的。"),
        ItemDef("refined", "精铁矿", 1, 1, 120, ItemKind.LOOT, Rarity.RARE, desc = "只有更深的地层才挖得到。"),
        ItemDef("gear", "古代齿轮", 1, 1, 200, ItemKind.LOOT, Rarity.RARE, desc = "旧王朝的遗物，还在缓慢转动。"),
        ItemDef("lantern", "旧提灯", 1, 2, 120, ItemKind.LOOT, Rarity.RARE, desc = "玻璃罩还完好，能卖个好价。"),
        ItemDef("silvercup", "银烛台", 2, 2, 350, ItemKind.LOOT, Rarity.EPIC, desc = "很占地方，也很值钱。"),
        ItemDef("lampcore", "灯核", 1, 1, 900, ItemKind.LOOT, Rarity.LEGENDARY, desc = "还在发烫。铁匠说它能熔进钢里。"),

        // 消耗品
        ItemDef("bread", "硬面包", 1, 1, 25, ItemKind.RATION, Rarity.COMMON, satiety = 40, desc = "能啃动的话，管 20 回合。"),
        ItemDef("meat", "熏肉干", 1, 1, 45, ItemKind.RATION, Rarity.UNCOMMON, satiety = 40, heal = 10, desc = "管 20 回合，回复 10 点生命。"),
        ItemDef("ration", "行军口粮", 1, 1, 80, ItemKind.RATION, Rarity.RARE, satiety = 60, heal = 15, desc = "管 30 回合，回复 15 点生命。"),
        ItemDef("bandage", "绷带", 1, 1, 30, ItemKind.MED, Rarity.COMMON, cureBleed = true, desc = "止住流血。"),
        ItemDef("potion", "治疗药水", 1, 1, 80, ItemKind.MED, Rarity.UNCOMMON, heal = 25, desc = "回复 25 点生命。"),

        // 装备：带在身上下地牢，死了照样掉
        ItemDef("ironsword", "铁剑", 1, 3, 150, ItemKind.EQUIP, Rarity.RARE, atk = 4, pen = 1, slot = EquipSlot.WEAPON, desc = "行会铁匠打的制式武器。"),
        ItemDef("leather", "皮甲", 2, 2, 160, ItemKind.EQUIP, Rarity.RARE, armor = 4, slot = EquipSlot.ARMOR, desc = "兽皮缝的，轻便。"),
        ItemDef("steelaxe", "精钢战斧", 2, 3, 420, ItemKind.EQUIP, Rarity.EPIC, atk = 8, pen = 2, slot = EquipSlot.WEAPON, desc = "斧刃能咬穿看守的头盔。"),
        ItemDef("chainmail", "锁环甲", 2, 2, 450, ItemKind.EQUIP, Rarity.EPIC, armor = 7, slot = EquipSlot.ARMOR, desc = "一环扣一环，刀剑难入。"),
        ItemDef("plate", "王朝板甲", 2, 3, 900, ItemKind.EQUIP, Rarity.LEGENDARY, armor = 11, slot = EquipSlot.ARMOR, desc = "旧王朝狱卒的甲，几乎没有破损。"),
        ItemDef("coreblade", "灯核之刃", 1, 3, 1500, ItemKind.EQUIP, Rarity.LEGENDARY, atk = 12, pen = 3, slot = EquipSlot.WEAPON, desc = "刃口泛着微光，什么都挡不住它。")
    )

    val byId: Map<String, ItemDef> = list.associateBy { it.id }

    fun get(id: String): ItemDef = byId.getValue(id)
}

enum class ContainerKind(val turns: Int, val label: String) {
    CRATE(1, "木箱"),
    CABINET(2, "旧柜子"),
    SAFE(3, "保险柜")
}

/** 随机战利品表。位置、内容全部随每局种子变化。 */
object Loot {
    private class Entry(val id: String, val weight: Int, val minDepth: Int = 1)

    private val crate = listOf(
        Entry("scrap", 30), Entry("herb", 20), Entry("bread", 18), Entry("iron", 10),
        Entry("bandage", 10), Entry("meat", 6), Entry("potion", 4), Entry("lantern", 2),
        Entry("hide", 16)
    )
    private val cabinet = listOf(
        Entry("iron", 25), Entry("bandage", 18), Entry("potion", 14), Entry("meat", 12),
        Entry("ration", 8), Entry("lantern", 10), Entry("silvercup", 5), Entry("bread", 8),
        Entry("refined", 8, 2)
    )
    private val safe = listOf(
        Entry("lantern", 30), Entry("silvercup", 28), Entry("potion", 12),
        Entry("ration", 10), Entry("lampcore", 8), Entry("meat", 12),
        Entry("refined", 12, 2), Entry("gear", 8, 3)
    )
    private val ratDrop = listOf(Entry("scrap", 35), Entry("herb", 25), Entry("bread", 15), Entry("hide", 40))
    private val ghoulDrop = listOf(Entry("iron", 40), Entry("bandage", 25), Entry("meat", 20), Entry("lantern", 15), Entry("hide", 20))
    private val guardDrop = listOf(
        Entry("potion", 30), Entry("ration", 22), Entry("lantern", 22), Entry("silvercup", 14),
        Entry("ironsword", 6, 2), Entry("leather", 6, 2)
    )
    private val golemDrop = listOf(Entry("iron", 35), Entry("refined", 40), Entry("gear", 15), Entry("silvercup", 10))
    private val waspDrop = listOf(Entry("herb", 35), Entry("meat", 30), Entry("hide", 35))

    private fun pick(rng: Rng, table: List<Entry>, depth: Int): ItemDef {
        val usable = table.filter { it.minDepth <= depth }
        val total = usable.sumOf { it.weight }
        var roll = rng.int(total)
        for (e in usable) {
            roll -= e.weight
            if (roll < 0) return Items.get(e.id)
        }
        return Items.get(usable.last().id)
    }

    /** 下潜档位对稀有度权重的影响：普通压低稀有物，绝密抬高稀有物。 */
    private fun rarityFactor(rarity: Rarity, raid: RaidTier): Double = when (raid) {
        RaidTier.NORMAL -> when (rarity) {
            Rarity.COMMON -> 1.4
            Rarity.UNCOMMON -> 1.0
            Rarity.RARE -> 0.6
            Rarity.EPIC -> 0.35
            Rarity.LEGENDARY -> 0.2
        }
        RaidTier.SECRET -> 1.0
        RaidTier.TOP_SECRET -> when (rarity) {
            Rarity.COMMON -> 0.7
            Rarity.UNCOMMON -> 1.0
            Rarity.RARE -> 1.5
            Rarity.EPIC -> 2.0
            Rarity.LEGENDARY -> 2.5
        }
    }

    fun roll(rng: Rng, kind: ContainerKind, tier: Int, depth: Int, raid: RaidTier = RaidTier.SECRET): List<ItemDef> {
        val table = when (kind) {
            ContainerKind.CRATE -> crate
            ContainerKind.CABINET -> cabinet
            ContainerKind.SAFE -> safe
        }
        var count = when (kind) {
            ContainerKind.CRATE -> 1 + (if (rng.chance(0.5)) 1 else 0)
            ContainerKind.CABINET -> 1 + (if (rng.chance(0.6)) 1 else 0)
            ContainerKind.SAFE -> 2 + rng.int(2)
        }
        if (tier >= 2 && rng.chance(0.4)) count++
        if (depth > 1 && rng.chance(0.12 * (depth - 1))) count++
        count = (count + raid.lootShift).coerceAtLeast(1)

        val weights = table.map { e ->
            val def = Items.get(e.id)
            (e.weight * rarityFactor(def.rarity, raid)).roundToInt().coerceAtLeast(1)
        }
        val usable = table.indices.filter { table[it].minDepth <= depth }
        val total = usable.sumOf { weights[it] }
        val out = ArrayList<ItemDef>(count)
        repeat(count) {
            var roll = rng.int(total)
            var chosen = usable.last()
            for (i in usable) {
                roll -= weights[i]
                if (roll < 0) { chosen = i; break }
            }
            out.add(Items.get(table[chosen].id))
        }
        return out
    }

    fun enemyDrop(rng: Rng, type: EnemyType, depth: Int): ItemDef = when (type) {
        EnemyType.RAT -> pick(rng, ratDrop, depth)
        EnemyType.GHOUL -> pick(rng, ghoulDrop, depth)
        EnemyType.GUARD -> pick(rng, guardDrop, depth)
        EnemyType.GOLEM -> pick(rng, golemDrop, depth)
        EnemyType.WASP -> pick(rng, waspDrop, depth)
    }
}

/** 合成配方：仓库里的材料 → 装备或补给。 */
data class Recipe(val id: String, val product: String, val materials: List<Pair<String, Int>>) {
    fun productDef(): ItemDef = Items.get(product)
}

object Recipes {
    val ALL = listOf(
        Recipe("bandage", "bandage", listOf("herb" to 2)),
        Recipe("potion", "potion", listOf("herb" to 3)),
        Recipe("ration", "ration", listOf("meat" to 2, "herb" to 1)),
        Recipe("ironsword", "ironsword", listOf("iron" to 3, "scrap" to 2)),
        Recipe("leather", "leather", listOf("hide" to 3, "scrap" to 2)),
        Recipe("steelaxe", "steelaxe", listOf("iron" to 4, "refined" to 1)),
        Recipe("chainmail", "chainmail", listOf("iron" to 4, "refined" to 2)),
        Recipe("plate", "plate", listOf("refined" to 3, "gear" to 2)),
        Recipe("coreblade", "coreblade", listOf("lampcore" to 1, "refined" to 3))
    )
}

/** 俄罗斯方块式的网格背包。物品占据不同形状的格子。 */
class Inventory(val w: Int, val h: Int) {

    data class Entry(val cell: Int, val def: ItemDef)

    private class Placed(val def: ItemDef, val ax: Int, val ay: Int)

    private val grid = arrayOfNulls<Placed>(w * h)

    val capacity: Int get() = w * h

    val usedCells: Int get() = grid.count { it != null }

    val totalValue: Int get() = entries().sumOf { it.def.value }

    fun canPlace(def: ItemDef, x: Int, y: Int): Boolean {
        if (x < 0 || y < 0 || x + def.w > w || y + def.h > h) return false
        for (yy in y until y + def.h) for (xx in x until x + def.w) {
            if (grid[yy * w + xx] != null) return false
        }
        return true
    }

    /** 找第一个能放下的位置，自动放入。放不下返回 false。 */
    fun add(def: ItemDef): Boolean {
        for (y in 0 until h) for (x in 0 until w) {
            if (canPlace(def, x, y)) {
                place(def, x, y)
                return true
            }
        }
        return false
    }

    private fun place(def: ItemDef, x: Int, y: Int) {
        val p = Placed(def, x, y)
        for (yy in y until y + def.h) for (xx in x until x + def.w) grid[yy * w + xx] = p
    }

    /** 放到指定的锚点位置（读档用）。放不下返回 false。 */
    fun addAt(def: ItemDef, x: Int, y: Int): Boolean {
        if (!canPlace(def, x, y)) return false
        place(def, x, y)
        return true
    }

    /** 某一格所属物品的锚点格（左上角）。 */
    fun anchorOf(cell: Int): Int? {
        if (cell !in grid.indices) return null
        val p = grid[cell] ?: return null
        return p.ay * w + p.ax
    }

    fun itemAt(cell: Int): ItemDef? = if (cell in grid.indices) grid[cell]?.def else null

    fun remove(cell: Int): ItemDef? {
        if (cell !in grid.indices) return null
        val p = grid[cell] ?: return null
        for (yy in p.ay until p.ay + p.def.h) for (xx in p.ax until p.ax + p.def.w) {
            if (grid[yy * w + xx] === p) grid[yy * w + xx] = null
        }
        return p.def
    }

    /** 每件物品一条记录，cell 是它的锚点格。 */
    fun entries(): List<Entry> {
        val out = ArrayList<Entry>()
        for (i in grid.indices) {
            val p = grid[i] ?: continue
            if (p.ay * w + p.ax == i) out.add(Entry(i, p.def))
        }
        return out
    }

    fun items(): List<ItemDef> = entries().map { it.def }

    fun count(id: String): Int = entries().count { it.def.id == id }

    /** 拿走 n 件指定物品，返回实际拿走的数量。 */
    fun removeById(id: String, n: Int): Int {
        var removed = 0
        for (e in entries()) {
            if (removed >= n) break
            if (e.def.id == id && remove(e.cell) != null) removed++
        }
        return removed
    }
}
