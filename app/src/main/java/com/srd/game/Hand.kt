package com.srd.game

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.srd.core.Rng
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 手绘矢量风的调色板。所有颜色都在这里，素材才统一。 */
object Palette {
    val bg = 0xFF1A1920.toInt()
    val ink = 0xFF211E26.toInt()
    val inkSoft = 0xFF6B6575.toInt()
    val paper = 0xFFF3EBD8.toInt()
    val paperShade = 0xFFE2D7BD.toInt()
    val paperWhite = 0xFFFDF8EE.toInt()

    val floor = 0xFFCFC3A3.toInt()
    val floorMark = 0xFFB3A685.toInt()
    val rock = 0xFF4B4555.toInt()
    val rockDark = 0xFF322E3B.toInt()

    val hp = 0xFFC94F4F.toInt()
    val hpBg = 0xFFEBDDC6.toInt()
    val satiety = 0xFFD9A441.toInt()
    val accent = 0xFF3F7F8C.toInt()

    val cloak = 0xFF3F6F8F.toInt()
    val cloakDark = 0xFF2C5270.toInt()
    val skin = 0xFFE8C39E.toInt()
    val leather = 0xFF8A5A2B.toInt()

    val rat = 0xFF8A7F70.toInt()
    val ratDark = 0xFF5F564B.toInt()
    val ghoul = 0xFF7C9A62.toInt()
    val guard = 0xFF9B5B4E.toInt()

    val wood = 0xFFA9773F.toInt()
    val woodDark = 0xFF7A522A.toInt()
    val cabinet = 0xFF7B5A3A.toInt()
    val metal = 0xFF9AA3AD.toInt()
    val metalDark = 0xFF5C6670.toInt()

    val exit = 0xFF3E8F6B.toInt()
    val exitFill = 0x3D3E8F6B.toInt()
    val bread = 0xFFC8935A.toInt()
    val meat = 0xFF8B4A3A.toInt()
    val herb = 0xFF6FA06A.toInt()
    val glow = 0xFFF2D16B.toInt()
    val danger = 0xFFC94F4F.toInt()

    fun rarity(r: com.srd.core.Rarity): Int = when (r) {
        com.srd.core.Rarity.COMMON -> 0xFF8D8577.toInt()
        com.srd.core.Rarity.UNCOMMON -> 0xFF5A9A63.toInt()
        com.srd.core.Rarity.RARE -> 0xFF4F7FBF.toInt()
        com.srd.core.Rarity.EPIC -> 0xFF9B59B6.toInt()
        com.srd.core.Rarity.LEGENDARY -> 0xFFD4A548.toInt()
    }

    fun rarityLabel(r: com.srd.core.Rarity): String = when (r) {
        com.srd.core.Rarity.COMMON -> "普通"
        com.srd.core.Rarity.UNCOMMON -> "优良"
        com.srd.core.Rarity.RARE -> "稀有"
        com.srd.core.Rarity.EPIC -> "史诗"
        com.srd.core.Rarity.LEGENDARY -> "传说"
    }
}

/**
 * 手绘感的基本工具：所有图形都是"抖动的路径"。
 * 路径上的点按种子做随机偏移，所以每条线都像手画的，而且能稳定复现。
 * 把 boil（沸腾帧号）混进种子，线条就会每隔一会儿轻微抖动，像手绘动画。
 */
object Hand {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun seed(vararg v: Long): Long {
        var h = -0x340d699b501430f5L
        for (x in v) {
            h = h xor x
            h *= 0x100000001b3L
        }
        return h
    }

    private fun jit(r: Rng, a: Float) = (r.nextFloat() * 2f - 1f) * a

    private fun seg(p: Path, x0: Float, y0: Float, x1: Float, y1: Float, amp: Float, r: Rng) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = hypot(dx, dy)
        if (len < 0.001f) return
        val steps = ceil(len / 14f).toInt().coerceIn(1, 12)
        val nx = -dy / len
        val ny = dx / len
        for (k in 1 until steps) {
            val t = k.toFloat() / steps
            val off = jit(r, amp) * sin(PI * t).toFloat()
            p.lineTo(x0 + dx * t + nx * off, y0 + dy * t + ny * off)
        }
    }

    /** 经过给定点（x,y 成对）的抖动路径。 */
    fun path(pts: FloatArray, amp: Float, seed: Long, closed: Boolean): Path {
        val r = Rng(seed)
        val p = Path()
        val n = pts.size / 2
        if (n == 0) return p
        val sx = pts[0] + jit(r, amp * 0.4f)
        val sy = pts[1] + jit(r, amp * 0.4f)
        p.moveTo(sx, sy)
        var px = sx
        var py = sy
        for (i in 1 until n) {
            val nx = pts[i * 2] + jit(r, amp * 0.4f)
            val ny = pts[i * 2 + 1] + jit(r, amp * 0.4f)
            seg(p, px, py, nx, ny, amp, r)
            p.lineTo(nx, ny)
            px = nx
            py = ny
        }
        if (closed) {
            seg(p, px, py, sx, sy, amp, r)
            p.lineTo(sx, sy)
            p.close()
        }
        return p
    }

    fun fill(c: Canvas, p: Path, color: Int) {
        fillPaint.color = color
        c.drawPath(p, fillPaint)
    }

    fun stroke(c: Canvas, p: Path, color: Int, width: Float) {
        strokePaint.color = color
        strokePaint.strokeWidth = width
        c.drawPath(p, strokePaint)
    }

    fun rect(
        c: Canvas, l: Float, t: Float, r: Float, b: Float, seed: Long,
        fillColor: Int? = null, strokeColor: Int? = null, sw: Float = 3f, amp: Float = 1.5f
    ) {
        val p = path(floatArrayOf(l, t, r, t, r, b, l, b), amp, seed, true)
        if (fillColor != null) fill(c, p, fillColor)
        if (strokeColor != null) stroke(c, p, strokeColor, sw)
    }

    fun line(
        c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, seed: Long,
        color: Int, sw: Float, amp: Float = 1.5f
    ) {
        stroke(c, path(floatArrayOf(x0, y0, x1, y1), amp, seed, false), color, sw)
    }

    fun ellipse(
        c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, seed: Long,
        fillColor: Int? = null, strokeColor: Int? = null, sw: Float = 3f, amp: Float = 1.5f
    ) {
        val r = Rng(seed)
        val n = 14
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = 2.0 * PI * i / n
            val k = 1.0 + (r.nextFloat() - 0.5f) * 0.10
            pts[i * 2] = (cx + cos(a) * rx * k).toFloat()
            pts[i * 2 + 1] = (cy + sin(a) * ry * k).toFloat()
        }
        val p = path(pts, amp, seed + 7, true)
        if (fillColor != null) fill(c, p, fillColor)
        if (strokeColor != null) stroke(c, p, strokeColor, sw)
    }

    fun poly(
        c: Canvas, pts: FloatArray, seed: Long,
        fillColor: Int? = null, strokeColor: Int? = null, sw: Float = 3f, amp: Float = 1.5f
    ) {
        val p = path(pts, amp, seed, true)
        if (fillColor != null) fill(c, p, fillColor)
        if (strokeColor != null) stroke(c, p, strokeColor, sw)
    }

    /** 在矩形区域内画排线（斜线阴影），裁剪在区域内。 */
    fun hatch(
        c: Canvas, l: Float, t: Float, r: Float, b: Float, seed: Long,
        color: Int, sw: Float, spacing: Float
    ) {
        if (r - l <= 0f || b - t <= 0f) return
        val clip = path(floatArrayOf(l, t, r, t, r, b, l, b), 1f, seed, true)
        c.save()
        c.clipPath(clip)
        val h = b - t
        var s = -h
        var i = 0
        while (s < r - l) {
            line(c, l + s, t, l + s + h, b, seed + i * 31L, color, sw, 0.8f)
            s += spacing
            i++
        }
        c.restore()
    }
}
