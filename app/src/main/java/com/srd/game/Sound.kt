package com.srd.game

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** 音效播放器。音频文件由 tools/gen_audio.py 合成，运行时只用系统 SoundPool。 */
class Sound(context: Context) {

    private val pool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .build()

    private val ids = mapOf(
        "step" to pool.load(context, R.raw.step, 1),
        "search" to pool.load(context, R.raw.search, 1),
        "hit" to pool.load(context, R.raw.hit, 1),
        "loot" to pool.load(context, R.raw.loot, 1),
        "extract" to pool.load(context, R.raw.extract, 1),
        "death" to pool.load(context, R.raw.death, 1),
        "ui" to pool.load(context, R.raw.ui, 1),
        "ambience" to pool.load(context, R.raw.ambience, 1)
    )

    var enabled = true
        private set

    private var ambienceId = -1
    private var wantAmbience = false
    private val ready = HashSet<Int>()

    init {
        // SoundPool 加载是异步的，没加载完就播放会失败
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                ready.add(sampleId)
                if (sampleId == ids["ambience"] && wantAmbience) startAmbience()
            }
        }
    }

    fun play(name: String, rate: Float = 1f) {
        if (!enabled) return
        val id = ids[name] ?: return
        if (id !in ready) return
        pool.play(id, 0.55f, 0.55f, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    fun startAmbience() {
        wantAmbience = true
        if (!enabled || ambienceId >= 0 || ids["ambience"] !in ready) return
        ambienceId = pool.play(ids.getValue("ambience"), 0.13f, 0.13f, 1, -1, 1f)
    }

    fun stopAmbience() {
        if (ambienceId >= 0) {
            pool.stop(ambienceId)
            ambienceId = -1
        }
    }

    fun pause() {
        pool.autoPause()
    }

    fun resume() {
        pool.autoResume()
        startAmbience()
    }

    fun toggle(): Boolean {
        enabled = !enabled
        if (enabled) resume()
        else {
            stopAmbience()
            pool.autoPause()
        }
        return enabled
    }
}
