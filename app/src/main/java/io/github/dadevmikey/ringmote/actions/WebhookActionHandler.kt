package io.github.dadevmikey.ringmote.actions

import android.content.Context
import android.content.Intent
import io.github.dadevmikey.ringmote.ble.PinchAction
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

class WebhookActionHandler(private val context: Context) {
    suspend fun send(action: PinchAction, endpoint: String, broadcast: String, targetPackage: String): String? {
        val event = action.name.lowercase()
        val broadcastConfigured = broadcast.isNotBlank() && targetPackage.isNotBlank()
        val broadcastError = when {
            broadcast.isNotBlank() != targetPackage.isNotBlank() ->
                "Enter both a broadcast action and receiver package."
            broadcastConfigured -> try {
                context.sendBroadcast(Intent(broadcast).setPackage(targetPackage).putExtra(EXTRA_PINCH, event))
                null
            } catch (_: SecurityException) {
                "Android blocked the configured broadcast."
            }
            else -> null
        }
        if (endpoint.isBlank()) {
            return broadcastError ?: if (!broadcastConfigured) "Configure a webhook or broadcast in Settings." else null
        }
        if (!isValidUrl(endpoint)) return "The webhook URL must be a valid HTTP or HTTPS address."

        return runInterruptible(Dispatchers.IO) {
            val connection = URI(endpoint).toURL().openConnection() as HttpURLConnection
            try {
                val payload = """{"gesture":"$event"}""".toByteArray(Charsets.UTF_8)
                connection.requestMethod = "POST"
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.instanceFollowRedirects = false
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { it.write(payload) }
                val status = connection.responseCode
                if (status in 200..299) broadcastError else "Webhook returned HTTP $status."
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        const val EXTRA_PINCH = "io.github.dadevmikey.ringmote.extra.PINCH"

        fun isValidUrl(text: String): Boolean = runCatching {
            val uri = URI(text)
            (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
                uri.host != null && uri.userInfo == null && uri.fragment == null &&
                (uri.port == -1 || uri.port in 1..65535)
        }.getOrDefault(false)
    }
}
