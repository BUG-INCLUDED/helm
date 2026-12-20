package org.helm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit

// Channel IDs persist across upgrades. "first" is the original audible channel.
// Android cannot change the old "repeat" channel's silent default in place.
internal const val REMINDERS = "first"
internal const val QUIET_REPEATS = "repeat"
private const val SOUND_ON_REPEATS = "sound_on_repeats"

internal fun feedbackChannel(
    previousAlerts: Int,
    soundOnRepeats: Boolean = true
): String = if (previousAlerts > 0 && !soundOnRepeats) QUIET_REPEATS else REMINDERS

internal object ReminderFeedback {
    private fun preferences(context: Context) =
        context.getSharedPreferences("reminder_feedback", Context.MODE_PRIVATE)

    fun soundOnRepeats(context: Context): Boolean {
        val prefs = preferences(context)
        if (prefs.contains(SOUND_ON_REPEATS)) return prefs.getBoolean(SOUND_ON_REPEATS, true)
        // Do not undo an explicit mute made in Android before this setting existed.
        val legacy = context.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(QUIET_REPEATS) ?: return true
        return legacy.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            !(Build.VERSION.SDK_INT >= 30 && legacy.hasUserSetSound() && legacy.sound == null)
    }

    fun restoreSound(context: Context, enabled: Boolean) =
        preferences(context).commitRestore { it.putBoolean(SOUND_ON_REPEATS, enabled) }

    fun setSoundOnRepeats(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean(SOUND_ON_REPEATS, enabled) }
    }

    fun ensureChannels(manager: NotificationManager) {
        if (manager.getNotificationChannel(REMINDERS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI, android.app.Notification.AUDIO_ATTRIBUTES_DEFAULT)
                    enableVibration(true)
                }
            )
        }
    }

    fun channelFor(context: Context, manager: NotificationManager, sent: Int): String? {
        if (!manager.areNotificationsEnabled()) return null
        val main = manager.getNotificationChannel(REMINDERS) ?: return null
        if (main.importance == NotificationManager.IMPORTANCE_NONE) return null
        if (sent == 0) return REMINDERS

        val quiet = manager.getNotificationChannel(QUIET_REPEATS)
        if (quiet?.importance == NotificationManager.IMPORTANCE_NONE) return null
        val channel = feedbackChannel(sent, soundOnRepeats(context))
        if (channel == QUIET_REPEATS && quiet == null) {
            manager.createNotificationChannel(
                NotificationChannel(QUIET_REPEATS, "Quiet repeats", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setSound(null, null)
                    enableVibration(main.shouldVibrate())
                }
            )
        }
        return channel
    }
}
