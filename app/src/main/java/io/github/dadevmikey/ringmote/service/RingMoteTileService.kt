package io.github.dadevmikey.ringmote.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.dadevmikey.ringmote.R
import io.github.dadevmikey.ringmote.ble.hasPermission
import io.github.dadevmikey.ringmote.ble.ringPermissions
import io.github.dadevmikey.ringmote.data.RingMoteApp
import io.github.dadevmikey.ringmote.ui.MainActivity
import io.github.dadevmikey.ringmote.ui.TileEntryActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RingMoteTileService : TileService() {
    private var observer: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        observer?.cancel()
        observer = CoroutineScope(Dispatchers.Main.immediate).launch {
            val ringIcon = Icon.createWithResource(this@RingMoteTileService, R.drawable.ic_ring)
            RingGestureService.state.map { it.connection }.distinctUntilChanged().collect { connection ->
                qsTile?.apply {
                    icon = ringIcon
                    state = if (connection == Connection.DISCONNECTED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                    if (Build.VERSION.SDK_INT >= 29) subtitle = connection.label
                    updateTile()
                }
            }
        }
    }

    override fun onStopListening() {
        observer?.cancel()
        observer = null
        super.onStopListening()
    }

    override fun onDestroy() {
        observer?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        if (isLocked) unlockAndRun(::toggle) else toggle()
    }

    private fun toggle() {
        val config = (application as RingMoteApp).settings.state.value
        if (RingGestureService.state.value.active) {
            runCatching { startService(RingGestureService.command(this, RingGestureService.STOP)) }
        } else if (config.ring != null && ringPermissions.all(::hasPermission)) {
            val command = RingGestureService.command(this, RingGestureService.START)
            if (runCatching { startForegroundService(command) }.isFailure) openApp(true)
        } else {
            openApp(false)
        }
    }

    // The Intent overload is required below API 34, where the PendingIntent overload is unavailable.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openApp(start: Boolean) {
        val intent = Intent(this, if (start) TileEntryActivity::class.java else MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.START_FROM_TILE, start)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(
                this, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            ))
        } else startActivityAndCollapse(intent)
    }
}
