package com.srd.game

import com.srd.core.Game
import com.srd.core.Profile
import java.io.File

/** 一个存档槽在菜单里要显示的信息。 */
data class SlotSummary(
    val index: Int,
    val exists: Boolean,
    val gold: Int = 0,
    val intel: Int = 0,
    val bestDepth: Int = 0,
    val runs: Int = 0,
    val extracts: Int = 0,
    val deaths: Int = 0,
    val savedAt: Long = 0L,
    val saveMode: String = "",
    /** 上一次手动存档的时间。自动存档不会覆盖它。 */
    val manualAt: Long = 0L,
    val hasRun: Boolean = false
)

/**
 * 本地存档。文件放在应用私有目录，不申请任何权限。
 * 三个槽各自一个目录：slot-1/ slot-2/ slot-3/，每个槽里放
 * profile.txt（跨局档案）、run.txt（局内快照）、meta.txt（最后保存时间与方式）。
 * 写入用"临时文件 + 重命名"，写到一半被系统杀掉也不会损坏；
 * 每次覆盖前把上一份留作备份，主文件损坏时自动回退。
 */
class Store(private val root: File) {

    companion object {
        const val SLOT_COUNT = 3
        const val MODE_AUTO = "auto"
        const val MODE_MANUAL = "manual"
        private const val META_FORMAT = "SRDMETA1"
    }

    fun slotDir(index: Int): File = File(root, "slot-$index")

    fun slotExists(index: Int): Boolean {
        val d = slotDir(index)
        return File(d, "profile.txt").exists() || File(d, "profile.bak").exists() || File(d, "run.txt").exists()
    }

    /** 旧版只有一个存档，首次启动时搬到 slot-1，老玩家进度不丢。 */
    fun migrateLegacy() {
        val legacyProfile = File(root, "profile.txt")
        val legacyRun = File(root, "run.txt")
        if (!legacyProfile.exists() && !legacyRun.exists()) return
        val d = slotDir(1)
        if (!d.exists()) d.mkdirs()
        if (!File(d, "profile.txt").exists() && legacyProfile.exists()) {
            legacyProfile.copyTo(File(d, "profile.txt"), overwrite = true)
            File(root, "profile.bak").takeIf { it.exists() }
                ?.copyTo(File(d, "profile.bak"), overwrite = true)
            legacyProfile.delete()
            File(root, "profile.bak").delete()
        }
        if (!File(d, "run.txt").exists() && legacyRun.exists()) {
            legacyRun.copyTo(File(d, "run.txt"), overwrite = true)
            File(root, "run.bak").takeIf { it.exists() }
                ?.copyTo(File(d, "run.bak"), overwrite = true)
            legacyRun.delete()
            File(root, "run.bak").delete()
        }
        writeMeta(1, System.currentTimeMillis(), MODE_AUTO)
    }

    fun loadProfile(slot: Int): Profile? {
        val d = slotDir(slot)
        for (name in listOf("profile.txt", "profile.bak")) {
            val text = readText(File(d, name)) ?: continue
            Profile.fromText(text)?.let { return it }
        }
        return null
    }

    fun saveProfile(slot: Int, p: Profile, mode: String = MODE_AUTO) {
        val d = slotDir(slot)
        val main = File(d, "profile.txt")
        val backup = File(d, "profile.bak")
        try {
            if (!d.exists()) d.mkdirs()
            if (main.exists()) main.copyTo(backup, overwrite = true)
            writeAtomic(main, p.toText())
            writeMeta(slot, System.currentTimeMillis(), mode)
        } catch (e: Exception) {
            // 存盘失败不应让游戏崩溃；下一次保存会再试
        }
    }

    /** 局内快照：每次行动后、切后台时各写一次。恢复时只认 RUNNING 的局。 */
    fun saveRun(slot: Int, g: Game, mode: String = MODE_AUTO) {
        val d = slotDir(slot)
        val main = File(d, "run.txt")
        val backup = File(d, "run.bak")
        try {
            if (!d.exists()) d.mkdirs()
            if (main.exists()) main.copyTo(backup, overwrite = true)
            writeAtomic(main, g.toText())
            writeMeta(slot, System.currentTimeMillis(), mode)
        } catch (e: Exception) {
            // 存盘失败不能打断游戏
        }
    }

    fun loadRun(slot: Int): Game? {
        val d = slotDir(slot)
        for (name in listOf("run.txt", "run.bak")) {
            val text = readText(File(d, name)) ?: continue
            Game.fromText(text)?.let { return it }
        }
        return null
    }

    fun hasRun(slot: Int): Boolean {
        val d = slotDir(slot)
        if (!File(d, "run.txt").exists() && !File(d, "run.bak").exists()) return false
        return loadRun(slot) != null
    }

    fun clearRun(slot: Int) {
        val d = slotDir(slot)
        File(d, "run.txt").delete()
        File(d, "run.bak").delete()
    }

    /** 删掉一个槽的全部内容。只动本应用私有目录下的 slot-N 目录。 */
    fun deleteSlot(slot: Int) {
        val d = slotDir(slot)
        if (d.exists()) d.deleteRecursively()
    }

    /** 读一个槽的摘要，给主菜单用。打不开的坏档按空槽反馈，但不会删除。 */
    fun summary(slot: Int): SlotSummary {
        val d = slotDir(slot)
        val exists = slotExists(slot)
        val p = loadProfile(slot)
        val meta = readMeta(d)
        return SlotSummary(
            index = slot,
            exists = exists,
            gold = p?.gold ?: 0,
            intel = p?.intel ?: 0,
            bestDepth = p?.bestDepth ?: 0,
            runs = p?.runs ?: 0,
            extracts = p?.extracts ?: 0,
            deaths = p?.deaths ?: 0,
            savedAt = meta.first,
            saveMode = meta.second,
            manualAt = meta.third,
            hasRun = exists && hasRun(slot)
        )
    }

    private fun readText(f: File): String? = try {
        if (f.exists()) f.readText() else null
    } catch (e: Exception) {
        null
    }

    private fun writeMeta(slot: Int, at: Long, mode: String) {
        try {
            val d = slotDir(slot)
            if (!d.exists()) d.mkdirs()
            // 手动存档点单独保留：自动存档只更新 SAVED/MODE，不清掉 MANUAL
            val old = readMeta(d)
            val manualAt = if (mode == MODE_MANUAL) at else old.third
            writeAtomic(File(d, "meta.txt"), "$META_FORMAT\nSAVED $at\nMODE $mode\nMANUAL $manualAt\n")
        } catch (e: Exception) {
            // 元数据失败不影响存档本身
        }
    }

    private fun readMeta(d: File): Triple<Long, String, Long> {
        val text = readText(File(d, "meta.txt")) ?: return Triple(0L, "", 0L)
        var at = 0L
        var mode = ""
        var manual = 0L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("SAVED ") -> at = line.removePrefix("SAVED ").toLongOrNull() ?: 0L
                line.startsWith("MODE ") -> mode = line.removePrefix("MODE ")
                line.startsWith("MANUAL ") -> manual = line.removePrefix("MANUAL ").toLongOrNull() ?: 0L
            }
        }
        return Triple(at, mode, manual)
    }

    private fun writeAtomic(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) {
            f.delete()
            if (!tmp.renameTo(f)) throw IllegalStateException("cannot replace save file")
        }
    }
}
