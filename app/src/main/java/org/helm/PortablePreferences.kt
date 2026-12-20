package org.helm

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.*

internal const val REVIEW_ALLERGIES = "meal.review"
private const val REPEAT_SOUND = "feedback.repeat"

// Room commits the restore and this small, single-use journal together. Replay is
// idempotent if Android terminates Helm between the two preference writes.
@Entity
class PendingProfile(@PrimaryKey val id: Int = 1, val payload: ByteArray?)

private val switches = setOf("repeat", "private", "setup.fitness", "setup.meals", "setup.prep", REVIEW_ALLERGIES, REPEAT_SOUND)
private val labels = setOf("theme", "diet", "meal.country", "meal.goal", "meal.activity", "setup.goal", FINANCE_CURRENCY)
private val sets = setOf("avoid", "likes", "allergies")
private val bounds = mapOf("attempts" to 1..99, "interval" to 1..1440, "budget" to 0..999,
    "cook" to 0..180, "meal.height" to 0..240, "meal.weight" to 0..350, "setup.mask" to 0..127)
private val planField = Regex("""(income|expenses|savings)(\.[A-Z]{3})?""")

private fun portable(key: String) =
    key in switches || key in labels || key in sets || key in bounds || key == "flexUntil" ||
        key.startsWith("expand.") && key.removePrefix("expand.") in types ||
        key.startsWith("meal.budget.") && MealCountry.entries.any { key == "meal.budget.${it.name}" } ||
        planField.matches(key) && validCurrency(key.substringAfter('.', DEFAULT_CURRENCY))

// KTX edit(commit = true) discards the result. Keep the restore journal until
// both preference files confirm a successful synchronous write on the worker.
@SuppressLint("UseKtx", "ApplySharedPref")
internal fun SharedPreferences.commitRestore(write: (SharedPreferences.Editor) -> Unit) {
    val editor = edit()
    write(editor)
    check(editor.commit()) { "Could not persist restored settings" }
}

internal object PortablePreferences {
    const val LIMIT = 256 * 1024

    fun capture(c: Context): ByteArray {
        val prefs = c.options()
        val values = prefs.all.filterKeys(::portable).toMutableMap()
        values[REPEAT_SOUND] = ReminderFeedback.soundOnRepeats(c)
        // An explicit empty list is different from a legacy file without an allergy profile.
        values["allergies"] = prefs.getStringSet("allergies", emptySet()).orEmpty()
        values[FINANCE_CURRENCY] = prefs.financeCurrency()
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(values.size)
            for ((key, value) in values.toSortedMap()) {
                out.writeUTF(key)
                when (value) {
                    is String -> out.writeUTF(value)
                    is Boolean -> out.writeBoolean(value)
                    is Long -> out.writeLong(value)
                    is Int -> out.writeInt(value)
                    is Set<*> -> {
                        out.writeInt(value.size)
                        value.map { it as String }.sorted().forEach(out::writeUTF)
                    }
                    else -> error("Unsupported preference")
                }
            }
        }
        return bytes.toByteArray().also { decode(it) }
    }

    fun decode(bytes: ByteArray): Map<String, Any> {
        require(bytes.size in 1..LIMIT)
        val values = mutableMapOf<String, Any>()
        DataInputStream(bytes.inputStream()).use { input ->
            repeat(input.readInt().also { require(it in 1..1024) }) {
                val key = input.readUTF()
                require(portable(key) && key !in values)
                values[key] = when {
                    key in switches || key.startsWith("expand.") -> input.readBoolean()
                    key == "flexUntil" -> input.readLong().also {
                        require(it == Long.MAX_VALUE || it == Long.MIN_VALUE || it in 0..1000000)
                    }
                    key in sets -> buildSet {
                        repeat(input.readInt().also { require(it in 0..512) }) {
                            add(input.readUTF().also { require(it.length in 1..256) })
                        }
                    }
                    key in bounds || key.startsWith("meal.budget.") -> input.readInt().also {
                        require(it in (bounds[key] ?: 0..999))
                    }
                    else -> input.readUTF().also {
                        require(it.length <= 256)
                        if (key == FINANCE_CURRENCY) require(validCurrency(it))
                        if (planField.matches(key) && it.isNotBlank())
                            require(money(it, code=key.substringAfter('.', DEFAULT_CURRENCY)) != null)
                    }
                }
            }
            require(input.available() == 0 && "allergies" in values && REPEAT_SOUND in values)
        }
        return values
    }

    fun applyPending(c: Context, db: Records) {
        val pending = db.pendingProfile() ?: return
        val prefs = c.options()
        val values = pending.payload?.let(::decode)
        if (values != null) ReminderFeedback.restoreSound(c, values.getValue(REPEAT_SOUND) as Boolean)
        prefs.commitRestore { editor ->
            if (values == null) {
                editor.putBoolean(REVIEW_ALLERGIES, true)
            } else {
                val hideOnLockScreen = prefs.getBoolean("private", false)
                prefs.all.keys.filter(::portable).forEach(editor::remove)
                for ((key,value) in values) {
                    if (key == REPEAT_SOUND) continue
                    when (value) {
                        is String -> editor.putString(key,value)
                        is Boolean -> editor.putBoolean(key,value)
                        is Long -> editor.putLong(key,value)
                        is Int -> editor.putInt(key,value)
                        is Set<*> -> editor.putStringSet(key,value.filterIsInstance<String>().toSet())
                    }
                }
                // Importing a less restrictive profile must not expose reminders on this phone.
                if (hideOnLockScreen) editor.putBoolean("private", true)
            }
            // These cached suggestions refer to the old tasks, never to the incoming schedule.
            prefs.all.keys.filter { it.startsWith("dish.") || it.startsWith("setup.bill.") }.forEach(editor::remove)
        }
        db.clearPendingProfile()
    }
}
