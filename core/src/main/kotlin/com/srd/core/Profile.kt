package com.srd.core

import kotlin.math.min

/**
 * 跨局存档：仓库、金币、情报、训练、已解锁的地牢层数、统计。
 * 撤离带出的东西进仓库，死亡则什么都带不回来（情报除外）。可以保存成一段文本，随时读回来。
 */
class Profile {

    var gold = 0
    var intel = 0
    var runs = 0
    var extracts = 0
    var deaths = 0

    /** 成功撤离过的最深层数。 */
    var bestDepth = 0

    /** 连续死亡次数，达到 3 时下一局发放行会补助。 */
    var lossStreak = 0

    /** 连败补助：3 份干粮。取出后计数清零。 */
    fun takeStreakBonus(): List<ItemDef> {
        if (lossStreak < 3) return emptyList()
        lossStreak = 0
        return listOf("bread", "bread", "bread").map { Items.get(it) }
    }

    /** 各项训练的等级，下标见 Training。 */
    val train = IntArray(Training.COUNT)

    val stash = Inventory(STASH_W, STASH_H)

    /** 目前能进入的最深一层：在 N 层撤离成功后才解锁 N+1 层。 */
    val unlockedDepth: Int get() = min(Game.DEPTH_MAX, bestDepth + 1)

    data class Settlement(val stored: Int, val sold: Int, val goldGained: Int)

    /** 该层的基础门票（机密档价格）。 */
    fun ticketPrice(depth: Int): Int = TICKET_PRICE shl (depth - 1)

    /** 按档位计算门票：普通免费，机密是基础价，绝密是三倍。 */
    fun ticketPrice(depth: Int, raid: RaidTier): Int =
        ticketPrice(depth) * raid.priceFactor

    /** 一局结束后的结算。撤离成功 → 身上的东西进仓库；死亡 → 一无所获。 */
    fun settle(game: Game): Settlement {
        intel += game.intel
        var stored = 0
        var sold = 0
        var goldGained = 0
        if (game.status == Status.EXTRACTED) {
            extracts++
            lossStreak = 0
            if (game.depth > bestDepth) bestDepth = game.depth
            for (def in game.player.carried()) {
                if (stash.add(def)) {
                    stored++
                    game.removeFromPlayer(def)
                } else {
                    // 仓库满了就直接按半价卖掉，不让东西凭空消失
                    sold++
                    val g = sellPrice(def)
                    gold += g
                    goldGained += g
                }
            }
            // 收费出口的通行费从金币里扣
            gold -= game.goldSpent
        } else if (game.status == Status.DEAD) {
            deaths++
            lossStreak++
            // 新手保护：前 5 局或首次通关第 1 层之前，死亡返还一半实际门票
            if (runs <= 5 || bestDepth == 0) {
                val paid = if (game.ticketPaid > 0) game.ticketPaid else ticketPrice(game.depth, game.raid)
                val refund = paid / 2
                gold += refund
                goldGained += refund
            }
        }
        return Settlement(stored, sold, goldGained)
    }

    /** 结算时把已经进仓库的东西从角色身上拿走。 */
    private fun Game.removeFromPlayer(def: ItemDef) {
        if (player.weapon === def) {
            player.weapon = null
            return
        }
        if (player.armorItem === def) {
            player.armorItem = null
            return
        }
        for (e in player.inventory.entries()) {
            if (e.def === def) {
                player.inventory.remove(e.cell)
                return
            }
        }
    }

    fun sellPrice(def: ItemDef): Int = def.value / 2

    /** 卖掉仓库里指定锚点格上的物品，返回得到的金币。 */
    fun sell(cell: Int): Int {
        val def = stash.remove(cell) ?: return 0
        val g = sellPrice(def)
        gold += g
        return g
    }

    /** 按原价购买。金币不够或仓库放不下都返回 false。 */
    fun buy(id: String): Boolean {
        val def = Items.get(id)
        if (gold < def.value) return false
        if (!stash.add(def)) return false
        gold -= def.value
        return true
    }

    fun stashCount(id: String): Int = stash.count(id)

    /** 现在能不能做这条配方。 */
    fun canCraft(recipe: Recipe): Boolean =
        recipe.materials.all { (id, n) -> stash.count(id) >= n }

    /** 合成：从仓库扣除材料，成品放进仓库。先在仓库的副本上试做，成功了才真正扣材料。 */
    fun craft(recipe: Recipe): Boolean {
        if (!canCraft(recipe)) return false
        val sim = Inventory(stash.w, stash.h)
        for (e in stash.entries()) sim.addAt(e.def, e.cell % stash.w, e.cell / stash.w)
        for ((id, n) in recipe.materials) sim.removeById(id, n)
        if (!sim.add(recipe.productDef())) return false
        for ((id, n) in recipe.materials) stash.removeById(id, n)
        stash.add(recipe.productDef())
        return true
    }

    /** 训练一项：花情报换一级永久属性。 */
    fun trainUp(index: Int): Boolean {
        val cost = Training.nextCost(index, train[index])
        if (cost < 0 || intel < cost) return false
        intel -= cost
        train[index]++
        return true
    }

    fun toText(): String {
        val sb = StringBuilder()
        sb.append(FORMAT).append('\n')
        sb.append("GOLD ").append(gold).append('\n')
        sb.append("INTEL ").append(intel).append('\n')
        sb.append("STATS ").append(runs).append(' ').append(extracts).append(' ').append(deaths).append('\n')
        sb.append("DEPTH ").append(bestDepth).append('\n')
        sb.append("LOSS ").append(lossStreak).append('\n')
        sb.append("TRAIN ").append(train.joinToString(" ")).append('\n')
        sb.append("STASH ").append(stash.w).append(' ').append(stash.h).append('\n')
        for (e in stash.entries()) {
            sb.append(e.def.id).append(' ').append(e.cell % stash.w).append(' ').append(e.cell / stash.w).append('\n')
        }
        return sb.toString()
    }

    companion object {
        const val FORMAT = "SRD1"
        const val STASH_W = 10
        const val STASH_H = 8

        /** 第 1 层门票价格，每深一层翻倍。 */
        const val TICKET_PRICE = 150

        val SHOP = listOf("bread", "bandage", "meat", "potion")

        fun starterKit(): List<ItemDef> =
            listOf("bread", "bread", "bread", "bandage", "bandage").map { Items.get(it) }

        /** 读档。格式有任何问题都返回 null，由调用方决定回退到备份或新建。 */
        fun fromText(text: String): Profile? {
            return try {
                val p = Profile()
                var stashSize: Pair<Int, Int>? = null
                for (raw in text.lineSequence()) {
                    val line = raw.trim()
                    if (line.isEmpty()) continue
                    val parts = line.split(' ')
                    when {
                        line == FORMAT -> {}
                        parts[0] == "GOLD" -> p.gold = parts[1].toInt()
                        parts[0] == "INTEL" -> p.intel = parts[1].toInt()
                        parts[0] == "STATS" -> {
                            p.runs = parts[1].toInt()
                            p.extracts = parts[2].toInt()
                            p.deaths = parts[3].toInt()
                        }
                        parts[0] == "DEPTH" -> p.bestDepth = parts[1].toInt()
                        parts[0] == "LOSS" -> p.lossStreak = parts[1].toInt()
                        parts[0] == "TRAIN" -> {
                            for (i in 0 until Training.COUNT) p.train[i] = parts[i + 1].toInt()
                        }
                        parts[0] == "STASH" -> stashSize = parts[1].toInt() to parts[2].toInt()
                        stashSize != null && Items.byId.containsKey(parts[0]) -> {
                            val x = parts[1].toInt()
                            val y = parts[2].toInt()
                            if (!p.stash.addAt(Items.get(parts[0]), x, y)) return null
                        }
                        else -> return null
                    }
                }
                if (stashSize == null) null else p
            } catch (e: Exception) {
                null
            }
        }
    }
}
