package com.srd.game

import android.graphics.Canvas
import android.graphics.Paint
import com.srd.core.Container
import com.srd.core.Enemy
import com.srd.core.ItemDef

/**
 * 所有精灵都由代码画出来，不使用任何图片文件。
 * 每个函数都在"以 (0,0) 为中心、边长为 s 的格子"里作画，调用方负责平移画布。
 * seed 里混入沸腾帧号，线条就会像手绘动画那样轻微抖动。
 */
object Sprites {

    private val ink = Palette.ink
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        dotPaint.color = color
        c.drawCircle(x, y, r, dotPaint)
    }

    // ------------------------------------------------------------------ 角色

    fun player(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        // 背包
        Hand.rect(c, 1.5f * u, -2.5f * u, 7f * u, 4f * u, seed + 1, fillColor = Palette.leather, strokeColor = ink, sw = sw)
        Hand.line(c, 2.5f * u, -0.5f * u, 6f * u, -0.5f * u, seed + 2, ink, sw * 0.6f)
        // 身体（斗篷）
        Hand.ellipse(c, -0.5f * u, 2.2f * u, 4f * u, 5.2f * u, seed + 3, fillColor = Palette.cloak, strokeColor = ink, sw = sw)
        // 腿
        Hand.line(c, -2.2f * u, 6.5f * u, -2.8f * u, 8.3f * u, seed + 4, ink, sw)
        Hand.line(c, 1.2f * u, 6.5f * u, 1.8f * u, 8.3f * u, seed + 5, ink, sw)
        // 头
        Hand.ellipse(c, -0.5f * u, -5f * u, 3.3f * u, 3.5f * u, seed + 6, fillColor = Palette.skin, strokeColor = ink, sw = sw)
        // 兜帽：从左侧绕过头顶到右侧，再沿内侧回来
        Hand.poly(
            c,
            floatArrayOf(
                -4.4f * u, -3.6f * u, -4.8f * u, -8f * u, -0.5f * u, -10.6f * u,
                4f * u, -7.4f * u, 3.6f * u, -4.2f * u, 2.4f * u, -6.2f * u, -1.2f * u, -7.6f * u
            ),
            seed + 7, fillColor = Palette.cloakDark, strokeColor = ink, sw = sw
        )
        // 眼睛
        dot(c, -1.6f * u, -4.6f * u, 0.5f * u, ink)
        dot(c, 0.9f * u, -4.6f * u, 0.5f * u, ink)
        // 匕首：白刃加墨线，才看得清
        Hand.poly(c, floatArrayOf(4f * u, 0.8f * u, 8.8f * u, -4.8f * u, 9.8f * u, -3.8f * u, 5.2f * u, 2.4f * u), seed + 8, fillColor = Palette.paperWhite, strokeColor = ink, sw = sw * 0.8f)
        Hand.line(c, 2.8f * u, -0.8f * u, 6f * u, 2.8f * u, seed + 9, Palette.leather, sw * 1.8f)
    }

    /** 城镇 NPC：0 商人、1 铁匠、2 老兵、3 守井人。全部代码绘制。 */
    fun npc(c: Canvas, kind: Int, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        val robe = when (kind) {
            0 -> 0xFF9A6A3C.toInt()
            1 -> 0xFF7C4A3A.toInt()
            2 -> 0xFF4A6076.toInt()
            else -> 0xFF3E6F5C.toInt()
        }
        // 影子
        Hand.ellipse(c, 0f, 7.5f * u, 5f * u, 1.6f * u, seed + 1, fillColor = 0x33211E26.toInt())
        // 身体
        Hand.poly(
            c,
            floatArrayOf(-4.5f * u, 7f * u, -3.6f * u, -1f * u, 3.6f * u, -1f * u, 4.5f * u, 7f * u),
            seed + 2, fillColor = robe, strokeColor = ink, sw = sw
        )
        // 头
        Hand.ellipse(c, 0f, -4.2f * u, 3f * u, 3.2f * u, seed + 3, fillColor = Palette.skin, strokeColor = ink, sw = sw)
        when (kind) {
            0 -> {
                // 商人的围裙与账本
                Hand.rect(c, -2.6f * u, 1f * u, 2.6f * u, 6.4f * u, seed + 4, fillColor = Palette.paper, strokeColor = ink, sw = sw * 0.7f)
                Hand.rect(c, 2.4f * u, 1.5f * u, 5.2f * u, 4f * u, seed + 5, fillColor = Palette.paperShade, strokeColor = ink, sw = sw * 0.7f)
                Hand.line(c, -3f * u, -6.4f * u, 3f * u, -6.8f * u, seed + 6, ink, sw)
            }
            1 -> {
                // 铁匠的锤子与护腕
                Hand.line(c, 4f * u, -4f * u, 7.5f * u, 3f * u, seed + 4, Palette.leather, sw * 1.6f)
                Hand.rect(c, 5.8f * u, -5.5f * u, 9f * u, -2.4f * u, seed + 5, fillColor = Palette.metalDark, strokeColor = ink, sw = sw)
                Hand.line(c, -3f * u, 1f * u, 3f * u, 1f * u, seed + 6, Palette.leather, sw * 1.4f)
            }
            2 -> {
                // 老兵的伤疤与短剑
                Hand.line(c, -1.6f * u, -4.8f * u, 0.8f * u, -3.6f * u, seed + 4, Palette.hp, sw * 0.8f)
                Hand.line(c, 4f * u, 0f, 8f * u, -4f * u, seed + 5, Palette.metal, sw * 1.2f)
                Hand.line(c, 3f * u, -1f * u, 5.2f * u, 1.2f * u, seed + 6, Palette.leather, sw)
            }
            else -> {
                // 守井人的提灯
                Hand.line(c, 4f * u, -2f * u, 6f * u, -1f * u, seed + 4, ink, sw)
                Hand.rect(c, 5.6f * u, -1f * u, 8.4f * u, 3.6f * u, seed + 5, fillColor = Palette.glow, strokeColor = ink, sw = sw * 0.8f)
                Hand.line(c, 6.4f * u, -4f * u, 7.6f * u, -1f * u, seed + 6, ink, sw * 0.7f)
            }
        }
        dot(c, -1.2f * u, -4.4f * u, 0.5f * u, ink)
        dot(c, 1.3f * u, -4.4f * u, 0.5f * u, ink)
    }

    fun rat(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.line(c, 4.5f * u, 1.5f * u, 9.5f * u, -2.5f * u, seed + 4, ink, sw * 0.8f)
        Hand.ellipse(c, 0.5f * u, 2f * u, 5f * u, 3f * u, seed + 1, fillColor = Palette.rat, strokeColor = ink, sw = sw)
        Hand.ellipse(c, -4.5f * u, -1.5f * u, 2.8f * u, 2.3f * u, seed + 2, fillColor = Palette.rat, strokeColor = ink, sw = sw)
        Hand.ellipse(c, -5f * u, -4.2f * u, 1.5f * u, 1.6f * u, seed + 3, fillColor = Palette.ratDark, strokeColor = ink, sw = sw * 0.7f)
        dot(c, -5.6f * u, -1.9f * u, 0.55f * u, Palette.danger)
        dot(c, -7.3f * u, -0.8f * u, 0.35f * u, Palette.paperWhite)
    }

    fun ghoul(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.line(c, -3.5f * u, -0.5f * u, -7f * u, 5.5f * u, seed + 3, ink, sw)
        Hand.line(c, 3.5f * u, -0.5f * u, 7f * u, 5.5f * u, seed + 4, ink, sw)
        Hand.ellipse(c, 0f, 2.8f * u, 3.9f * u, 5.6f * u, seed + 1, fillColor = Palette.ghoul, strokeColor = ink, sw = sw)
        Hand.ellipse(c, 0f, -5f * u, 3.3f * u, 3.5f * u, seed + 2, fillColor = Palette.ghoul, strokeColor = ink, sw = sw)
        dot(c, -1.3f * u, -5.6f * u, 0.75f * u, ink)
        dot(c, 1.5f * u, -5.2f * u, 0.75f * u, ink)
        Hand.line(c, -1.4f * u, -2.9f * u, 1.6f * u, -3.1f * u, seed + 5, ink, sw * 0.7f)
    }

    fun guard(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.line(c, 6.5f * u, 8.5f * u, 7.6f * u, -9f * u, seed + 5, ink, sw)
        Hand.poly(c, floatArrayOf(7.6f * u, -9f * u, 6.6f * u, -11.5f * u, 8.6f * u, -11.2f * u), seed + 6, fillColor = Palette.metal, strokeColor = ink, sw = sw * 0.7f)
        Hand.rect(c, -4f * u, -3f * u, 4f * u, 7f * u, seed + 1, fillColor = Palette.guard, strokeColor = ink, sw = sw)
        Hand.rect(c, -3f * u, -9.2f * u, 3f * u, -3f * u, seed + 2, fillColor = Palette.metal, strokeColor = ink, sw = sw)
        Hand.line(c, -2.2f * u, -6f * u, 2.2f * u, -6f * u, seed + 3, ink, sw * 0.8f)
        Hand.rect(c, -8.5f * u, -2f * u, -4.6f * u, 6.5f * u, seed + 4, fillColor = Palette.leather, strokeColor = ink, sw = sw)
        Hand.line(c, -8.2f * u, -0.5f * u, -5f * u, -0.5f * u, seed + 7, Palette.paper, sw * 0.6f)
        Hand.line(c, -8.2f * u, 2f * u, -5f * u, 2f * u, seed + 8, Palette.paper, sw * 0.6f)
    }

    fun enemy(c: Canvas, e: Enemy, s: Float, seed: Long, sw: Float) {
        when (e.type) {
            com.srd.core.EnemyType.RAT -> rat(c, s, seed, sw)
            com.srd.core.EnemyType.GHOUL -> ghoul(c, s, seed, sw)
            com.srd.core.EnemyType.GUARD -> guard(c, s, seed, sw)
            com.srd.core.EnemyType.WASP -> wasp(c, s, seed, sw)
            com.srd.core.EnemyType.GOLEM -> golem(c, s, seed, sw)
        }
    }

    /** 灰烬飞虫：快、脆。第 2 层起出现。 */
    fun wasp(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.ellipse(c, -2.6f * u, -3f * u, 3.6f * u, 2f * u, seed + 1, fillColor = 0xD9EBDDC6.toInt(), strokeColor = ink, sw = sw * 0.7f)
        Hand.ellipse(c, 2.6f * u, -3f * u, 3.6f * u, 2f * u, seed + 2, fillColor = 0xD9EBDDC6.toInt(), strokeColor = ink, sw = sw * 0.7f)
        Hand.ellipse(c, 0f, 1.5f * u, 2.6f * u, 4f * u, seed + 3, fillColor = Palette.ratDark, strokeColor = ink, sw = sw)
        Hand.line(c, 0f, 5f * u, 0f, 9.5f * u, seed + 4, Palette.danger, sw)
        dot(c, -1f * u, -1.2f * u, 0.6f * u, Palette.danger)
        dot(c, 1f * u, -1.2f * u, 0.6f * u, Palette.danger)
    }

    /** 岩壳傀儡：慢，护甲极厚，逼玩家带破甲武器。第 3 层起出现。 */
    fun golem(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.poly(
            c,
            floatArrayOf(
                -6f * u, 7f * u, -7.2f * u, -2f * u, -3f * u, -8f * u,
                4f * u, -9f * u, 7.2f * u, -3f * u, 6f * u, 7f * u
            ),
            seed + 1, fillColor = Palette.metalDark, strokeColor = ink, sw = sw * 1.2f
        )
        Hand.line(c, -3f * u, -2f * u, 1f * u, 2f * u, seed + 2, ink, sw * 0.7f)
        Hand.line(c, 1f * u, 2f * u, 4.5f * u, 5f * u, seed + 3, ink, sw * 0.7f)
        dot(c, -1.6f * u, -4.6f * u, 0.8f * u, Palette.glow)
        dot(c, 2.2f * u, -4.6f * u, 0.8f * u, Palette.glow)
    }

    // ------------------------------------------------------------------ 容器与撤离点

    fun crate(c: Canvas, s: Float, searched: Boolean, seed: Long, sw: Float) {
        val u = s / 16f
        val wood = if (searched) Palette.woodDark else Palette.wood
        Hand.rect(c, -6f * u, -5f * u, 6f * u, 5f * u, seed + 1, fillColor = wood, strokeColor = ink, sw = sw)
        Hand.line(c, -6f * u, -1.6f * u, 6f * u, -1.6f * u, seed + 2, ink, sw * 0.7f)
        Hand.line(c, -3.4f * u, -5f * u, -3.4f * u, 5f * u, seed + 3, Palette.leather, sw)
        Hand.line(c, 3.4f * u, -5f * u, 3.4f * u, 5f * u, seed + 4, Palette.leather, sw)
    }

    fun cabinet(c: Canvas, s: Float, searched: Boolean, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.rect(c, -5f * u, -7f * u, 5f * u, 7f * u, seed + 1, fillColor = Palette.cabinet, strokeColor = ink, sw = sw)
        Hand.line(c, -5f * u, 0f, 5f * u, 0f, seed + 2, ink, sw * 0.7f)
        if (!searched) {
            dot(c, 2.5f * u, -3.5f * u, 0.7f * u, Palette.metal)
            dot(c, 2.5f * u, 3.5f * u, 0.7f * u, Palette.metal)
        } else {
            Hand.rect(c, -3.6f * u, -5.6f * u, 3.6f * u, -1.2f * u, seed + 3, fillColor = Palette.ink, strokeColor = ink, sw = sw * 0.6f)
        }
    }

    fun safe(c: Canvas, s: Float, searched: Boolean, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.rect(c, -6f * u, -6f * u, 6f * u, 6f * u, seed + 1, fillColor = Palette.metalDark, strokeColor = ink, sw = sw)
        if (!searched) {
            Hand.ellipse(c, 0f, 0f, 2.3f * u, 2.3f * u, seed + 2, strokeColor = Palette.paper, sw = sw * 0.8f)
            Hand.line(c, 0f, -2.3f * u, 0f, 2.3f * u, seed + 3, Palette.paper, sw * 0.6f)
        } else {
            Hand.rect(c, -9f * u, -5f * u, -3f * u, 5f * u, seed + 4, fillColor = Palette.metal, strokeColor = ink, sw = sw)
            Hand.rect(c, -5f * u, -4.6f * u, 5f * u, 4.6f * u, seed + 5, fillColor = Palette.ink, strokeColor = ink, sw = sw)
        }
    }

    fun container(c: Canvas, ct: Container, s: Float, seed: Long, sw: Float) {
        when (ct.kind) {
            com.srd.core.ContainerKind.CRATE -> crate(c, s, ct.searched, seed, sw)
            com.srd.core.ContainerKind.CABINET -> cabinet(c, s, ct.searched, seed, sw)
            com.srd.core.ContainerKind.SAFE -> safe(c, s, ct.searched, seed, sw)
        }
    }

    fun extraction(c: Canvas, s: Float, seed: Long, sw: Float) {
        val u = s / 16f
        Hand.ellipse(c, 0f, 0.5f * u, 6.2f * u, 5.6f * u, seed + 1, fillColor = Palette.exitFill, strokeColor = Palette.exit, sw = sw)
        Hand.line(c, -1f * u, 6f * u, -1f * u, -9.5f * u, seed + 2, ink, sw)
        Hand.poly(c, floatArrayOf(-1f * u, -9.5f * u, 7.4f * u, -7.4f * u, -1f * u, -4.6f * u), seed + 3, fillColor = Palette.exit, strokeColor = ink, sw = sw)
    }

    // ------------------------------------------------------------------ 物品

    /** 地上的物品：一张小纸条似的标签。 */
    fun groundTag(c: Canvas, def: ItemDef, cx: Float, cy: Float, k: Float, seed: Long, sw: Float) {
        val col = Palette.rarity(def.rarity)
        Hand.rect(c, cx - k * 0.5f, cy - k * 0.36f, cx + k * 0.5f, cy + k * 0.36f, seed, fillColor = Palette.paper, strokeColor = col, sw = sw)
        dot(c, cx - k * 0.3f, cy - k * 0.16f, k * 0.07f, col)
        Hand.line(c, cx - k * 0.3f, cy, cx + k * 0.3f, cy, seed + 1, col, sw * 0.6f)
        Hand.line(c, cx - k * 0.3f, cy + k * 0.16f, cx + k * 0.15f, cy + k * 0.16f, seed + 2, col, sw * 0.6f)
    }

    /** 物品图标：以 (px, py) 为中心，宽约 k。细长的物品（武器、护甲）会按占格比例拉长。 */
    fun itemIcon(c: Canvas, def: ItemDef, px: Float, py: Float, k: Float, seed: Long, sw: Float) {
        c.save()
        c.translate(px, py)
        if (def.h > def.w) c.scale(1f, def.h.toFloat() / def.w)
        val cx = 0f
        val cy = 0f
        val u = k / 16f
        when (def.id) {
            "bread" -> Hand.ellipse(c, cx, cy, 4.6f * u, 3f * u, seed, fillColor = Palette.bread, strokeColor = ink, sw = sw * 0.7f)
            "ration" -> {
                Hand.rect(c, cx - 4.5f * u, cy - 3f * u, cx + 4.5f * u, cy + 3f * u, seed, fillColor = Palette.leather, strokeColor = ink, sw = sw * 0.7f)
                Hand.line(c, cx - 4.5f * u, cy, cx + 4.5f * u, cy, seed + 1, Palette.paper, sw * 0.5f)
            }
            "meat" -> Hand.rect(c, cx - 4.5f * u, cy - 2.6f * u, cx + 4.5f * u, cy + 2.6f * u, seed, fillColor = Palette.meat, strokeColor = ink, sw = sw * 0.7f)
            "bandage" -> {
                Hand.rect(c, cx - 3.6f * u, cy - 3.6f * u, cx + 3.6f * u, cy + 3.6f * u, seed, fillColor = Palette.paperWhite, strokeColor = ink, sw = sw * 0.7f)
                Hand.line(c, cx, cy - 2.2f * u, cx, cy + 2.2f * u, seed + 1, Palette.hp, sw * 0.7f)
                Hand.line(c, cx - 2.2f * u, cy, cx + 2.2f * u, cy, seed + 2, Palette.hp, sw * 0.7f)
            }
            "potion" -> {
                Hand.rect(c, cx - 1.4f * u, cy - 5f * u, cx + 1.4f * u, cy - 2.6f * u, seed, fillColor = Palette.metal, strokeColor = ink, sw = sw * 0.5f)
                Hand.ellipse(c, cx, cy + 0.8f * u, 3.2f * u, 3.8f * u, seed + 1, fillColor = Palette.hp, strokeColor = ink, sw = sw * 0.7f)
            }
            "herb" -> {
                Hand.line(c, cx - 2.5f * u, cy + 3.5f * u, cx - 1f * u, cy - 3.5f * u, seed, Palette.herb, sw)
                Hand.line(c, cx, cy + 3.5f * u, cx + 1.5f * u, cy - 3.8f * u, seed + 1, Palette.herb, sw)
                Hand.line(c, cx + 3f * u, cy + 3.5f * u, cx + 2.2f * u, cy - 2.6f * u, seed + 2, Palette.herb, sw)
            }
            "scrap", "iron" -> Hand.poly(
                c,
                floatArrayOf(cx - 4.2f * u, cy + 2.6f * u, cx - 2.4f * u, cy - 2.8f * u, cx + 1.6f * u, cy - 3.6f * u, cx + 4.4f * u, cy + 1.2f * u, cx + 1f * u, cy + 3.4f * u),
                seed, fillColor = if (def.id == "iron") Palette.metalDark else Palette.rat, strokeColor = ink, sw = sw * 0.7f
            )
            "lantern" -> {
                dot(c, cx, cy, 5.2f * u, 0x55F2D16B)
                Hand.rect(c, cx - 3.2f * u, cy - 3.6f * u, cx + 3.2f * u, cy + 4.4f * u, seed, fillColor = Palette.glow, strokeColor = ink, sw = sw * 0.7f)
                Hand.line(c, cx - 2f * u, cy - 3.6f * u, cx, cy - 6f * u, seed + 1, ink, sw * 0.6f)
                Hand.line(c, cx + 2f * u, cy - 3.6f * u, cx, cy - 6f * u, seed + 2, ink, sw * 0.6f)
            }
            "silvercup" -> {
                Hand.ellipse(c, cx, cy - 3f * u, 4.2f * u, 1.8f * u, seed, fillColor = Palette.paperWhite, strokeColor = ink, sw = sw * 0.7f)
                Hand.line(c, cx, cy - 1.4f * u, cx, cy + 3f * u, seed + 1, ink, sw * 0.7f)
                Hand.ellipse(c, cx, cy + 4f * u, 3.2f * u, 1.2f * u, seed + 2, fillColor = Palette.paperWhite, strokeColor = ink, sw = sw * 0.7f)
            }
            "lampcore" -> {
                for (i in 0 until 8) {
                    val a = Math.PI * 2 * i / 8
                    val r0 = 5f * u
                    val r1 = 7.2f * u
                    Hand.line(
                        c,
                        (cx + kotlin.math.cos(a) * r0).toFloat(), (cy + kotlin.math.sin(a) * r0).toFloat(),
                        (cx + kotlin.math.cos(a) * r1).toFloat(), (cy + kotlin.math.sin(a) * r1).toFloat(),
                        seed + i, Palette.glow, sw * 0.8f
                    )
                }
                dot(c, cx, cy, 4.4f * u, Palette.glow)
                Hand.ellipse(c, cx, cy, 4.4f * u, 4.4f * u, seed + 20, strokeColor = ink, sw = sw * 0.7f)
            }
            "hide" -> Hand.poly(
                c,
                floatArrayOf(cx - 4.6f * u, cy - 3.2f * u, cx + 4f * u, cy - 4.6f * u, cx + 4.6f * u, cy + 2.8f * u, cx - 2f * u, cy + 4.6f * u),
                seed, fillColor = 0xFFA9744F.toInt(), strokeColor = ink, sw = sw * 0.7f
            )
            "refined" -> {
                Hand.poly(
                    c,
                    floatArrayOf(cx - 4.4f * u, cy + 2.4f * u, cx - 2.6f * u, -0f + cy - 3f * u, cx + 1.6f * u, cy - 3.8f * u, cx + 4.4f * u, cy + 1.2f * u, cx + 1f * u, cy + 3.4f * u),
                    seed, fillColor = 0xFFD5DCE3.toInt(), strokeColor = ink, sw = sw * 0.7f
                )
                Hand.line(c, cx - 1.6f * u, cy - 1.8f * u, cx + 1.6f * u, cy + 0.6f * u, seed + 1, Palette.paperWhite, sw * 0.6f)
            }
            "gear" -> {
                for (i in 0 until 8) {
                    val a = Math.PI * 2 * i / 8
                    val r0 = 3.4f * u
                    val r1 = 5.2f * u
                    Hand.line(
                        c,
                        (cx + kotlin.math.cos(a) * r0).toFloat(), (cy + kotlin.math.sin(a) * r0).toFloat(),
                        (cx + kotlin.math.cos(a) * r1).toFloat(), (cy + kotlin.math.sin(a) * r1).toFloat(),
                        seed + i, ink, sw * 1.2f
                    )
                }
                Hand.ellipse(c, cx, cy, 3.8f * u, 3.8f * u, seed + 20, fillColor = Palette.metal, strokeColor = ink, sw = sw * 0.7f)
                dot(c, cx, cy, 1.2f * u, Palette.paper)
            }
            "ironsword", "coreblade" -> {
                val blade = if (def.id == "coreblade") Palette.glow else Palette.paperWhite
                dot(c, cx, cy - 1.4f * u, 3.6f * u, 0x55F2D16B)
                Hand.poly(
                    c,
                    floatArrayOf(cx - 1.3f * u, cy - 2f * u, cx, cy - 7.4f * u, cx + 1.3f * u, cy - 2f * u, cx + 1.3f * u, cy + 1.6f * u, cx - 1.3f * u, cy + 1.6f * u),
                    seed, fillColor = blade, strokeColor = ink, sw = sw * 0.7f
                )
                Hand.line(c, cx - 3.2f * u, cy + 1.8f * u, cx + 3.2f * u, cy + 1.8f * u, seed + 1, Palette.leather, sw * 1.2f)
                Hand.line(c, cx, cy + 2f * u, cx, cy + 6.4f * u, seed + 2, Palette.leather, sw * 1.4f)
            }
            "steelaxe" -> {
                Hand.line(c, cx - 3f * u, cy + 6.4f * u, cx + 2.4f * u, cy - 6.4f * u, seed, Palette.leather, sw * 1.4f)
                Hand.poly(
                    c,
                    floatArrayOf(cx + 1.2f * u, cy - 6.6f * u, cx + 6.4f * u, cy - 4.6f * u, cx + 5.2f * u, cy + 1f * u, cx + 2.6f * u, cy - 2.6f * u),
                    seed + 1, fillColor = Palette.paperWhite, strokeColor = ink, sw = sw * 0.7f
                )
            }
            "leather", "chainmail", "plate" -> {
                val body = when (def.id) {
                    "leather" -> Palette.leather
                    "chainmail" -> Palette.metal
                    else -> 0xFFC9D1D9.toInt()
                }
                Hand.poly(
                    c,
                    floatArrayOf(cx - 4.4f * u, cy - 3.6f * u, cx - 1.6f * u, cy - 6f * u, cx, cy - 3.8f * u, cx + 1.6f * u, cy - 6f * u, cx + 4.4f * u, cy - 3.6f * u, cx + 3.8f * u, cy + 6.4f * u, cx - 3.8f * u, cy + 6.4f * u),
                    seed, fillColor = body, strokeColor = ink, sw = sw * 0.7f
                )
                Hand.line(c, cx, cy - 3.4f * u, cx, cy + 5.8f * u, seed + 1, ink, sw * 0.5f)
                dot(c, cx - 2.2f * u, cy + 1.4f * u, 0.5f * u, ink)
                dot(c, cx + 2.2f * u, cy + 1.4f * u, 0.5f * u, ink)
            }
            else -> Hand.rect(c, cx - 4f * u, cy - 4f * u, cx + 4f * u, cy + 4f * u, seed, fillColor = Palette.paper, strokeColor = ink, sw = sw * 0.7f)
        }
        c.restore()
    }
}
