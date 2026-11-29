package com.srd.core

/**
 * 下潜档位。普通免费但资源最差，机密是标准收费，绝密收费最高、收获与风险都最大。
 * priceFactor 是相对该层基础门票的倍数，0 表示免费。
 */
enum class RaidTier(
    val label: String,
    val priceFactor: Int,
    val lootShift: Int,
    val enemyShift: Int,
    val desc: String
) {
    NORMAL("普通", 0, -1, -1, "免费进场，容器少、好东西罕见"),
    SECRET("机密", 1, 0, 0, "标准门票，标准收获"),
    TOP_SECRET("绝密", 3, 1, 1, "三倍门票，容器多、稀有物更常见，敌人也更多");

    companion object {
        fun fromName(name: String): RaidTier = values().firstOrNull { it.name == name } ?: NORMAL
    }
}
