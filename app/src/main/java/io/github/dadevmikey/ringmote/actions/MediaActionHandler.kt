package io.github.dadevmikey.ringmote.actions

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import io.github.dadevmikey.ringmote.data.MediaKey

class MediaActionHandler(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    fun send(key: MediaKey) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key.code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key.code, 0))
    }
}
