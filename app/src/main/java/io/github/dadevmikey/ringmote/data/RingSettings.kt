package io.github.dadevmikey.ringmote.data

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

const val MAX_DOUBLE_WINDOW_MS = 3000

enum class Mode(val label: String) {
    MEDIA("Media Control"), PHONE("Phone Controls"), PRESENTER("Presentation Clicker"), WEBHOOK("Webhook / Custom")
}

enum class PhoneAction(val label: String) {
    FLASHLIGHT("Toggle flashlight"),
    FIND_PHONE("Find my phone"),
    TIMER("Start or cancel timer"),
    VOLUME_UP("Media volume up"),
    VOLUME_DOWN("Media volume down"),
    VOLUME_MUTE("Toggle media mute")
}

val phoneTimerOptions = listOf(1, 3, 5, 10, 15, 30)

enum class MediaKey(val label: String, val code: Int) {
    PLAY_PAUSE("Play / pause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
    NEXT("Next track", KeyEvent.KEYCODE_MEDIA_NEXT),
    PREVIOUS("Previous track", KeyEvent.KEYCODE_MEDIA_PREVIOUS)
}

enum class PresenterKey(val label: String, val usage: Byte) {
    RIGHT("Right arrow", 0x4f), SPACE("Spacebar", 0x2c), LEFT("Left arrow", 0x50)
}

data class RingDevice(val name: String, val address: String)

data class RingSettings(
    val ring: RingDevice? = null,
    val onboarded: Boolean = false,
    val mode: Mode = Mode.MEDIA,
    val timeoutHours: Int = 8,
    val debounceMs: Int = 800,
    val doubleWindowMs: Int = 1200,
    val haptics: Boolean = false,
    val phoneSingle: PhoneAction = PhoneAction.FLASHLIGHT,
    val phoneDouble: PhoneAction = PhoneAction.FIND_PHONE,
    val phoneTimerMinutes: Int = 5,
    val mediaSingle: MediaKey = MediaKey.PLAY_PAUSE,
    val mediaDouble: MediaKey = MediaKey.NEXT,
    val presenterSingle: PresenterKey = PresenterKey.RIGHT,
    val presenterDouble: PresenterKey = PresenterKey.LEFT,
    val singleUrl: String = "",
    val doubleUrl: String = "",
    val broadcastAction: String = "",
    val broadcastPackage: String = ""
)

class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("ring_mote", Context.MODE_PRIVATE)

    private inline fun <reified T : Enum<T>> getEnum(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == preferences.getString(key, null) } ?: fallback

    private val mutable = MutableStateFlow(
        RingSettings(
            ring = preferences.getString("address", null)?.let {
                RingDevice(preferences.getString("name", null) ?: "Galaxy Ring", it)
            },
            onboarded = preferences.getBoolean("onboarded", false),
            mode = getEnum("mode", Mode.MEDIA),
            timeoutHours = preferences.getInt("timeout", 8).takeIf { it in listOf(0, 1, 2, 4, 8) } ?: 8,
            debounceMs = preferences.getInt("debounce", 800).coerceIn(500, 1500),
            doubleWindowMs = preferences.getInt("double_window", 1200).coerceIn(500, MAX_DOUBLE_WINDOW_MS),
            haptics = preferences.getBoolean("haptics", false),
            phoneSingle = getEnum("phone_single", PhoneAction.FLASHLIGHT),
            phoneDouble = getEnum("phone_double", PhoneAction.FIND_PHONE),
            phoneTimerMinutes = preferences.getInt("phone_timer", 5).takeIf { it in phoneTimerOptions } ?: 5,
            mediaSingle = getEnum("media_single", MediaKey.PLAY_PAUSE),
            mediaDouble = getEnum("media_double", MediaKey.NEXT),
            presenterSingle = getEnum("presenter_single", PresenterKey.RIGHT),
            presenterDouble = getEnum("presenter_double", PresenterKey.LEFT),
            singleUrl = preferences.getString("single_url", null).orEmpty(),
            doubleUrl = preferences.getString("double_url", null).orEmpty(),
            broadcastAction = preferences.getString("broadcast", null).orEmpty(),
            broadcastPackage = preferences.getString("broadcast_package", null).orEmpty()
        )
    )
    val state = mutable.asStateFlow()

    fun update(transform: (RingSettings) -> RingSettings) {
        val settings = transform(mutable.value)
        preferences.edit().apply {
            putString("address", settings.ring?.address)
            putString("name", settings.ring?.name)
            putBoolean("onboarded", settings.onboarded)
            putString("mode", settings.mode.name)
            putInt("timeout", settings.timeoutHours)
            putInt("debounce", settings.debounceMs)
            putInt("double_window", settings.doubleWindowMs)
            putBoolean("haptics", settings.haptics)
            putString("phone_single", settings.phoneSingle.name)
            putString("phone_double", settings.phoneDouble.name)
            putInt("phone_timer", settings.phoneTimerMinutes)
            putString("media_single", settings.mediaSingle.name)
            putString("media_double", settings.mediaDouble.name)
            putString("presenter_single", settings.presenterSingle.name)
            putString("presenter_double", settings.presenterDouble.name)
            putString("single_url", settings.singleUrl)
            putString("double_url", settings.doubleUrl)
            putString("broadcast", settings.broadcastAction)
            putString("broadcast_package", settings.broadcastPackage)
        }.apply()
        mutable.value = settings
    }
}

class RingMoteApp : Application() {
    val settings by lazy { SettingsStore(this) }
}
