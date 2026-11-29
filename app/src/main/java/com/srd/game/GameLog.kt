package com.srd.game

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 本地决策日志：纯文本，不联网。玩家可从城镇复制到剪贴板后自行导出。 */
class GameLog(dir: File) {

    private val file = File(dir, "decisions.log")
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)

    fun add(line: String) {
        try {
            file.appendText("${fmt.format(Date())} $line\n")
        } catch (e: Exception) {
            // 日志写失败不影响游戏
        }
    }

    fun text(): String = try {
        if (file.exists() && file.length() > 0) file.readText() else "（还没有日志）"
    } catch (e: Exception) {
        "（日志读取失败）"
    }
}
