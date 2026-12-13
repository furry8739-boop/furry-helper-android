package com.verba.helper.service

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.verba.helper.R
import com.verba.helper.data.DataRepository

enum class UiSound(val rawRes: Int) {
    CLICK(R.raw.click),
    CLOSE(R.raw.close),
    COPY(R.raw.copy),
    ERROR(R.raw.error),
    HOVER(R.raw.hover),
    OPEN(R.raw.open),
    SUCCESS(R.raw.success),
    TOGGLE_ON(R.raw.toggle_on),
    TOGGLE_OFF(R.raw.toggle_off)
}

class SoundService(context: Context) {

    private val repo = DataRepository.get(context)
    private val soundIds = mutableMapOf<UiSound, Int>()
    private val pool: SoundPool

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()
        UiSound.entries.forEach { sound ->
            soundIds[sound] = pool.load(context, sound.rawRes, 1)
        }
    }

    fun play(sound: UiSound, volume: Float = 0.55f) {
        if (!repo.settings.value.uiSounds) return
        val id = soundIds[sound] ?: return
        pool.play(id, volume, volume, 1, 0, 1.0f)
    }

    fun release() {
        pool.release()
    }
}
