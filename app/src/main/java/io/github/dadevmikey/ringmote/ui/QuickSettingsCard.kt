package io.github.dadevmikey.ringmote.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.dadevmikey.ringmote.R
import io.github.dadevmikey.ringmote.service.RingMoteTileService

@Composable
internal fun QuickSettingsCard() {
    val context = LocalContext.current
    var requesting by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }

    BaseCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_oui_lightning_outline), contentDescription = null,
                modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("Quick Settings", style = MaterialTheme.typography.titleLarge)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            Text("Use the RingMote tile to turn gesture listening on or off.")
            OutlinedButton(
                enabled = !requesting,
                onClick = {
                    status = null
                    requesting = true
                    val statusBar = context.getSystemService(StatusBarManager::class.java)
                    val request = runCatching {
                        checkNotNull(statusBar).requestAddTileService(
                            ComponentName(context, RingMoteTileService::class.java),
                            context.getString(R.string.app_name),
                            Icon.createWithResource(context, R.drawable.ic_ring),
                            context.mainExecutor
                        ) { result ->
                            requesting = false
                            status = when (result) {
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "RingMote was added to Quick Settings."
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "RingMote is already in Quick Settings."
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Open the Quick Settings editor to add RingMote later."
                                else -> "Open the Quick Settings editor to add RingMote."
                            }
                        }
                    }
                    if (request.isFailure) {
                        requesting = false
                        status = "Open the Quick Settings editor to add RingMote."
                    }
                }
            ) {
                Text("Add Quick Settings tile")
            }
            status?.let {
                Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        } else {
            Text("Open the Quick Settings editor and drag in RingMote. Tap the tile to turn listening on or off.")
        }
    }
}
