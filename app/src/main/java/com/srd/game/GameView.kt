package com.srd.game

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import com.srd.core.EquipSlot
import com.srd.core.Game
import com.srd.core.GameEvent
import com.srd.core.Inventory
import com.srd.core.ItemDef
import com.srd.core.ItemKind
import com.srd.core.Items
import com.srd.core.PlayerAction
import com.srd.core.Profile
import com.srd.core.Recipes
import com.srd.core.Pathfinding
import com.srd.core.RaidTier
import com.srd.core.Rng
import com.srd.core.Status
import com.srd.core.Training
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 唯一的界面：一张自绘的 View。
 * 负责：渲染地牢与角色、点击寻路、HUD、背包界面、结算界面、手绘"沸腾线"动画。
 *
 * debugSeed / debugAuto 是调试开关（用启动参数传入）：固定种子便于复现，
 * 自动试玩让游戏自己搜索、战斗、撤离，用来在模拟器上验证整套流程。
 */
class GameView(
    context: Context,
    private val debugSeed: Long = 0L,
    private val debugAuto: Boolean = false
) : View(context) {

    companion object {
        private const val MOVE_MS = 170f
        private const val STEP_MS = 215L
        private const val BOIL_MS = 320L
        private const val BUMP_MS = 200f
        private const val FLASH_MS = 240f
        private const val FLOATER_MS = 800f
        private const val OVERLAY_NONE = 0
        private const val OVERLAY_INV = 1
        private const val OVERLAY_END = 2
        private const val OVERLAY_TOWN = 3
    }

    // ---------------------------------------------------------------- 状态

    private var game = Game(if (debugSeed != 0L) debugSeed else newSeed())
    private val handler = Handler(Looper.getMainLooper())
    private var resumed = false
    private var boil = 0
    private var animating = false

    private var vw = 0
    private var vh = 0
    private var tile = 100f
    private var sw = 3f
    private var density = 1f
    private var safeL = 0
    private var safeT = 0
    private var safeR = 0
    private var safeB = 0
    private var lastOx = 0f
    private var lastOy = 0f

    private val prevPos = HashMap<Int, FloatArray>()
    private var moveStart = 0L
    private val bumps = HashMap<Int, FloatArray>()
    private val flashes = HashMap<Int, Long>()
    private val floaters = ArrayList<Floater>()
    private val msgs = ArrayList<String>()
    private var overlayMode = OVERLAY_NONE
    // 城镇场景状态
    private var townX = Town.startX
    private var townY = Town.startY
    private var townPrevX = Town.startX
    private var townPrevY = Town.startY
    private var townMoveStart = 0L
    private val townPath = ArrayList<Int>()
    private var townTargetNpc: Int? = null
    private var townDialog = false
    private var townTile = 40f
    private var townOx = 0f
    private var townOy = 0f
    private var townNextStep = 0L
    private var selItem: Int? = null
    private val pendingPath = ArrayList<Int>()
    private var autoSearch = false
    private var autoExtract = false
    private var nextStepAt = 0L
    private var tip: String? = null
    private var tipUntil = 0L
    private var settled = false
    private var lastSettlement: Profile.Settlement? = null

    private var pressedKey: String? = null
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private class Floater(val text: String, val x: Float, val y: Float, val start: Long, val color: Int, val size: Float)

    private class Btn(val key: String, var label: String, val rect: RectF = RectF())

    private val buttons = listOf(
        Btn("search", "搜索"), Btn("extract", "撤离"), Btn("wait", "等待"), Btn("inv", "背包")
    )
    private val invButtons = listOf(
        Btn("use", "使用"), Btn("drop", "丢弃"), Btn("close", "关闭"),
        Btn("unw", "卸下武器"), Btn("una", "卸下护甲"), Btn("invsave", "存档")
    )
    private val againBtn = Btn("again", "再来一局")
    private val soundBtn = Btn("sound", "声")
    private val logBtn = Btn("log", "复制日志")
    private val saveBtn = Btn("save", "存档")
    private val menuBtn = Btn("menu", "菜单")

    private val invPanel = RectF()
    private val endPanel = RectF()
    private var invCell = 40f
    private var invGridL = 0f
    private var invGridT = 0f
    private var infoL = 0f
    private var infoR = 0f

    // 城镇与仓库
    private val store = Store(context.applicationContext.filesDir)
    private val sound = Sound(context)
    private val gameLog = GameLog(context.applicationContext.filesDir)
    private var profile: Profile = Profile()

    // 存档与主菜单
    private var slot = 1
    private var atMenu = true
    private var slotSummaries: List<SlotSummary> = emptyList()
    private val menuCards = List(Store.SLOT_COUNT) { RectF() }
    private val menuDeleteBtns = List(Store.SLOT_COUNT) { Btn("del_$it", "删除") }
    private var confirmDeleteSlot = -1
    private var confirmDeleteUntil = 0L
    private var lastSaveAt = 0L
    private var lastSaveMode = ""
    private val marked = HashSet<Int>()
    private var selStash: Int? = null
    private val townPanel = RectF()
    private var townCell = 28f
    private var townGridL = 0f
    private var townGridT = 0f
    private var townInfoL = 0f
    private var townInfoR = 0f
    private var townShopL = 0f
    private val townItemButtons = listOf(Btn("bring", "带上 / 取下"), Btn("sellone", "出售"))
    private val shopButtons = Profile.SHOP.map { Btn("buy_$it", "${Items.get(it).name} ${Items.get(it).value}G") }
    private val diveBtn = Btn("dive", "下潜")
    private var pickDepth = 1
    private var pickTier = RaidTier.NORMAL
    private val tierButtons = RaidTier.values().map { Btn("tier_${it.ordinal}", it.label) }
    private var townTab = 0
    private val tabButtons = listOf(Btn("tab_0", "仓库"), Btn("tab_1", "合成"), Btn("tab_2", "训练"), Btn("tab_3", "下潜"))
    private val closeTownBtn = Btn("close_town", "离开")
    private val depthButtons = listOf(Btn("depth_minus", "-"), Btn("depth_plus", "+"))
    private val trainButtons = Training.NAMES.indices.map { Btn("train_$it", "训练") }
    private val recipeRects = Recipes.ALL.map { RectF() }
    private var trainListL = 0f
    private var trainListR = 0f

    // ---------------------------------------------------------------- 画笔

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint().apply { color = 0xA6000000.toInt() }
    private val scrimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val grainPaint = Paint()
    private val normalTf = Typeface.DEFAULT
    private val boldTf = Typeface.DEFAULT_BOLD
    private val scratch = FloatArray(2)
    private val tmpRect = RectF()

    private val boilRunnable = object : Runnable {
        override fun run() {
            if (!resumed) return
            boil++
            invalidate()
            handler.postDelayed(this, BOIL_MS)
        }
    }
    private val stepRunnable = Runnable { tick() }

    init {
        store.migrateLegacy()
        slotSummaries = (1..Store.SLOT_COUNT).map { store.summary(it) }
        if (debugAuto) {
            // 调试用的自动试玩绕过主菜单，直接开局
            slot = 1
            atMenu = false
            profile = store.loadProfile(slot) ?: Profile()
            overlayMode = OVERLAY_NONE
            handleEvents()
        } else {
            atMenu = true
            overlayMode = OVERLAY_TOWN
            handleEvents()
        }
    }

    /** 选一个存档槽进入：有未打完的一局就回到局内，否则进城镇。 */
    private fun enterSlot(index: Int) {
        val loaded = store.loadProfile(index)
        if (loaded == null && store.slotExists(index)) {
            showTip("存档 $index 读不出来：文件可能损坏，先不要覆盖它。")
            return
        }
        slot = index
        profile = loaded ?: Profile()
        if (loaded == null) store.saveProfile(index, profile, Store.MODE_AUTO)
        val run = store.loadRun(index)
        atMenu = false
        // 换槽时不要带上一局的消息与动画残留
        msgs.clear()
        prevPos.clear()
        bumps.clear()
        flashes.clear()
        floaters.clear()
        townDialog = false
        townTargetNpc = null
        townPath.clear()
        pendingPath.clear()
        selStash = null
        marked.clear()
        pickDepth = 1
        pickTier = RaidTier.NORMAL
        if (run != null) {
            game = run
            overlayMode = OVERLAY_NONE
            handleEvents()
            showTip("已恢复存档 $index：第 ${game.depth} 层、回合 ${game.turn}。")
        } else {
            overlayMode = OVERLAY_TOWN
            handleEvents()
            showTip("存档 $index：金币 ${profile.gold} G、情报 ${profile.intel}。")
        }
        refreshSaveStamp()
        invalidate()
    }

    /** 回主菜单：先自动存一次，再切换。 */
    private fun goMenu() {
        saveAll(Store.MODE_AUTO)
        atMenu = true
        townDialog = false
        townTargetNpc = null
        townPath.clear()
        pendingPath.clear()
        handler.removeCallbacks(stepRunnable)
        slotSummaries = (1..Store.SLOT_COUNT).map { store.summary(it) }
        invalidate()
    }

    /** 把当前槽的档案和局内快照一起写盘。mode 决定菜单里显示"自动/手动"。 */
    private fun saveAll(mode: String) {
        if (slot < 1) return
        store.saveProfile(slot, profile, mode)
        if (game.status == Status.RUNNING && overlayMode != OVERLAY_TOWN) {
            store.saveRun(slot, game, mode)
        }
        lastSaveAt = System.currentTimeMillis()
        lastSaveMode = mode
    }

    private fun refreshSaveStamp() {
        val s = store.summary(slot)
        lastSaveAt = s.savedAt
        lastSaveMode = s.saveMode
    }

    private fun fmtTime(ms: Long): String {
        if (ms <= 0L) return "尚未保存"
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        val now = java.util.Calendar.getInstance()
        val hm = String.format("%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        return if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
        ) hm else String.format("%d/%d %s", cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH), hm)
    }

    private fun newSeed(): Long = System.nanoTime() xor (System.currentTimeMillis() shl 32)

    private fun dp(x: Float): Float = x * density

    fun onResume() {
        resumed = true
        handler.removeCallbacks(boilRunnable)
        handler.postDelayed(boilRunnable, BOIL_MS)
        sound.resume()
        if (debugAuto) handler.postDelayed(stepRunnable, 600L)
        // 恢复到撤离吟唱中：继续走回合，否则会卡在原地
        if (!atMenu && overlayMode == OVERLAY_NONE && game.player.channel > 0) schedule(STEP_MS)
        invalidate()
    }

    fun onPause() {
        resumed = false
        handler.removeCallbacks(boilRunnable)
        handler.removeCallbacks(stepRunnable)
        sound.pause()
        if (!atMenu) saveAll(Store.MODE_AUTO)
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val cut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) insets.displayCutout else null
        safeL = max(insets.systemWindowInsetLeft, cut?.safeInsetLeft ?: 0)
        safeT = max(insets.systemWindowInsetTop, cut?.safeInsetTop ?: 0)
        safeR = max(insets.systemWindowInsetRight, cut?.safeInsetRight ?: 0)
        safeB = max(insets.systemWindowInsetBottom, cut?.safeInsetBottom ?: 0)
        layout()
        invalidate()
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        vw = w
        vh = h
        density = resources.displayMetrics.density
        tile = min(w / 13f, h / 7.6f)
        sw = max(2f, tile / 38f)
        layout()
    }

    private fun layout() {
        if (vw == 0) return
        val size = min(dp(64f), vh / 6.2f)
        var y = vh / 2f - size * 2f - dp(8f)
        for (b in buttons) {
            b.rect.set(vw - safeR - size - dp(12f), y, vw - safeR - dp(12f), y + size)
            y += size + dp(8f)
        }
        soundBtn.rect.set(
            vw - safeR - dp(42f), vh - safeB - dp(38f),
            vw - safeR - dp(6f), vh - safeB - dp(6f)
        )
        invCell = min(vw / 15f, vh / 8.4f)
        val gridW = invCell * 6
        val gridH = invCell * 4
        val infoW = max(dp(230f), vw * 0.27f)
        val pad = dp(14f)
        val panelW = gridW + infoW + pad * 3
        // 两行按钮需要额外的高度，否则会压住背包网格最后一行
        val panelH = max(gridH, dp(190f)) + pad * 3.4f + dp(96f)
        invPanel.set((vw - panelW) / 2f, (vh - panelH) / 2f, (vw + panelW) / 2f, (vh + panelH) / 2f)
        invGridL = invPanel.left + pad
        invGridT = invPanel.top + pad * 2.3f
        infoL = invGridL + gridW + pad * 1.4f
        infoR = invPanel.right - pad
        val bh = dp(44f)
        val by = invPanel.bottom - pad - bh
        for ((i, b) in invButtons.withIndex()) {
            val bw2 = (infoR - infoL - dp(12f)) / 3f
            val bl = infoL + (i % 3) * (bw2 + dp(6f))
            // 前三颗（使用/丢弃/关闭）在上面一行，后三颗（卸下/卸下/存档）在下面一行
            val top = if (i < 3) by - bh - dp(6f) else by
            b.rect.set(bl, top, bl + bw2, top + bh)
        }
        val ew = min(vw * 0.86f, dp(600f))
        val eh = min(vh * 0.9f, dp(400f))
        endPanel.set((vw - ew) / 2f, (vh - eh) / 2f, (vw + ew) / 2f, (vh + eh) / 2f)
        val aw = dp(180f)
        val ah = dp(50f)
        againBtn.rect.set(vw / 2f - aw / 2f, endPanel.bottom - dp(20f) - ah, vw / 2f + aw / 2f, endPanel.bottom - dp(20f))

        // 城镇场景地图：尽量铺满，留出上下信息条
        townTile = min((vw - safeL - safeR - dp(28f)) / Town.W, (vh - safeT - safeB - dp(150f)) / Town.H)
        townOx = (vw - Town.W * townTile) / 2f
        townOy = safeT + dp(72f) + (vh - safeT - safeB - dp(150f) - Town.H * townTile) / 2f

        // 城镇对话面板
        val m = dp(14f)
        townPanel.set(safeL + m, safeT + m, vw - safeR - m, vh - safeB - m)
        val headerH = dp(44f)
        val barH = dp(64f)
        val availW = townPanel.width() * 0.46f - m
        val availH = townPanel.height() - headerH - barH - m * 2f - dp(22f)
        townCell = max(dp(16f), min(availW / Profile.STASH_W, availH / Profile.STASH_H))
        townGridL = townPanel.left + m
        townGridT = townPanel.top + headerH + dp(22f)
        townInfoL = townGridL + townCell * Profile.STASH_W + m * 1.6f
        townInfoR = townPanel.right - m
        val iw = townInfoR - townInfoL
        val half = iw * 0.5f
        val infoR = townInfoL + half - dp(10f)
        townShopL = townInfoL + half + dp(10f)
        val y0 = townGridT + dp(108f)
        val bw2 = (infoR - townInfoL - dp(8f)) / 2f
        townItemButtons[0].rect.set(townInfoL, y0, townInfoL + bw2, y0 + dp(40f))
        townItemButtons[1].rect.set(townInfoL + bw2 + dp(8f), y0, infoR, y0 + dp(40f))
        for ((i, b) in shopButtons.withIndex()) {
            val bt = townGridT + i * dp(39f)
            b.rect.set(townShopL, bt, townInfoR, bt + dp(34f))
        }
        val dw = dp(200f)
        diveBtn.rect.set(vw / 2f - dw / 2f, townPanel.bottom - dp(12f) - dp(46f), vw / 2f + dw / 2f, townPanel.bottom - dp(12f))
        logBtn.rect.set(
            townPanel.right - dp(130f), diveBtn.rect.top,
            townPanel.right - dp(16f), diveBtn.rect.bottom
        )
        val sbw = dp(86f)
        menuBtn.rect.set(logBtn.rect.left - sbw - dp(8f), diveBtn.rect.top, logBtn.rect.left - dp(8f), diveBtn.rect.bottom)
        saveBtn.rect.set(menuBtn.rect.left - sbw - dp(8f), diveBtn.rect.top, menuBtn.rect.left - dp(8f), diveBtn.rect.bottom)

        // 城镇：标题右侧的页签
        val tabW = dp(76f)
        val tabH = dp(30f)
        var tabX = townPanel.left + m + dp(196f)
        for (b in tabButtons) {
            b.rect.set(tabX, townPanel.top + m - dp(5f), tabX + tabW, townPanel.top + m - dp(5f) + tabH)
            tabX += tabW + dp(6f)
        }
        closeTownBtn.rect.set(townPanel.right - m - dp(76f), townPanel.top + m - dp(5f), townPanel.right - m, townPanel.top + m - dp(5f) + tabH)
        // 城镇：底栏的层数选择
        val dbw = dp(44f)
        depthButtons[0].rect.set(townPanel.left + m, diveBtn.rect.top, townPanel.left + m + dbw, diveBtn.rect.bottom)
        depthButtons[1].rect.set(townPanel.left + m + dp(52f), diveBtn.rect.top, townPanel.left + m + dp(52f) + dbw, diveBtn.rect.bottom)
        // 下潜页：三个档位按钮
        val tw = dp(94f)
        val ty = townPanel.top + dp(164f)
        for ((i, b) in tierButtons.withIndex()) {
            val tl = townPanel.left + m + i * (tw + dp(8f))
            b.rect.set(tl, ty, tl + tw, ty + dp(32f))
        }
        // 城镇：训练行与合成卡片
        val listL = townPanel.left + m
        val listR = townPanel.right - m
        val listTop = townPanel.top + headerH + dp(20f)
        val rowH = dp(40f)
        val rowGap = dp(8f)
        for ((i, b) in trainButtons.withIndex()) {
            val t = listTop + i * (rowH + rowGap)
            b.rect.set(listR - dp(104f), t, listR, t + rowH)
        }
        val colW = (listR - listL - dp(12f)) / 2f
        for ((i, r) in recipeRects.withIndex()) {
            val l = listL + (i % 2) * (colW + dp(12f))
            val t = listTop + (i / 2) * (rowH + rowGap)
            r.set(l, t, l + colW, t + rowH)
        }
        trainListL = listL
        trainListR = listR
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(c: Canvas) {
        if (vw == 0) return
        val now = SystemClock.uptimeMillis()
        animating = false
        c.drawColor(Palette.bg)

        if (atMenu) {
            drawMenu(c, now)
            drawAlways(c, now)
            return
        }

        if (overlayMode == OVERLAY_TOWN) {
            drawTown(c, now)
            drawAlways(c, now)
            return
        }

        val pp = renderPos(0, game.player.x, game.player.y, now)
        val map = game.map
        val halfW = vw / (2f * tile)
        val halfH = vh / (2f * tile)
        val camX = if (map.w > halfW * 2) (pp[0] + 0.5f).coerceIn(halfW, map.w - halfW) else map.w / 2f
        val camY = if (map.h > halfH * 2) (pp[1] + 0.5f).coerceIn(halfH, map.h - halfH) else map.h / 2f
        val ox = vw / 2f - camX * tile
        val oy = vh / 2f - camY * tile
        lastOx = ox
        lastOy = oy

        drawMap(c, ox, oy)
        drawObjects(c, ox, oy, now)
        drawPath(c, ox, oy)
        drawFloaters(c, ox, oy, now)
        drawGrain(c)
        if (overlayMode != OVERLAY_TOWN) drawHud(c, now)
        when (overlayMode) {
            OVERLAY_INV -> drawInventory(c, now)
            OVERLAY_END -> drawEnd(c, now)
        }
        drawAlways(c, now)

        if (animating) postInvalidateOnAnimation()
    }

    /** 无论在地牢还是城镇都显示的东西：音效开关与顶部提示。 */
    private fun drawAlways(c: Canvas, now: Long) {
        panel(c, soundBtn.rect, 97L)
        text(
            c, if (sound.enabled) "声" else "静", soundBtn.rect.centerX(), soundBtn.rect.centerY(),
            dp(14f), Palette.ink, bold = true, align = Paint.Align.CENTER
        )
        val t = tip
        // 主菜单不放浮动提示（会压住卡片和底部说明），删除确认靠按钮文字表达
        if (t != null && now < tipUntil && !atMenu) {
            val w = measure(t, dp(14f)) + dp(40f)
            // 面板打开时顶部会被面板占据，提示放到屏幕最下方，避免压住标题
            val top = if (overlayMode == OVERLAY_NONE) safeT + dp(40f) else vh - safeB - dp(72f)
            tmpRect.set(vw / 2f - w / 2f, top, vw / 2f + w / 2f, top + dp(30f))
            panel(c, tmpRect, 77L)
            text(c, t, tmpRect.centerX(), tmpRect.centerY(), dp(14f), Palette.ink, align = Paint.Align.CENTER)
        }
    }

    private fun renderPos(id: Int, x: Int, y: Int, now: Long): FloatArray {
        val prev = prevPos[id]
        if (prev == null) {
            scratch[0] = x.toFloat()
            scratch[1] = y.toFloat()
            return scratch
        }
        val t = ((now - moveStart) / MOVE_MS).coerceIn(0f, 1f)
        if (t >= 1f) {
            prevPos.remove(id)
            scratch[0] = x.toFloat()
            scratch[1] = y.toFloat()
            return scratch
        }
        animating = true
        val e = 1f - (1f - t) * (1f - t)
        scratch[0] = prev[0] + (x - prev[0]) * e
        scratch[1] = prev[1] + (y - prev[1]) * e
        return scratch
    }

    private fun isWall(x: Int, y: Int): Boolean = !game.map.tile(x, y).passable

    private fun nearExplored(x: Int, y: Int): Boolean {
        for (dy in -1..1) for (dx in -1..1) {
            val xx = x + dx
            val yy = y + dy
            if (game.map.inBounds(xx, yy) && game.explored[yy * game.map.w + xx]) return true
        }
        return false
    }

    private fun drawMap(c: Canvas, ox: Float, oy: Float) {
        val m = game.map
        val x0 = max(0, floor(-ox / tile).toInt() - 1)
        val x1 = min(m.w - 1, ceil((vw - ox) / tile).toInt() + 1)
        val y0 = max(0, floor(-oy / tile).toInt() - 1)
        val y1 = min(m.h - 1, ceil((vh - oy) / tile).toInt() + 1)

        for (y in y0..y1) for (x in x0..x1) {
            val idx = y * m.w + x
            val exploredHere = game.explored[idx]
            val wall = isWall(x, y)
            if (!exploredHere && !(wall && nearExplored(x, y))) continue
            val l = ox + x * tile
            val t = oy + y * tile
            val r = l + tile
            val b = t + tile
            fillPaint.color = if (wall) Palette.rock else Palette.floor
            c.drawRect(l, t, r, b, fillPaint)
            if (!game.visible[idx]) {
                c.drawRect(l, t, r, b, dimPaint)
            } else if (wall) {
                val inset = tile * 0.14f
                Hand.hatch(c, l + inset, t + inset, r - inset, b - inset, sd(x, y), Palette.rockDark, sw * 0.8f, tile * 0.2f)
            } else {
                val h = (x * 73856093) xor (y * 19349663)
                if (h % 5 == 0) {
                    val px = l + tile * (0.25f + (h % 50) / 100f)
                    val py = t + tile * (0.25f + (h % 31) / 62f)
                    Hand.ellipse(c, px, py, tile * 0.09f, tile * 0.05f, sd(x, y), strokeColor = Palette.floorMark, sw = sw * 0.7f, amp = sw * 0.4f)
                }
            }
        }

        // 地板与墙交界处的墨线，这是"手绘地牢"的轮廓
        for (y in y0..y1) for (x in x0..x1) {
            val idx = y * m.w + x
            if (!game.explored[idx] || isWall(x, y)) continue
            val l = ox + x * tile
            val t = oy + y * tile
            val r = l + tile
            val b = t + tile
            val base = sd(x, y)
            val w = sw * 1.3f
            if (isWall(x, y - 1)) Hand.line(c, l, t, r, t, base + 1, Palette.ink, w, sw * 0.6f)
            if (isWall(x, y + 1)) Hand.line(c, l, b, r, b, base + 2, Palette.ink, w, sw * 0.6f)
            if (isWall(x - 1, y)) Hand.line(c, l, t, l, b, base + 3, Palette.ink, w, sw * 0.6f)
            if (isWall(x + 1, y)) Hand.line(c, r, t, r, b, base + 4, Palette.ink, w, sw * 0.6f)
        }
    }

    /** 把坐标和沸腾帧混成种子：静止时稳定，沸腾帧变化时轻微抖动。 */
    private fun sd(x: Int, y: Int): Long = Hand.seed(x.toLong(), y.toLong(), boil.toLong())

    private fun drawObjects(c: Canvas, ox: Float, oy: Float, now: Long) {
        val m = game.map

        for (ex in game.extractions) {
            val idx = ex.y * m.w + ex.x
            if (!game.explored[idx]) continue
            c.save()
            c.translate(ox + (ex.x + 0.5f) * tile, oy + (ex.y + 0.5f) * tile)
            if (!game.visible[idx]) c.scale(1f, 1f)
            Sprites.extraction(c, tile, sd(ex.x, ex.y), sw)
            val label = when (ex.kind) {
                com.srd.core.ExtractionKind.FREE -> "免费"
                com.srd.core.ExtractionKind.PAID -> "${ex.fee}G"
                com.srd.core.ExtractionKind.CONDITION -> "需${ex.need?.let { com.srd.core.Items.byId[it]?.name ?: it }}"
                com.srd.core.ExtractionKind.TIMED -> if (game.turn % 40 < 15) "开放中" else "关闭中"
                com.srd.core.ExtractionKind.ENDING -> "结局"
            }
            text(c, label, 0f, tile * 0.78f, dp(12f), Palette.exit, bold = true, align = Paint.Align.CENTER, outline = true)
            c.restore()
        }

        for (ct in game.containers) {
            val idx = ct.y * m.w + ct.x
            if (!game.explored[idx]) continue
            val cx = ox + (ct.x + 0.5f) * tile
            val cy = oy + (ct.y + 0.5f) * tile
            c.save()
            c.translate(cx, cy)
            Sprites.container(c, ct, tile, sd(ct.x, ct.y), sw)
            c.restore()
            if (game.visible[idx] && !ct.searched && ct.progress > 0) {
                text(c, "${ct.progress}/${ct.turnsNeeded}", cx, cy - tile * 0.62f, dp(13f), Palette.paper, bold = true, align = Paint.Align.CENTER, outline = true)
            }
        }

        for (g in game.ground) {
            val idx = g.y * m.w + g.x
            if (!game.visible[idx]) continue
            Sprites.groundTag(c, g.def, ox + (g.x + 0.62f) * tile, oy + (g.y + 0.62f) * tile, tile * 0.42f, sd(g.x, g.y), sw * 0.8f)
        }

        for (e in game.enemies) {
            val idx = e.y * m.w + e.x
            if (!game.visible[idx]) continue
            val rp = renderPos(e.id, e.x, e.y, now)
            var px = ox + (rp[0] + 0.5f) * tile
            var py = oy + (rp[1] + 0.5f) * tile
            val bump = bumps[e.id]
            if (bump != null) {
                val bt = (now - bump[2]) / BUMP_MS
                if (bt < 1f) {
                    val k = sin(bt * Math.PI.toFloat()) * tile * 0.3f
                    px += bump[0] * k
                    py += bump[1] * k
                    animating = true
                } else bumps.remove(e.id)
            }
            c.save()
            c.translate(px, py)
            Sprites.enemy(c, e, tile, sd(e.x, e.y) + e.id, sw)
            c.restore()
            val fl = flashes[e.id]
            if (fl != null) {
                val ft = (now - fl) / FLASH_MS
                if (ft < 1f) {
                    fillPaint.color = Palette.paperWhite
                    fillPaint.alpha = (170 * (1f - ft)).toInt()
                    c.drawCircle(px, py, tile * 0.34f, fillPaint)
                    fillPaint.alpha = 255
                    animating = true
                } else flashes.remove(e.id)
            }
            if (e.hp < e.maxHp) {
                val bw = tile * 0.7f
                fillPaint.color = Palette.ink
                c.drawRect(px - bw / 2f, py - tile * 0.72f, px + bw / 2f, py - tile * 0.64f, fillPaint)
                fillPaint.color = Palette.hp
                c.drawRect(px - bw / 2f, py - tile * 0.72f, px - bw / 2f + bw * (e.hp.toFloat() / e.maxHp), py - tile * 0.64f, fillPaint)
            }
            if (e.alert > 0) {
                text(c, "!", px + tile * 0.3f, py - tile * 0.5f, dp(20f), Palette.danger, bold = true, align = Paint.Align.CENTER, outline = true)
            }
        }

        val rp = renderPos(0, game.player.x, game.player.y, now)
        var px = ox + (rp[0] + 0.5f) * tile
        var py = oy + (rp[1] + 0.5f) * tile
        val bump = bumps[0]
        if (bump != null) {
            val bt = (now - bump[2]) / BUMP_MS
            if (bt < 1f) {
                val k = sin(bt * Math.PI.toFloat()) * tile * 0.3f
                px += bump[0] * k
                py += bump[1] * k
                animating = true
            } else bumps.remove(0)
        }
        val ch = game.player.channel
        if (ch > 0) {
            val pulse = 1f + 0.05f * sin(now / 90f)
            Hand.ellipse(c, px, py, tile * 0.5f * pulse, tile * 0.5f * pulse, sd(game.player.x, game.player.y) + 5, strokeColor = Palette.exit, sw = sw * 1.6f)
            text(c, "撤离中 $ch", px, py - tile * 0.75f, dp(15f), Palette.exit, bold = true, align = Paint.Align.CENTER, outline = true)
        }
        c.save()
        c.translate(px, py)
        Sprites.player(c, tile, sd(game.player.x, game.player.y), sw)
        c.restore()
    }

    private fun drawPath(c: Canvas, ox: Float, oy: Float) {
        fillPaint.color = Palette.ink
        fillPaint.alpha = 110
        for (cellIdx in pendingPath) {
            val x = cellIdx % game.map.w
            val y = cellIdx / game.map.w
            c.drawCircle(ox + (x + 0.5f) * tile, oy + (y + 0.5f) * tile, tile * 0.08f, fillPaint)
        }
        fillPaint.alpha = 255
    }

    private fun drawFloaters(c: Canvas, ox: Float, oy: Float, now: Long) {
        val it = floaters.iterator()
        while (it.hasNext()) {
            val f = it.next()
            val t = (now - f.start) / FLOATER_MS
            if (t >= 1f) {
                it.remove()
                continue
            }
            animating = true
            val x = ox + (f.x + 0.5f) * tile
            val y = oy + (f.y + 0.2f) * tile - t * tile * 0.7f
            textPaint.alpha = (255 * (1f - t)).toInt()
            text(c, f.text, x, y, tile * f.size, f.color, bold = true, align = Paint.Align.CENTER, outline = true)
            textPaint.alpha = 255
        }
    }

    private fun drawGrain(c: Canvas) {
        if (grainPaint.shader == null) {
            val n = 128
            val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val px = IntArray(n * n)
            val r = Rng(20261128L)
            for (i in px.indices) {
                val a = r.int(16)
                px[i] = if (r.chance(0.5)) (a shl 24) or 0xFFFFFF else (a shl 24)
            }
            bmp.setPixels(px, 0, n, 0, 0, n, n)
            grainPaint.shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        c.drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), grainPaint)
    }

    // ---------------------------------------------------------------- HUD

    private fun panel(c: Canvas, r: RectF, seed: Long, fillColor: Int = Palette.paper) {
        Hand.rect(c, r.left, r.top, r.right, r.bottom, seed, fillColor = fillColor, strokeColor = Palette.ink, sw = sw, amp = sw)
        Hand.rect(c, r.left + sw * 1.4f, r.top + sw * 1.4f, r.right - sw * 0.6f, r.bottom - sw * 0.6f, seed + 99, strokeColor = Palette.inkSoft, sw = sw * 0.45f, amp = sw)
    }

    private fun text(
        c: Canvas, s: String, x: Float, y: Float, sizePx: Float, color: Int,
        bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, outline: Boolean = false
    ) {
        textPaint.textSize = sizePx
        textPaint.typeface = if (bold) boldTf else normalTf
        textPaint.textAlign = align
        val fm = textPaint.fontMetrics
        val base = y - (fm.ascent + fm.descent) / 2f
        val savedAlpha = textPaint.alpha
        if (outline) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeWidth = sizePx * 0.22f
            textPaint.color = Palette.ink
            textPaint.alpha = savedAlpha
            c.drawText(s, x, base, textPaint)
            textPaint.style = Paint.Style.FILL
        }
        textPaint.color = color
        textPaint.alpha = savedAlpha
        c.drawText(s, x, base, textPaint)
    }

    private fun measure(s: String, sizePx: Float, bold: Boolean = false): Float {
        textPaint.textSize = sizePx
        textPaint.typeface = if (bold) boldTf else normalTf
        return textPaint.measureText(s)
    }

    private fun buttonEnabled(key: String): Boolean = when (key) {
        "search" -> game.containerAt(game.player.x, game.player.y)?.let { !it.searched } ?: false
        "extract" -> game.isOnExtraction() && game.player.channel <= 0
        else -> true
    }

    private fun drawButton(c: Canvas, b: Btn, enabled: Boolean, now: Long) {
        val pressed = pressedKey == b.key && enabled
        if (enabled) {
            panel(c, b.rect, 31L + b.key.length, fillColor = if (pressed) Palette.paperShade else Palette.paper)
        } else {
            Hand.rect(c, b.rect.left, b.rect.top, b.rect.right, b.rect.bottom, 31L + b.key.length, fillColor = 0x66000000.toInt(), strokeColor = Palette.inkSoft, sw = sw, amp = sw)
        }
        val label = if (b.key == "extract" && game.player.channel > 0) "撤离中" else b.label
        text(c, label, b.rect.centerX(), b.rect.centerY(), min(dp(17f), b.rect.width() / 4.2f), if (enabled) Palette.ink else Palette.inkSoft, bold = true, align = Paint.Align.CENTER)
        if (pressed) animating = true
    }

    private fun bar(c: Canvas, l: Float, t: Float, r: Float, b: Float, frac: Float, color: Int, label: String) {
        Hand.rect(c, l, t, r, b, 21L, fillColor = Palette.hpBg, strokeColor = Palette.ink, sw = sw * 0.7f, amp = sw * 0.5f)
        val f = frac.coerceIn(0f, 1f)
        if (f > 0f) {
            fillPaint.color = color
            c.drawRect(l + sw, t + sw, l + sw + (r - l - 2 * sw) * f, b - sw, fillPaint)
        }
        text(c, label, l + dp(6f), (t + b) / 2f, dp(12f), Palette.ink, bold = true)
    }

    private fun drawHud(c: Canvas, now: Long) {
        val p = game.player

        val r = tmpRect
        r.set(safeL + dp(10f), safeT + dp(8f), safeL + dp(235f), safeT + dp(74f))
        val statusRect = RectF(r)
        panel(c, statusRect, 11L)
        bar(c, statusRect.left + dp(12f), statusRect.top + dp(11f), statusRect.right - dp(12f), statusRect.top + dp(28f), p.hp.toFloat() / p.maxHp, Palette.hp, "生命 ${p.hp}/${p.maxHp}")
        bar(c, statusRect.left + dp(12f), statusRect.top + dp(37f), statusRect.right - dp(12f), statusRect.top + dp(54f), p.satiety / 100f, Palette.satiety, "饱食 ${p.satiety}")

        var tx = statusRect.right + dp(8f)
        val tags = ArrayList<String>()
        if (p.bleedTurns > 0) tags.add("流血")
        if (p.hunger > 0) tags.add("饥饿 " + "I".repeat(p.hunger))
        for (t in tags) {
            val w = measure(t, dp(13f), true) + dp(12f)
            r.set(tx, statusRect.top + dp(8f), tx + w, statusRect.top + dp(30f))
            Hand.rect(c, r.left, r.top, r.right, r.bottom, 61L + t.length, fillColor = Palette.paper, strokeColor = Palette.hp, sw = sw * 0.8f, amp = sw)
            text(c, t, r.centerX(), r.centerY(), dp(13f), Palette.hp, bold = true, align = Paint.Align.CENTER)
            tx += w + dp(6f)
        }

        run {
            val s = "攻 ${p.atk} · 护 ${p.armor}" + (if (p.pen > 0) " · 破甲 ${p.pen}" else "")
            val w = measure(s, dp(13f), true) + dp(12f)
            r.set(tx, statusRect.top + dp(8f), tx + w, statusRect.top + dp(30f))
            Hand.rect(c, r.left, r.top, r.right, r.bottom, 71L, fillColor = Palette.paper, strokeColor = Palette.ink, sw = sw * 0.8f, amp = sw)
            text(c, s, r.centerX(), r.centerY(), dp(13f), Palette.ink, bold = true, align = Paint.Align.CENTER)
        }

        val turnColor = if (game.collapseWarn > 0) Palette.hp else Palette.paper
        text(c, "第 ${game.depth} 层 · 回合 ${game.turn} / ${game.turnBudget}", vw / 2f, safeT + dp(20f), dp(15f), turnColor, bold = true, align = Paint.Align.CENTER, outline = true)
        if (game.collapseWarn > 0) {
            text(c, "坍塌中！还剩 ${11 - game.collapseWarn} 回合撤离", vw / 2f, safeT + dp(42f), dp(15f), Palette.hp, bold = true, align = Paint.Align.CENTER, outline = true)
        } else if (game.turn >= game.turnBudget - 30) {
            text(c, "地牢即将开始坍塌", vw / 2f, safeT + dp(42f), dp(13f), Palette.satiety, bold = true, align = Paint.Align.CENTER, outline = true)
        }

        val inv = p.inventory
        val bag = "背包 ${inv.usedCells}/${inv.capacity} 格 · ${inv.totalValue} G · 情报 ${game.intel}"
        text(c, bag, vw - safeR - dp(12f), safeT + dp(20f), dp(13f), Palette.paper, align = Paint.Align.RIGHT, outline = true)

        for (b in buttons) drawButton(c, b, buttonEnabled(b.key), now)

        // 消息：左下角的纸条
        val n = min(msgs.size, 5)
        val lineH = dp(21f)
        var y = vh - safeB - dp(10f) - lineH * (n - 1)
        for (i in 0 until n) {
            val s = msgs[msgs.size - n + i]
            val w = min(measure(s, dp(13f)), vw * 0.55f)
            r.set(safeL + dp(10f), y - lineH / 2f, safeL + dp(10f) + w + dp(12f), y + lineH / 2f - dp(2f))
            fillPaint.color = Palette.paper
            fillPaint.alpha = 225
            c.drawRect(r, fillPaint)
            fillPaint.alpha = 255
            text(c, s, r.left + dp(6f), r.centerY(), dp(13f), Palette.ink)
            y += lineH
        }
    }

    // ---------------------------------------------------------------- 背包界面

    private fun drawInventory(c: Canvas, now: Long) {
        c.drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), scrimPaint)
        panel(c, invPanel, 41L)
        val inv = game.player.inventory
        text(c, "背包", invPanel.left + dp(14f), invPanel.top + dp(14f), dp(17f), Palette.ink, bold = true)
        text(c, "已用 ${inv.usedCells}/${inv.capacity} 格 · 价值 ${inv.totalValue} G", invPanel.right - dp(14f), invPanel.top + dp(14f), dp(13f), Palette.inkSoft, align = Paint.Align.RIGHT)

        for (y in 0 until inv.h) for (x in 0 until inv.w) {
            val l = invGridL + x * invCell
            val t = invGridT + y * invCell
            Hand.rect(c, l, t, l + invCell, t + invCell, 100L + y * inv.w + x, fillColor = Palette.paperWhite, strokeColor = Palette.inkSoft, sw = sw * 0.6f, amp = sw * 0.5f)
        }
        for (e in inv.entries()) {
            val x = e.cell % inv.w
            val y = e.cell / inv.w
            val l = invGridL + x * invCell + dp(2f)
            val t = invGridT + y * invCell + dp(2f)
            val r = l + e.def.w * invCell - dp(4f)
            val b = t + e.def.h * invCell - dp(4f)
            val col = Palette.rarity(e.def.rarity)
            val selected = selItem == e.cell
            Hand.rect(c, l, t, r, b, 200L + e.cell, fillColor = Palette.paper, strokeColor = col, sw = if (selected) sw * 2.4f else sw * 1.2f)
            Sprites.itemIcon(c, e.def, (l + r) / 2f, (t + b) / 2f, min(r - l, b - t) * 0.72f, 300L + e.cell, sw)
        }

        val sel = selItem?.let { inv.itemAt(it) }
        if (sel == null && selItem != null) selItem = null
        val wp = game.player.weapon
        val ar = game.player.armorItem
        text(c, "武器：" + (wp?.let { "${it.name}（${it.statLine}）" } ?: "赤手空拳"), infoL, invGridT - dp(8f), dp(12f), Palette.inkSoft)
        text(c, "护甲：" + (ar?.let { "${it.name}（${it.statLine}）" } ?: "布衣"), infoL, invGridT + dp(10f), dp(12f), Palette.inkSoft)
        var y = invGridT + dp(34f)
        if (sel == null) {
            text(c, "点选一件物品查看。", infoL, y, dp(15f), Palette.ink, bold = true)
            y += dp(28f)
            y = wrap(c, "丢弃不消耗回合。使用会消耗一回合，敌人会趁机行动。背包放不下的东西会掉在地上。", infoL, y, infoR - infoL, dp(13f), Palette.inkSoft, dp(20f))
        } else {
            text(c, sel.name, infoL, y, dp(21f), Palette.rarity(sel.rarity), bold = true)
            y += dp(32f)
            text(c, "${Palette.rarityLabel(sel.rarity)} · 占 ${sel.w}×${sel.h} 格 · ${sel.value} G", infoL, y, dp(13f), Palette.inkSoft)
            y += dp(26f)
            y = wrap(c, sel.desc, infoL, y, infoR - infoL, dp(14f), Palette.ink, dp(21f))
            y += dp(6f)
            val use = when (sel.kind) {
                ItemKind.RATION -> "食用：饱食度 +${sel.satiety}" + if (sel.heal > 0) "，生命 +${sel.heal}" else ""
                ItemKind.MED -> (if (sel.heal > 0) "使用：生命 +${sel.heal}" else "") + if (sel.cureBleed) " 止血。" else ""
                ItemKind.LOOT -> "战利品：带出去卖钱。"
                ItemKind.EQUIP -> "装上后：${sel.statLine}"
            }
            y = wrap(c, use, infoL, y, infoR - infoL, dp(13f), Palette.inkSoft, dp(20f))
        }
        invButtons[0].label = if (sel?.kind == ItemKind.EQUIP) "装备" else "使用"
        for (b in invButtons) {
            val en = when (b.key) {
                "use", "drop" -> sel != null && sel.kind != ItemKind.LOOT
                "unw" -> game.player.weapon != null
                "una" -> game.player.armorItem != null
                else -> true
            }
            drawButton(c, b, en, now)
        }
    }

    private fun wrap(c: Canvas, s: String, x: Float, y: Float, maxWidth: Float, size: Float, color: Int, lineH: Float): Float {
        var line = StringBuilder()
        var yy = y
        for (ch in s) {
            line.append(ch)
            if (measure(line.toString(), size) > maxWidth || ch == '\n') {
                if (ch != '\n') line.deleteCharAt(line.length - 1)
                text(c, line.toString(), x, yy, size, color)
                yy += lineH
                line = StringBuilder()
                if (ch != '\n') line.append(ch)
            }
        }
        if (line.isNotEmpty()) {
            text(c, line.toString(), x, yy, size, color)
            yy += lineH
        }
        return yy
    }

    // ---------------------------------------------------------------- 结算界面

    private fun grouped(items: List<com.srd.core.ItemDef>): String {
        val counts = LinkedHashMap<String, Int>()
        for (i in items) counts[i.name] = (counts[i.name] ?: 0) + 1
        return if (counts.isEmpty()) "（什么都没有）"
        else counts.entries.joinToString("、") { if (it.value > 1) "${it.key} ×${it.value}" else it.key }
    }

    private fun drawEnd(c: Canvas, now: Long) {
        c.drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), scrimPaint)
        panel(c, endPanel, 51L)
        val win = game.status == Status.EXTRACTED
        val items = if (win) game.extractedItems else game.lostItems
        val value = items.sumOf { it.value }
        text(c, if (win) "撤离成功" else "你死了", endPanel.centerX(), endPanel.top + dp(36f), dp(32f), if (win) Palette.exit else Palette.hp, bold = true, align = Paint.Align.CENTER)

        val left = endPanel.left + dp(22f)
        val maxW = endPanel.width() - dp(44f)
        var y = endPanel.top + dp(76f)
        if (win) {
            y = wrap(c, "你带着 ${items.size} 件物品回到地面，总价值 ${value} G。", left, y, maxW, dp(16f), Palette.ink, dp(24f))
            y += dp(8f)
            y = wrap(c, grouped(items), left, y, maxW, dp(14f), Palette.inkSoft, dp(22f))
        } else {
            y = wrap(c, "死因：${game.endReason}", left, y, maxW, dp(16f), Palette.ink, dp(24f))
            y += dp(6f)
            y = wrap(c, "身上的东西全丢在了下面：${items.size} 件，价值 ${value} G。", left, y, maxW, dp(15f), Palette.hp, dp(23f))
            y = wrap(c, grouped(items), left, y, maxW, dp(14f), Palette.inkSoft, dp(22f))
            y += dp(8f)
            y = wrap(c, "保留：情报 ${game.intel}。情报不会因为死亡丢失。", left, y, maxW, dp(14f), Palette.exit, dp(22f))
        }
        y = max(y + dp(8f), againBtn.rect.top - dp(54f))
        text(c, "回合 ${game.turn} · 击杀 ${game.kills} · 搜索 ${game.searches} · 情报 ${game.intel}", left, y, dp(13f), Palette.inkSoft)
        againBtn.label = "回到城镇"
        drawButton(c, againBtn, true, now)
    }

    // ---------------------------------------------------------------- 城镇与仓库

    private fun stashCellAt(x: Float, y: Float): Int? {
        val s = profile.stash
        val gx = floor((x - townGridL) / townCell).toInt()
        val gy = floor((y - townGridT) / townCell).toInt()
        if (gx < 0 || gy < 0 || gx >= s.w || gy >= s.h) return null
        return gy * s.w + gx
    }

    /** 一局结束回到城镇：撤离带出的东西进仓库并立刻存盘。 */
    private fun goHome() {
        settleRunIfNeeded()
        val r = lastSettlement ?: Profile.Settlement(0, 0, 0)
        overlayMode = OVERLAY_TOWN
        townDialog = false
        townTargetNpc = null
        townPath.clear()
        selStash = null
        marked.clear()
        refreshSaveStamp()
        slotSummaries = (1..Store.SLOT_COUNT).map { store.summary(it) }
        showTip(
            if (game.status == Status.EXTRACTED) {
                "${r.stored} 件物品已存入仓库" +
                    (if (r.sold > 0) "；仓库满了，${r.sold} 件按半价卖出得 ${r.goldGained} G" else "")
            } else {
                "什么都没能带回来。情报 +${game.intel}"
            }
        )
    }

    /** 从城镇下潜：扣门票，把标记的物品从仓库带进下一局的背包。 */
    private fun dive() {
        val defs = marked.sorted().mapNotNull { profile.stash.itemAt(it) }
        val bag = Inventory(game.player.inventory.w, game.player.inventory.h)
        for (d in defs) {
            if (!bag.add(d)) {
                showTip("背包只有 6×4 格，带不下这么多东西。")
                return
            }
        }

        val price = profile.ticketPrice(pickDepth, pickTier)
        if (profile.gold < price) {
            showTip("金币不够：$pickDepth 层${pickTier.label}档要 $price G。普通档免费，可以先走普通档。")
            return
        }
        // 第一次下潜且两手空空时送一份补给，跟门票无关
        val starter = profile.runs == 0 && profile.stash.usedCells == 0 && defs.isEmpty()
        if (price > 0) profile.gold -= price
        profile.runs++
        for (cellIdx in marked) profile.stash.remove(cellIdx)
        store.saveProfile(slot, profile)

        val bonus = profile.takeStreakBonus()
        if (bonus.isNotEmpty()) store.saveProfile(slot, profile)
        selStash = null
        marked.clear()
        restart(newSeed(), (if (starter) Profile.starterKit() else defs) + bonus, pickDepth, pickTier, price)
        when {
            bonus.isNotEmpty() -> showTip("连败补助：行会额外给了 3 份干粮。")
            starter -> showTip("行会送了你 3 份面包和 2 卷绷带。")
            price == 0 -> showTip("普通档下潜：免费，但这一趟收获会少一些。")
            else -> showTip("第 $pickDepth 层${pickTier.label}档，门票 $price G。")
        }
    }

    /** 主菜单：三个存档槽。启动先到这里，选槽后才进城镇或局内。 */
    private fun drawMenu(c: Canvas, now: Long) {
        c.drawColor(Palette.bg)
        val cx = vw / 2f
        text(c, "灯　堡", cx, safeT + dp(44f), dp(38f), Palette.paper, bold = true, align = Paint.Align.CENTER, outline = true)
        text(
            c, "2DSRD · 地牢搜打撤", cx, safeT + dp(72f), dp(15f), Palette.paperShade,
            align = Paint.Align.CENTER, outline = true
        )

        if (confirmDeleteSlot >= 0 && SystemClock.uptimeMillis() > confirmDeleteUntil) confirmDeleteSlot = -1
        val gap = dp(16f)
        val availL = safeL + dp(24f)
        // 右下角留给音效开关，卡片不要压上去
        val availR = vw - safeR - dp(58f)
        val cardW = min(dp(300f), (availR - availL - gap * 2) / 3f)
        val total = cardW * Store.SLOT_COUNT + gap * (Store.SLOT_COUNT - 1)
        val top = safeT + dp(96f)
        val cardH = min(dp(268f), vh - top - safeB - dp(56f))
        var x = (availL + availR) / 2f - total / 2f

        for (i in 0 until Store.SLOT_COUNT) {
            val r = menuCards[i]
            r.set(x, top, x + cardW, top + cardH)
            x += cardW + gap
            val s = slotSummaries.getOrNull(i) ?: SlotSummary(i + 1, false)
            val filled = s.exists
            panel(c, r, 300L + i * 7, fillColor = if (filled) Palette.paper else Palette.paperShade)
            val l = r.left + dp(14f)
            text(c, "存档 ${i + 1}", l, r.top + dp(16f), dp(19f), Palette.ink, bold = true)

            if (!filled) {
                text(c, "空", r.centerX(), r.centerY() - dp(10f), dp(22f), Palette.inkSoft, bold = true, align = Paint.Align.CENTER)
                text(c, "点击开始新游戏", r.centerX(), r.centerY() + dp(20f), dp(14f), Palette.inkSoft, align = Paint.Align.CENTER)
            } else {
                var y = r.top + dp(50f)
                val lh = dp(24f)
                text(c, "金币 ${s.gold} G", l, y, dp(15f), Palette.ink, bold = true)
                y += lh
                text(c, "情报 ${s.intel}", l, y, dp(14f), Palette.inkSoft)
                y += lh
                text(c, "最深 第 ${max(1, s.bestDepth)} 层", l, y, dp(14f), Palette.inkSoft)
                y += lh
                text(c, "下潜 ${s.runs} · 撤离 ${s.extracts} · 死亡 ${s.deaths}", l, y, dp(13f), Palette.inkSoft)
                y += lh
                val mode = when (s.saveMode) {
                    Store.MODE_MANUAL -> "手动"
                    Store.MODE_AUTO -> "自动"
                    else -> ""
                }
                val stamp = "最后保存 ${fmtTime(s.savedAt)}" + if (mode.isEmpty()) "" else " · $mode"
                text(c, stamp, l, y, dp(12f), Palette.inkSoft)
                y += lh
                if (s.manualAt > 0 && s.manualAt != s.savedAt) {
                    text(c, "手动存档 ${fmtTime(s.manualAt)}", l, y, dp(12f), Palette.exit)
                    y += lh
                }
                if (s.hasRun) {
                    text(c, "有一局没打完，点击继续", l, y + dp(2f), dp(13f), Palette.exit, bold = true)
                }
                val db = menuDeleteBtns[i]
                db.label = if (confirmDeleteSlot == i) "确认删除" else "删除"
                db.rect.set(r.right - dp(74f), r.bottom - dp(40f), r.right - dp(12f), r.bottom - dp(12f))
                drawButton(c, db, true, now)
            }
        }

        text(
            c, "点击卡片进入存档 · 删除要点两次", cx, vh - safeB - dp(16f), dp(13f), Palette.paperShade,
            align = Paint.Align.CENTER, outline = true
        )
    }

    /** 城镇场景：可走动的街道与建筑，NPC 站在各自门口。 */
    private fun drawTown(c: Canvas, now: Long) {
        drawTownScene(c, now)
        if (!townDialog) return
        c.drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), scrimPaint)
        drawTownDialog(c, now)
    }

    private fun townCellAt(x: Float, y: Float): Pair<Int, Int>? {
        val cx = floor((x - townOx) / townTile).toInt()
        val cy = floor((y - townOy) / townTile).toInt()
        return if (cx in 0 until Town.W && cy in 0 until Town.H) cx to cy else null
    }

    private fun drawTownScene(c: Canvas, now: Long) {
        fillPaint.color = Palette.paperShade
        c.drawRect(0f, 0f, vw.toFloat(), vh.toFloat(), fillPaint)

        // 地面：棋盘格石板，手绘线
        for (y in 0 until Town.H) for (x in 0 until Town.W) {
            val l = townOx + x * townTile
            val t = townOy + y * townTile
            val col = if ((x + y) % 2 == 0) Palette.paper else Palette.paperShade
            Hand.rect(c, l, t, l + townTile, t + townTile, 100L + y * Town.W + x, fillColor = col, sw = 0f, amp = sw * 0.5f)
            if ((x * 3 + y * 5) % 7 == 0) {
                Hand.line(c, l + townTile * 0.25f, t + townTile * 0.7f, l + townTile * 0.65f, t + townTile * 0.72f, 200L + y * Town.W + x, Palette.floorMark, sw * 0.5f, sw * 0.4f)
            }
        }

        // 建筑：墙体 + 屋顶排线 + 招牌
        for ((i, b) in Town.buildings.withIndex()) {
            val l = townOx + b.x * townTile
            val t = townOy + b.y * townTile
            val r = l + b.w * townTile
            val bm = t + b.h * townTile
            Hand.rect(c, l, t, r, bm, 300L + i, fillColor = Palette.paperWhite, strokeColor = Palette.ink, sw = sw * 1.3f, amp = sw)
            Hand.hatch(c, l + sw, t + sw, r - sw, t + townTile * 0.9f, 310L + i, Palette.floorMark, sw * 0.6f, townTile * 0.22f)
            // 门
            val dl = townOx + b.doorX * townTile + townTile * 0.15f
            val dt = townOy + (b.y + b.h) * townTile - townTile * 0.9f
            Hand.rect(c, dl, dt, dl + townTile * 0.7f, dt + townTile * 0.86f, 320L + i, fillColor = Palette.woodDark, strokeColor = Palette.ink, sw = sw)
            Hand.ellipse(c, dl + townTile * 0.56f, dt + townTile * 0.46f, sw * 1.2f, sw * 1.2f, 321L + i, fillColor = Palette.glow)
            text(c, b.label, (l + r) / 2f, t + townTile * 0.52f, dp(15f), Palette.ink, bold = true, align = Paint.Align.CENTER)
        }

        // 走路的点：还没走完的路
        for ((i, cell) in townPath.withIndex()) {
            if (i > 12) break
            val px = townOx + (cell % Town.W + 0.5f) * townTile
            val py = townOy + (cell / Town.W + 0.5f) * townTile
            Hand.ellipse(c, px, py, sw * 1.6f, sw * 1.6f, 330L + i, fillColor = Palette.accent)
        }

        // NPC：站在门口，头顶名牌
        for (n in Town.npcs) {
            val px = townOx + (n.x + 0.5f) * townTile
            val py = townOy + (n.y + 0.62f) * townTile
            c.save()
            c.translate(px, py)
            Sprites.npc(c, n.kind, townTile * 1.15f, Hand.seed(n.id.toLong(), boil.toLong()), sw)
            c.restore()
            val nameY = py - townTile * 0.72f
            val labelW = textPaint.measureText(n.name) + dp(16f)
            Hand.rect(c, px - labelW / 2f, nameY - dp(15f), px + labelW / 2f, nameY + dp(5f), 340L + n.id, fillColor = Palette.paperWhite, strokeColor = Palette.ink, sw = sw * 0.8f, amp = sw * 0.6f)
            text(c, n.name, px, nameY - dp(4f), dp(13f), Palette.ink, bold = true, align = Paint.Align.CENTER)
        }

        // 玩家：用和地牢里同一个角色
        val pos = townRenderPos(now)
        c.save()
        c.translate(pos[0], pos[1])
        Sprites.player(c, townTile * 1.15f, Hand.seed(9L, boil.toLong()), sw)
        c.restore()

        // 场景信息条
        val strip = RectF(safeL + dp(10f), safeT + dp(8f), safeL + dp(360f), safeT + dp(80f))
        panel(c, strip, 88L)
        text(c, "灯堡 · 拾荒者行会", strip.left + dp(12f), strip.top + dp(19f), dp(17f), Palette.ink, bold = true)
        text(c, "金币 ${profile.gold} G · 情报 ${profile.intel} · 下潜 ${profile.runs} 次", strip.left + dp(12f), strip.top + dp(42f), dp(13f), Palette.inkSoft)
        val saveMode = when (lastSaveMode) {
            Store.MODE_MANUAL -> "手动"
            Store.MODE_AUTO -> "自动"
            else -> ""
        }
        val saveLine = "存档 $slot · ${fmtTime(lastSaveAt)}" + if (saveMode.isEmpty()) "" else " · $saveMode"
        text(c, saveLine, strip.left + dp(12f), strip.top + dp(62f), dp(12f), Palette.inkSoft)
        val hint = "点击地面走动，走到 NPC 身边点他交谈"
        val hw = measure(hint, dp(14f), true) + dp(24f)
        val hr = RectF(vw / 2f - hw / 2f, vh - safeB - dp(42f), vw / 2f + hw / 2f, vh - safeB - dp(8f))
        panel(c, hr, 89L)
        text(c, hint, hr.centerX(), hr.centerY(), dp(14f), Palette.ink, bold = true, align = Paint.Align.CENTER)
        drawButton(c, saveBtn, true, now)
        drawButton(c, menuBtn, true, now)
        drawButton(c, logBtn, true, now)
    }

    private fun townRenderPos(now: Long): FloatArray {
        val prevX = townOx + (townPrevX + 0.5f) * townTile
        val prevY = townOy + (townPrevY + 0.5f) * townTile
        val x = townOx + (townX + 0.5f) * townTile
        val y = townOy + (townY + 0.5f) * townTile
        val f = ((now - townMoveStart).toFloat() / MOVE_MS).coerceIn(0f, 1f)
        return floatArrayOf(prevX + (x - prevX) * f, prevY + (y - prevY) * f)
    }

    private fun drawTownDialog(c: Canvas, now: Long) {
        panel(c, townPanel, 81L)
        val m = dp(14f)

        val who = Town.npcs.firstOrNull { it.id == townTargetNpc }
        text(c, if (who == null) "灯堡 · 拾荒者行会" else who.name, townPanel.left + m, townPanel.top + m, dp(20f), Palette.ink, bold = true)
        text(
            c, "金币 ${profile.gold} G   ·   情报 ${profile.intel}",
            closeTownBtn.rect.left - dp(10f), townPanel.top + m, dp(16f), Palette.ink, bold = true, align = Paint.Align.RIGHT
        )
        drawButton(c, closeTownBtn, true, now)
        if (who != null) {
            text(c, who.role, townPanel.left + m, townPanel.top + m + dp(26f), dp(12f), Palette.inkSoft)
        }
        for ((i, b) in tabButtons.withIndex()) {
            val on = townTab == i
            Hand.rect(c, b.rect.left, b.rect.top, b.rect.right, b.rect.bottom, 850L + i, fillColor = if (on) Palette.accent else Palette.paperWhite, strokeColor = Palette.ink, sw = sw, amp = sw)
            text(c, b.label, b.rect.centerX(), b.rect.centerY(), dp(15f), if (on) Palette.paperWhite else Palette.ink, bold = true, align = Paint.Align.CENTER)
        }

        when (townTab) {
            1 -> drawCraftTab(c)
            2 -> drawTrainTab(c, now)
            3 -> drawDiveTab(c, now)
            else -> drawStashTab(c, now)
        }
        drawButton(c, logBtn, true, now)
    }

    /** 页签 0：仓库与补给商店。 */
    private fun drawStashTab(c: Canvas, now: Long) {
        val s = profile.stash

        // 仓库网格
        text(c, "仓库  ${s.usedCells}/${s.capacity} 格", townGridL, townGridT - dp(14f), dp(14f), Palette.ink, bold = true)
        for (y in 0 until s.h) for (x in 0 until s.w) {
            val l = townGridL + x * townCell
            val t = townGridT + y * townCell
            Hand.rect(c, l, t, l + townCell, t + townCell, 400L + y * s.w + x, fillColor = Palette.paperWhite, strokeColor = Palette.inkSoft, sw = sw * 0.5f, amp = sw * 0.4f)
        }
        val sel = selStash?.let { s.itemAt(it) }
        if (sel == null && selStash != null) selStash = null
        for (e in s.entries()) {
            val x = e.cell % s.w
            val y = e.cell / s.w
            val l = townGridL + x * townCell + dp(1.5f)
            val t = townGridT + y * townCell + dp(1.5f)
            val r = l + e.def.w * townCell - dp(3f)
            val b = t + e.def.h * townCell - dp(3f)
            val isSel = selStash == e.cell
            val isMarked = e.cell in marked
            Hand.rect(
                c, l, t, r, b, 500L + e.cell,
                fillColor = if (isMarked) 0x33_3F7F8C else Palette.paper,
                strokeColor = if (isMarked) Palette.accent else Palette.rarity(e.def.rarity),
                sw = if (isSel || isMarked) sw * 1.8f else sw
            )
            if (isSel) {
                Hand.rect(c, l - dp(3f), t - dp(3f), r + dp(3f), b + dp(3f), 600L + e.cell, strokeColor = Palette.ink, sw = sw * 0.8f, amp = sw * 0.5f)
            }
            Sprites.itemIcon(c, e.def, (l + r) / 2f, (t + b) / 2f, min(r - l, b - t) * 0.72f, 700L + e.cell, sw)
        }

        // 右侧左半：选中物品的信息与操作
        val half = (townInfoR - townInfoL) * 0.5f
        val infoR = townInfoL + half - dp(10f)
        val iw = infoR - townInfoL
        var y = townGridT - dp(14f) + dp(7f)
        text(
            c, if (sel == null) "物品" else sel.name, townInfoL, y, dp(19f),
            if (sel == null) Palette.ink else Palette.rarity(sel.rarity), bold = true
        )
        y += dp(30f)
        if (sel == null) {
            y = wrap(
                c, "点选一件物品。标记为“带上”的物品会进入下一局的背包。撤离成功，背包里的东西回到仓库；死在地牢里，身上的一切都会留在下面。",
                townInfoL, y, iw, dp(14f), Palette.inkSoft, dp(21f)
            )
        } else {
            val g = profile.sellPrice(sel)
            text(c, "${Palette.rarityLabel(sel.rarity)} · 占 ${sel.w}×${sel.h} 格 · 可卖 ${g} G", townInfoL, y, dp(13f), Palette.inkSoft)
            y += dp(24f)
            y = wrap(c, sel.desc, townInfoL, y, iw, dp(14f), Palette.ink, dp(21f))
            y += dp(4f)
            text(
                c, if (selStash?.let { it in marked } == true) "已标记：会带进下一局" else "未标记：留在仓库",
                townInfoL, y, dp(13f), Palette.accent, bold = true
            )
        }
        for (b in townItemButtons) drawButton(c, b, sel != null, now)

        // 右侧右半：补给商店与战绩
        text(c, "补给（原价购买）", townShopL, townGridT - dp(14f), dp(14f), Palette.ink, bold = true)
        for (b in shopButtons) {
            val id = b.key.removePrefix("buy_")
            val can = profile.gold >= Items.get(id).value && s.usedCells < s.capacity
            drawButton(c, b, can, now)
        }
        var sy = townGridT + shopButtons.size * dp(39f) + dp(14f)
        text(c, "下潜 ${profile.runs} 次 · 撤离 ${profile.extracts} 次 · 死亡 ${profile.deaths} 次", townShopL, sy, dp(13f), Palette.inkSoft)
        sy += dp(22f)
        val protect = when {
            profile.runs < 5 || profile.bestDepth == 0 -> "新手保护：死亡返还一半门票"
            profile.lossStreak >= 3 -> "连败补助：下一局送 3 份干粮"
            profile.lossStreak > 0 -> "连败 ${profile.lossStreak}/3：再死 ${3 - profile.lossStreak} 次触发补助"
            else -> " "
        }
        text(c, protect, townShopL, sy, dp(13f), Palette.exit)
        sy += dp(22f)
        val hint = if (profile.unlockedDepth < 5) {
            "在第 ${profile.unlockedDepth} 层撤离成功，就能下到第 ${profile.unlockedDepth + 1} 层"
        } else {
            "最深的地层已经全部解锁"
        }
        text(c, hint, townShopL, sy, dp(13f), Palette.accent)
    }

    /** 下潜页：选层数和档位、看门票、整备、下潜。 */
    private fun drawDiveTab(c: Canvas, now: Long) {
        val left = townPanel.left + dp(14f)
        val top = townPanel.top + dp(72f)
        text(c, "守井人：选好地层和档位，带好补给，井口就在下面。", left, top, dp(15f), Palette.inkSoft)

        val depthY = top + dp(36f)
        for (b in depthButtons) drawButton(c, b, true, now)
        text(c, "第 $pickDepth 层", left + dp(106f), depthY + dp(23f), dp(22f), Palette.ink, bold = true, align = Paint.Align.CENTER)
        val markedCells = marked.sumOf { cellIdx -> profile.stash.itemAt(cellIdx)?.let { it.w * it.h } ?: 0 }
        text(c, "带上 $markedCells / 24 格", left + dp(200f), depthY + dp(23f), dp(14f), Palette.ink, bold = true)

        for (i in RaidTier.values().indices) {
            val t = RaidTier.values()[i]
            val p = profile.ticketPrice(pickDepth, t)
            tierButtons[i].label = (if (t == pickTier) "> " else "  ") +
                t.label + " " + (if (p == 0) "免费" else "${p}G")
            drawButton(c, tierButtons[i], true, now)
        }

        val price = profile.ticketPrice(pickDepth, pickTier)
        var y = tierButtons[0].rect.bottom + dp(22f)
        y = wrap(
            c, "当前：${pickTier.label} —— ${pickTier.desc}", left, y,
            townPanel.width() - dp(28f), dp(14f), Palette.accent, dp(21f)
        )
        y = wrap(
            c, if (price == 0) "这一档不花金币。" else "门票 $price G，下潜时扣除；金币不够就换普通档。",
            left, y + dp(5f), townPanel.width() - dp(28f), dp(13f), Palette.inkSoft, dp(20f)
        )
        val hint = if (profile.unlockedDepth < 5) {
            "在第 ${profile.unlockedDepth} 层撤离成功，就能下到第 ${profile.unlockedDepth + 1} 层"
        } else "最深的地层已经全部解锁"
        y = wrap(c, hint, left, y + dp(6f), townPanel.width() - dp(28f), dp(14f), Palette.accent, dp(21f))
        val protect = when {
            profile.runs == 0 && profile.stash.usedCells == 0 && pickTier == RaidTier.NORMAL ->
                "行会补助：第一次下潜送 3 份面包和 2 卷绷带"
            profile.runs < 5 || profile.bestDepth == 0 -> "新手保护：死亡返还一半实际门票（普通档免费，不返还）"
            profile.lossStreak >= 3 -> "连败补助：下一局送 3 份干粮"
            profile.lossStreak > 0 -> "连败 ${profile.lossStreak}/3：再死 ${3 - profile.lossStreak} 次触发补助"
            else -> " "
        }
        wrap(c, protect, left, y + dp(6f), townPanel.width() - dp(28f), dp(14f), Palette.exit, dp(21f))

        drawButton(c, diveBtn, true, now)
    }

    private fun effectText(def: ItemDef): String {
        val parts = ArrayList<String>()
        if (def.satiety > 0) parts.add("饱食度 +${def.satiety}")
        if (def.heal > 0) parts.add("生命 +${def.heal}")
        if (def.cureBleed) parts.add("止血")
        return if (parts.isEmpty()) def.statLine else parts.joinToString(" · ")
    }

    /** 页签 1：合成。点一张卡片就做这条配方。 */
    private fun drawCraftTab(c: Canvas) {
        val m = dp(14f)
        text(
            c, "把仓库里的材料交给铁匠和医生。点一下卡片就合成；缺的材料用红色标出来。",
            townPanel.left + m, townPanel.top + dp(56f), dp(14f), Palette.inkSoft
        )
        for ((i, recipe) in Recipes.ALL.withIndex()) {
            val r = recipeRects[i]
            val product = recipe.productDef()
            val ok = profile.canCraft(recipe)
            Hand.rect(
                c, r.left, r.top, r.right, r.bottom, 900L + i,
                fillColor = if (ok) Palette.paperWhite else Palette.paper,
                strokeColor = if (ok) Palette.rarity(product.rarity) else Palette.inkSoft,
                sw = if (ok) sw * 1.4f else sw, amp = sw
            )
            Sprites.itemIcon(c, product, r.left + dp(24f), r.centerY(), dp(30f), 950L + i, sw)
            val nameX = r.left + dp(46f)
            text(c, product.name, nameX, r.top + dp(12f), dp(15f), Palette.rarity(product.rarity), bold = true)
            val effect = if (product.kind == ItemKind.EQUIP) product.statLine else effectText(product)
            text(c, effect, nameX + measure(product.name, dp(15f), true) + dp(10f), r.top + dp(12f), dp(12f), Palette.inkSoft)
            var x = nameX
            for ((id, n) in recipe.materials) {
                val have = profile.stashCount(id)
                val s = "${Items.get(id).name} ${min(have, n)}/$n"
                text(c, s, x, r.top + dp(29f), dp(12f), if (have >= n) Palette.exit else Palette.hp)
                x += measure(s, dp(12f)) + dp(10f)
            }
            text(c, if (ok) "可以合成" else "材料不足", r.right - dp(10f), r.centerY(), dp(13f), if (ok) Palette.accent else Palette.inkSoft, bold = true, align = Paint.Align.RIGHT)
        }
    }

    /** 页签 2：训练。花情报换永久属性，情报死亡也不丢。 */
    private fun drawTrainTab(c: Canvas, now: Long) {
        val m = dp(14f)
        text(
            c, "情报就算死在地牢里也不会丢，所以每一局都在让你变强。",
            trainListL, townPanel.top + dp(56f), dp(14f), Palette.inkSoft
        )
        for (i in Training.NAMES.indices) {
            val b = trainButtons[i]
            val level = profile.train[i]
            val cost = Training.nextCost(i, level)
            Hand.rect(c, trainListL, b.rect.top - dp(2f), trainListR, b.rect.bottom + dp(2f), 980L + i, fillColor = Palette.paperWhite, strokeColor = Palette.inkSoft, sw = sw * 0.7f, amp = sw * 0.6f)
            val y = b.rect.centerY()
            text(c, Training.NAMES[i], trainListL + dp(14f), y, dp(17f), Palette.ink, bold = true)
            text(c, "等级 $level / ${Training.MAX[i]}", trainListL + dp(94f), y, dp(14f), Palette.inkSoft)
            text(c, Training.EFFECTS[i], trainListL + dp(250f), y, dp(14f), Palette.ink)
            val costText = if (cost < 0) "已满级" else "下一级 $cost 情报（现有 ${profile.intel}）"
            text(c, costText, b.rect.left - dp(14f), y, dp(13f), if (cost in 0..profile.intel) Palette.accent else Palette.inkSoft, align = Paint.Align.RIGHT)
            b.label = if (cost < 0) "满级" else "训练"
            drawButton(c, b, cost in 0..profile.intel, now)
        }
    }

    // ---------------------------------------------------------------- 逻辑驱动

    private fun visibleEnemyIds(): Set<Int> {
        val s = HashSet<Int>()
        for (e in game.enemies) if (game.isVisible(e.x, e.y)) s.add(e.id)
        return s
    }

    private fun addMsg(s: String) {
        msgs.add(s)
        while (msgs.size > 5) msgs.removeAt(0)
    }

    private fun entityPos(id: Int): FloatArray? {
        if (id == 0) return floatArrayOf(game.player.x.toFloat(), game.player.y.toFloat())
        for (e in game.enemies) if (e.id == id) return floatArrayOf(e.x.toFloat(), e.y.toFloat())
        return prevPos[id]
    }

    private fun handleEvents() {
        val now = SystemClock.uptimeMillis()
        val evs = ArrayList<GameEvent>(game.events)
        game.events.clear()
        for (e in evs) {
            when (e) {
                is GameEvent.Message -> addMsg(e.text)
                is GameEvent.Moved -> {
                    prevPos[e.id] = floatArrayOf(e.fromX.toFloat(), e.fromY.toFloat())
                    moveStart = now
                    animating = true
                    if (e.id == 0) sound.play("step", 0.92f + ((e.toX + e.toY) % 3) * 0.07f)
                }
                is GameEvent.Attack -> {
                    if (e.hit) sound.play("hit", if (e.targetId == 0) 0.85f else 1f)
                    val a = entityPos(e.attackerId)
                    val t = entityPos(e.targetId)
                    if (a != null && t != null) {
                        val dx = t[0] - a[0]
                        val dy = t[1] - a[1]
                        val len = max(0.001f, hypot(dx, dy))
                        bumps[e.attackerId] = floatArrayOf(dx / len, dy / len, now.toFloat())
                    }
                    if (t != null) {
                        if (e.hit) {
                            flashes[e.targetId] = now
                            val col = if (e.targetId == 0) Palette.hp else Palette.ink
                            floaters.add(Floater("-${e.damage}", t[0], t[1], now, col, if (e.crit) 0.2f else 0.16f))
                        } else {
                            floaters.add(Floater("闪避", t[0], t[1], now, Palette.inkSoft, 0.13f))
                        }
                    }
                }
                is GameEvent.SearchProgress -> {
                    sound.play("search")
                    floaters.add(Floater("沙沙……", game.player.x.toFloat(), game.player.y.toFloat(), now, Palette.inkSoft, 0.12f))
                }
                is GameEvent.Looted -> {
                    sound.play("loot")
                    floaters.add(Floater("到手！", game.player.x.toFloat(), game.player.y.toFloat(), now, Palette.exit, 0.17f))
                }
                is GameEvent.ExtractProgress -> {
                    sound.play("ui", 1.3f)
                    floaters.add(Floater("${e.left}……", game.player.x.toFloat(), game.player.y.toFloat(), now, Palette.exit, 0.16f))
                }
            }
        }
    }

    /** 每次行动后写快照；调试自动试玩不写，避免覆盖正常存档。 */
    private fun saveRunIfRunning() {
        if (!debugAuto && game.status == Status.RUNNING) store.saveRun(slot, game)
    }

    /** 一局结束立刻结算存盘，避免玩家在结算页杀进程后丢掉战利品。 */
    private fun settleRunIfNeeded() {
        if (settled || game.status == Status.RUNNING) return
        settled = true
        lastSettlement = profile.settle(game)
        gameLog.add("结算 ${game.status} 死因/结果=${game.endReason} 击杀${game.kills} 搜索${game.searches} 情报${game.intel} 已解锁层${profile.unlockedDepth}")
        store.saveProfile(slot, profile)
        store.clearRun(slot)
    }

    private fun perform(a: PlayerAction) {
        game.act(a)
        val act = when (a) {
            is PlayerAction.Step -> "移动"
            PlayerAction.Wait -> "等待"
            PlayerAction.Search -> "搜索"
            PlayerAction.Extract -> "撤离"
            is PlayerAction.UseItem -> "使用"
            is PlayerAction.DropItem -> "丢弃"
            is PlayerAction.Equip -> "装备"
            is PlayerAction.Unequip -> "卸下"
        }
        gameLog.add("局${game.seed} 层${game.depth} 回合${game.turn} $act HP${game.player.hp} 饱${game.player.satiety} 包${game.player.inventory.usedCells}格 情报${game.intel}")
        handleEvents()
        saveRunIfRunning()
        settleRunIfNeeded()
        if (game.status != Status.RUNNING) {
            sound.play(if (game.status == Status.EXTRACTED) "extract" else "death")
            pendingPath.clear()
            overlayMode = OVERLAY_END
        }
        schedule(Math.max(STEP_MS, MOVE_MS.toLong() + 40L))
        invalidate()
    }

    private fun schedule(delay: Long) {
        nextStepAt = SystemClock.uptimeMillis() + delay
        handler.removeCallbacks(stepRunnable)
        handler.postDelayed(stepRunnable, delay)
    }

    /** 自动走路的节拍：每拍走一格；撤离吟唱时每拍等同"等待"。 */
    private fun tick() {
        if (!resumed) return
        if (atMenu) {
            invalidate()
            return
        }
        if (overlayMode == OVERLAY_TOWN) {
            townTick()
            return
        }
        if (game.status != Status.RUNNING || overlayMode != OVERLAY_NONE) {
            invalidate()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now < nextStepAt) {
            handler.postDelayed(stepRunnable, nextStepAt - now)
            return
        }
        if (pendingPath.isNotEmpty()) {
            val cellIdx = pendingPath.removeAt(0)
            val dx = cellIdx % game.map.w - game.player.x
            val dy = cellIdx / game.map.w - game.player.y
            if (abs(dx) + abs(dy) != 1) {
                pendingPath.clear()
                invalidate()
                return
            }
            val before = visibleEnemyIds()
            val hpBefore = game.player.hp
            perform(PlayerAction.Step(dx, dy))
            if (game.status != Status.RUNNING) return
            val newEnemies = visibleEnemyIds().any { it !in before }
            if (newEnemies || game.player.hp < hpBefore) {
                pendingPath.clear()
                if (newEnemies) addMsg("发现敌人，自动停下。")
            } else if (pendingPath.isEmpty() && autoSearch) {
                autoSearch = false
                val ct = game.containerAt(game.player.x, game.player.y)
                if (ct != null && !ct.searched) perform(PlayerAction.Search)
            } else if (pendingPath.isEmpty() && autoExtract) {
                autoExtract = false
                if (game.isOnExtraction()) perform(PlayerAction.Extract)
            }
        } else if (game.player.channel > 0) {
            perform(PlayerAction.Wait)
        } else if (debugAuto) {
            debugBot()
        }
        if (game.status == Status.RUNNING && overlayMode == OVERLAY_NONE &&
            (pendingPath.isNotEmpty() || game.player.channel > 0 || debugAuto)
        ) {
            schedule(STEP_MS)
        }
        invalidate()
    }

    /** 城镇里一格一格走，走到 NPC 身边自动打开对话。 */
    private fun townTick() {
        val now = SystemClock.uptimeMillis()
        if (townDialog || townPath.isEmpty() || now < townNextStep) {
            invalidate()
            return
        }
        val cell = townPath.removeAt(0)
        townPrevX = townX
        townPrevY = townY
        townX = cell % Town.W
        townY = cell / Town.W
        townMoveStart = now
        sound.play("step", 0.85f + ((townX + townY) % 3) * 0.07f)
        if (townPath.isEmpty() && townTargetNpc != null) {
            val npc = Town.npcs.firstOrNull { it.id == townTargetNpc }
            if (npc != null && abs(npc.x - townX) + abs(npc.y - townY) <= 1) {
                openTownDialog(npc)
            } else {
                townTargetNpc = null
                showTip("已经走到了。")
            }
        }
        townNextStep = now + STEP_MS
        handler.postDelayed(stepRunnable, STEP_MS)
        invalidate()
    }

    /** 调试用：让角色自己玩。规则简单，只求把搜索、战斗、撤离、死亡的流程都走到。 */
    private fun debugBot() {
        val p = game.player
        for (d in Game.DIRS) {
            val e = game.enemyAt(p.x + d[0], p.y + d[1])
            if (e != null && game.isVisible(e.x, e.y)) {
                perform(PlayerAction.Step(d[0], d[1]))
                return
            }
        }
        val here = game.containerAt(p.x, p.y)
        if (here != null && !here.searched && p.hp >= p.maxHp * 0.3) {
            perform(PlayerAction.Search)
            return
        }
        if (p.hp < p.maxHp * 0.4 || p.bleedTurns > 0) {
            val med = game.player.inventory.entries().firstOrNull {
                it.def.kind == ItemKind.MED && (it.def.heal > 0 || it.def.cureBleed)
            }
            if (med != null) {
                perform(PlayerAction.UseItem(med.cell))
                return
            }
        }
        val fleeing = p.hp < p.maxHp * 0.3
        if (fleeing && game.isOnExtraction()) {
            perform(PlayerAction.Extract)
            return
        }
        val pathTo: (Int) -> List<Int> = { goal ->
            Pathfinding.findPath(game.map.w, game.map.h, game.cell(p.x, p.y), goal) { game.walkableForPlayer(it) }
        }
        if (fleeing) {
            val goal = game.extractions.minByOrNull { abs(it.x - p.x) + abs(it.y - p.y) }?.let { game.cell(it.x, it.y) }
            if (goal != null) {
                val path = pathTo(goal)
                if (path.isNotEmpty()) {
                    autoExtract = true
                    pendingPath.addAll(path)
                    return
                }
            }
        }
        val boxes = game.containers.filter { !it.searched && game.explored[game.cell(it.x, it.y)] }
            .sortedBy { abs(it.x - p.x) + abs(it.y - p.y) }
        for (ct in boxes.take(6)) {
            val path = pathTo(game.cell(ct.x, ct.y))
            if (path.isNotEmpty()) {
                autoSearch = true
                pendingPath.addAll(path)
                return
            }
        }
        // 没有已知的箱子可去：往没探索过的方向走
        val frontier = ArrayList<Int>()
        for (idx in game.explored.indices) {
            if (!game.explored[idx]) continue
            val x = idx % game.map.w
            val y = idx / game.map.w
            if (!game.map.passable(idx)) continue
            for (d in Game.DIRS) {
                val nx = x + d[0]
                val ny = y + d[1]
                if (game.map.inBounds(nx, ny) && !game.explored[ny * game.map.w + nx]) {
                    frontier.add(idx)
                    break
                }
            }
        }
        frontier.sortBy { abs(it % game.map.w - p.x) + abs(it / game.map.w - p.y) }
        for (f in frontier.take(12)) {
            val path = pathTo(f)
            if (path.isNotEmpty()) {
                pendingPath.addAll(path)
                return
            }
        }
        perform(PlayerAction.Step(Game.DIRS[game.rng.int(4)][0], Game.DIRS[game.rng.int(4)][1]))
    }

    private fun restart(newSeed: Long, kit: List<ItemDef>, depth: Int, raid: RaidTier, paid: Int) {
        pendingPath.clear()
        prevPos.clear()
        bumps.clear()
        flashes.clear()
        floaters.clear()
        msgs.clear()
        selItem = null
        autoSearch = false
        overlayMode = OVERLAY_NONE
        game = Game(newSeed, kit, depth, profile.train, profile.gold, raid, paid)
        settled = false
        lastSettlement = null
        saveRunIfRunning()
        handleEvents()
        invalidate()
    }

    // ---------------------------------------------------------------- 触控

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val x = ev.x
        val y = ev.y
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                downTime = SystemClock.uptimeMillis()
                pressedKey = hitButton(x, y)?.key
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val k = pressedKey
                if (k != null && hitButton(x, y)?.key != k) {
                    pressedKey = null
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val held = SystemClock.uptimeMillis() - downTime
                val moved = hypot(x - downX, y - downY) > slop
                if (!moved && soundBtn.rect.contains(x, y) && soundBtn.rect.contains(downX, downY)) {
                    val on = sound.toggle()
                    showTip(if (on) "音效已开启。" else "音效已关闭。")
                    invalidate()
                    return true
                }
                val key = hitButton(x, y)?.key
                pressedKey = null
                if (!moved && key != null && key == hitButton(downX, downY)?.key && held < 500) {
                    doButton(key)
                } else if (!moved && held >= 500) {
                    longPress(x, y)
                } else if (!moved) {
                    tap(x, y)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun hitButton(x: Float, y: Float): Btn? {
        if (atMenu) {
            for (i in 0 until Store.SLOT_COUNT) {
                val exists = slotSummaries.getOrNull(i)?.exists == true
                if (exists && menuDeleteBtns[i].rect.contains(x, y)) return menuDeleteBtns[i]
            }
            return null
        }
        val list = when (overlayMode) {
            OVERLAY_INV -> invButtons
            OVERLAY_END -> listOf(againBtn)
            // 只有当前页签上的按钮才可点击，其他页签的按钮隐藏着，不能被误点
            OVERLAY_TOWN -> if (!townDialog) listOf(saveBtn, menuBtn, logBtn) else (
                (when (townTab) {
                    0 -> townItemButtons + shopButtons
                    2 -> trainButtons
                    3 -> depthButtons + tierButtons + listOf(diveBtn)
                    else -> emptyList()
                }) + tabButtons + listOf(closeTownBtn, logBtn)
                )
            else -> buttons
        }
        for (b in list) if (b.rect.contains(x, y)) return b
        return null
    }

    private fun doButton(key: String) {
        sound.play("ui", 1.1f)
        if (atMenu) {
            if (key.startsWith("del_")) {
                val i = key.removePrefix("del_").toIntOrNull() ?: return
                if (confirmDeleteSlot != i || SystemClock.uptimeMillis() > confirmDeleteUntil) {
                    confirmDeleteSlot = i
                    confirmDeleteUntil = SystemClock.uptimeMillis() + 4000L
                    showTip("再点一次「确认删除」会清空存档 ${i + 1}。")
                } else {
                    store.deleteSlot(i + 1)
                    confirmDeleteSlot = -1
                    slotSummaries = (1..Store.SLOT_COUNT).map { store.summary(it) }
                    showTip("存档 ${i + 1} 已删除。")
                }
                invalidate()
            }
            return
        }
        if (overlayMode == OVERLAY_END) {
            if (key == "again") {
                goHome()
            }
            return
        }
        if (overlayMode == OVERLAY_TOWN) {
            if (key == "close_town") {
                townDialog = false
                townTargetNpc = null
                return
            }
            if (key == "log") {
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("2DSRD 日志", gameLog.text()))
                showTip("日志已复制到剪贴板，可以粘贴到备忘录或聊天里。")
                return
            }
            if (key == "save") {
                saveAll(Store.MODE_MANUAL)
                showTip("已手动保存到存档 $slot（${fmtTime(lastSaveAt)}）。")
                return
            }
            if (key == "menu") {
                goMenu()
                return
            }
            if (!townDialog) return
            val a = selStash
            when {
                key == "dive" -> dive()
                key == "bring" -> if (a != null) {
                    if (!marked.add(a)) marked.remove(a)
                }
                key == "sellone" -> if (a != null) {
                    val g = profile.sell(a)
                    marked.remove(a)
                    selStash = null
                    store.saveProfile(slot, profile)
                    showTip("卖出，得到 $g G。")
                }
                key.startsWith("tab_") -> {
                    townTab = key.removePrefix("tab_").toInt()
                    selStash = null
                }
                key.startsWith("train_") -> {
                    val i = key.removePrefix("train_").toInt()
                    val cost = Training.nextCost(i, profile.train[i])
                    if (cost < 0) {
                        showTip("${Training.NAMES[i]}已经满级了。")
                    } else if (profile.trainUp(i)) {
                        store.saveProfile(slot, profile)
                        showTip("${Training.NAMES[i]}升到 ${profile.train[i]} 级，花了 $cost 情报。")
                    } else {
                        showTip("情报不够：下一级需要 $cost 情报，现在有 ${profile.intel}。")
                    }
                }
                key == "depth_minus" || key == "depth_plus" -> {
                    val step = if (key == "depth_plus") 1 else -1
                    val next = (pickDepth + step).coerceIn(1, profile.unlockedDepth)
                    if (next == pickDepth) {
                        showTip(
                            if (step > 0) "在第 ${profile.unlockedDepth} 层撤离成功后，才能下到更深的一层。"
                            else "已经是第 1 层了。"
                        )
                    }
                    pickDepth = next
                }
                key.startsWith("tier_") -> {
                    val i = key.removePrefix("tier_").toIntOrNull()
                    if (i != null && i in RaidTier.values().indices) {
                        pickTier = RaidTier.values()[i]
                        val p = profile.ticketPrice(pickDepth, pickTier)
                        showTip(
                            if (p == 0) "已选普通档：免费下潜，但容器少、好东西罕见。"
                            else "已选${pickTier.label}档：门票 $p G，${pickTier.desc}。"
                        )
                    }
                }
                key.startsWith("buy_") -> {
                    val id = key.removePrefix("buy_")
                    val def = Items.get(id)
                    if (profile.buy(id)) {
                        store.saveProfile(slot, profile)
                        showTip("买到了${def.name}，花了 ${def.value} G。")
                    } else {
                        showTip(if (profile.gold < def.value) "金币不够。" else "仓库放不下了。")
                    }
                }
            }
            return
        }
        if (overlayMode == OVERLAY_INV) {
            val anchor = selItem
            when (key) {
                "close" -> {
                    overlayMode = OVERLAY_NONE
                    selItem = null
                }
                "invsave" -> {
                    saveAll(Store.MODE_MANUAL)
                    showTip("已手动保存到存档 $slot（${fmtTime(lastSaveAt)}）。")
                }
                "use" -> if (anchor != null) {
                    val def = game.player.inventory.itemAt(anchor)
                    if (def != null && def.kind == ItemKind.EQUIP) {
                        // 装备要花一回合（敌人会行动），界面保持打开，方便接着穿护甲
                        game.act(PlayerAction.Equip(anchor))
                        handleEvents()
                        if (game.status != Status.RUNNING) overlayMode = OVERLAY_END
                        selItem = null
                        schedule(STEP_MS)
                    } else if (def != null && def.kind != ItemKind.LOOT) {
                        overlayMode = OVERLAY_NONE
                        perform(PlayerAction.UseItem(anchor))
                    }
                }
                "unw" -> {
                    game.act(PlayerAction.Unequip(EquipSlot.WEAPON))
                    handleEvents()
                    selItem = null
                }
                "una" -> {
                    game.act(PlayerAction.Unequip(EquipSlot.ARMOR))
                    handleEvents()
                    selItem = null
                }
                "drop" -> if (anchor != null) {
                    game.act(PlayerAction.DropItem(anchor))
                    handleEvents()
                    selItem = null
                }
            }
            saveRunIfRunning()
            settleRunIfNeeded()
            if (game.status != Status.RUNNING) overlayMode = OVERLAY_END
            return
        }
        pendingPath.clear()
        autoSearch = false
        if (!buttonEnabled(key)) return
        when (key) {
            "search" -> perform(PlayerAction.Search)
            "extract" -> {
                perform(PlayerAction.Extract)
            }
            "wait" -> perform(PlayerAction.Wait)
            "inv" -> {
                overlayMode = OVERLAY_INV
                selItem = null
            }
        }
        invalidate()
    }

    private fun invCellAt(x: Float, y: Float): Int? {
        val inv = game.player.inventory
        val gx = floor((x - invGridL) / invCell).toInt()
        val gy = floor((y - invGridT) / invCell).toInt()
        if (gx < 0 || gy < 0 || gx >= inv.w || gy >= inv.h) return null
        return gy * inv.w + gx
    }

    private fun tap(x: Float, y: Float) {
        if (atMenu) {
            for (i in 0 until Store.SLOT_COUNT) {
                if (menuCards[i].contains(x, y)) {
                    confirmDeleteSlot = -1
                    enterSlot(i + 1)
                    return
                }
            }
            return
        }
        if (overlayMode == OVERLAY_INV) {
            val cellIdx = invCellAt(x, y)
            if (cellIdx != null) selItem = game.player.inventory.anchorOf(cellIdx)
            return
        }
        if (overlayMode == OVERLAY_END) return
        if (overlayMode == OVERLAY_TOWN) {
            if (!townDialog) {
                townSceneTap(x, y)
                return
            }
            if (townTab == 1) {
                for ((i, r) in recipeRects.withIndex()) {
                    if (!r.contains(x, y)) continue
                    val recipe = Recipes.ALL[i]
                    if (profile.craft(recipe)) {
                        store.saveProfile(slot, profile)
                        showTip("做出了${recipe.productDef().name}，已经放进仓库。")
                    } else {
                        showTip(if (profile.canCraft(recipe)) "仓库放不下成品。" else "材料不够，缺的用红色标着。")
                    }
                    return
                }
            }
            if (townTab == 0) {
                val cellIdx = stashCellAt(x, y)
                if (cellIdx != null) selStash = profile.stash.anchorOf(cellIdx)
            }
            return
        }
        if (game.status != Status.RUNNING) return

        val cx = floor((x - lastOx) / tile).toInt()
        val cy = floor((y - lastOy) / tile).toInt()
        if (!game.map.inBounds(cx, cy)) return

        val enemy = game.enemyAt(cx, cy)
        if (enemy != null && game.isVisible(cx, cy)) {
            pendingPath.clear()
            val dx = cx - game.player.x
            val dy = cy - game.player.y
            if (abs(dx) + abs(dy) == 1) {
                perform(PlayerAction.Step(dx, dy))
            } else {
                showTip("太远了，先走近再攻击。")
            }
            return
        }
        if (cx == game.player.x && cy == game.player.y) {
            pendingPath.clear()
            val ct = game.containerAt(cx, cy)
            if (ct != null && !ct.searched) perform(PlayerAction.Search)
            return
        }

        val start = game.cell(game.player.x, game.player.y)
        val goal = game.cell(cx, cy)
        val path = Pathfinding.findPath(game.map.w, game.map.h, start, goal) { game.walkableForPlayer(it) }
        if (path.isEmpty()) {
            showTip("走不过去。")
            return
        }
        autoSearch = game.containerAt(cx, cy)?.let { !it.searched } ?: false
        pendingPath.clear()
        pendingPath.addAll(path)
        schedule(10L)
    }

    /** 城镇场景点击：NPC 走过去交谈，空地直接走过去。 */
    private fun townSceneTap(x: Float, y: Float) {
        val cell = townCellAt(x, y) ?: return
        val (cx, cy) = cell
        val npc = Town.npcAt(cx, cy)
        if (npc != null) {
            val dist = abs(cx - townX) + abs(cy - townY)
            if (dist <= 1) {
                openTownDialog(npc)
            } else {
                val path = Town.pathToNpc(npc, townX, townY)
                if (path.isEmpty()) {
                    showTip("走不过去，换个方向看看。")
                } else {
                    townPath.clear()
                    townPath.addAll(path)
                    townTargetNpc = npc.id
                    townNextStep = SystemClock.uptimeMillis() + 60L
                    handler.removeCallbacks(stepRunnable)
                    handler.postDelayed(stepRunnable, 60L)
                    showTip("正在走向${npc.name}……")
                }
            }
            return
        }
        if (!Town.passable(cx, cy)) {
            showTip("那边是建筑，进不去。")
            return
        }
        val path = Town.pathTo(cx, cy, townX, townY)
        if (path.isEmpty()) {
            showTip("走不过去。")
            return
        }
        townTargetNpc = null
        townPath.clear()
        townPath.addAll(path)
        townNextStep = SystemClock.uptimeMillis() + 60L
        handler.removeCallbacks(stepRunnable)
        handler.postDelayed(stepRunnable, 60L)
    }

    private fun openTownDialog(npc: Town.Npc) {
        townDialog = true
        townTargetNpc = npc.id
        townTab = when (npc.id) {
            2 -> 1 // 铁匠：合成
            3 -> 2 // 老兵：训练
            4 -> 3 // 守井人：下潜
            else -> 0 // 秤婆：仓库与补给
        }
        selStash = null
        sound.play("loot", 1.2f)
        invalidate()
    }

    private fun longPress(x: Float, y: Float) {
        if (overlayMode != OVERLAY_NONE || game.status != Status.RUNNING) return
        val cx = floor((x - lastOx) / tile).toInt()
        val cy = floor((y - lastOy) / tile).toInt()
        if (!game.map.inBounds(cx, cy) || !game.explored[cy * game.map.w + cx]) return
        val s = StringBuilder()
        val e = game.enemyAt(cx, cy)
        val ct = game.containerAt(cx, cy)
        val ex = game.extractionAt(cx, cy)
        when {
            e != null && game.isVisible(cx, cy) -> s.append("${e.type.label}：生命 ${e.hp}/${e.maxHp} 攻击 ${e.atk} 护甲 ${e.armor}")
            ct != null -> s.append(if (ct.searched) "${ct.kind.label}：已搜空" else "${ct.kind.label}：搜索需 ${ct.turnsNeeded} 回合，会发出噪音")
            ex != null -> {
                s.append("${ex.kind.label}：站上来坚持 ${Game.CHANNEL_TURNS} 回合")
                val issue = game.extractionIssue(ex)
                if (issue != null) s.append("；$issue")
                else if (ex.kind == com.srd.core.ExtractionKind.PAID) s.append("；通过时付 ${ex.fee} G")
            }
            !game.map.passable(cx, cy) -> s.append("墙")
            else -> s.append("饱食度每回合 -2，低于 20 会自动吃干粮。搜索会吸引附近的敌人。")
        }
        showTip(s.toString())
    }

    private fun showTip(s: String) {
        tip = s
        tipUntil = SystemClock.uptimeMillis() + 2200L
        invalidate()
    }
}
