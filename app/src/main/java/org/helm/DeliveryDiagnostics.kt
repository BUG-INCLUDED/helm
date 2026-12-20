package org.helm

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect

internal data class DeliveryLimits(val approximate: Boolean, val restricted: Boolean) {
    val any get() = approximate || restricted
}

@Composable internal fun deliveryLimits(): DeliveryLimits {
    val c = LocalContext.current
    fun read() = DeliveryLimits(
        Build.VERSION.SDK_INT >= 31 && !c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
        Build.VERSION.SDK_INT >= 28 && c.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    )
    var current by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(c) {
        current = read()
        onPauseOrDispose {}
    }
    return current
}

// A bounded local sample of posting delays. No titles, amounts or task identifiers.
internal object PostingLog {
    fun prefs(c: Context) = c.getSharedPreferences("posting", Context.MODE_PRIVATE)
    fun delays(p: SharedPreferences) =
        p.getString("minutes", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    fun record(c: Context, now: Long, expected: Long) {
        val p = prefs(c)
        val minutes = (now - expected).coerceAtLeast(0) / MINUTE
        p.edit {
            putLong("posted", now)
            putString("minutes", (delays(p) + minutes).takeLast(10).joinToString(","))
        }
    }

    @SuppressLint("MissingPermission")
    fun test(c: Context): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java)
        ReminderFeedback.ensureChannels(nm)
        val channel = ReminderFeedback.channelFor(c, nm, 0) ?: return false
        val card = Notification.Builder(c, channel)
            .setSmallIcon(R.drawable.mark)
            .setContentTitle("Helm test reminder")
            .setContentText("Check the sound and vibration. This won’t affect your history.")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setTimeoutAfter(MINUTE)
            .build()
        return try {
            nm.notify("test", 3, card)
            true
        } catch (_: SecurityException) { false }
    }
}

@Composable internal fun DeliveryDiagnostics(access: AlertAccess, limits: DeliveryLimits) {
    val c = LocalContext.current
    val p = remember(c) { PostingLog.prefs(c) }
    var last by remember { mutableLongStateOf(p.getLong("posted", 0)) }
    var sample by remember { mutableStateOf(PostingLog.delays(p)) }
    DisposableEffect(p) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            last = p.getLong("posted", 0)
            sample = PostingLog.delays(p)
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var message by remember(access) { mutableStateOf("") }
    if (Build.VERSION.SDK_INT >= 28) {
        Entry("Background activity", if (limits.restricted) "Restricted" else "App settings") {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + c.packageName).toUri())
            runCatching { c.startActivity(intent) }.onFailure { message = "Open Android Settings → Apps → Helm." }
        }
    }
    if (limits.restricted) Note("Background activity is restricted. Check Battery in Helm’s app settings.")
    GroupTitle("Check delivery")
    Primary("Send test notification", access == AlertAccess.On) {
        message = if (PostingLog.test(c)) "Test posted. Check your notifications."
            else "Couldn’t post the test. Check notification access."
    }
    if (message.isNotBlank()) Text(message,Modifier.semantics { liveRegion=LiveRegionMode.Polite },
        style=MaterialTheme.typography.bodyMedium)
    if (access != AlertAccess.On) Note("Allow notifications to send a test.")
    if (last == 0L) Note("No reminder posts recorded yet.")
    else {
        val stamp = android.text.format.DateUtils.formatDateTime(c, last,
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_TIME)
        Entry("Last reminder posted", stamp, false) {}
        val late = sample.count { it > 0 }
        Note("Recent alerts · $late of ${sample.size} posted at least a minute late.")
    }
    Note("Posting measures when Helm sent the alert to Android. Battery saving and Do Not Disturb can still affect delivery.")
    if (Build.MANUFACTURER.equals("Samsung", ignoreCase = true)) {
        GroupTitle("On Samsung phones")
        Note("If alerts are late, check Settings → Battery → Background usage limits. Look for Helm in Sleeping apps and Deep sleeping apps.")
    }
}
