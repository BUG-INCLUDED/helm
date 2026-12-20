package org.helm

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import androidx.core.net.toUri
import android.os.Build
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.*
import java.util.concurrent.Executors

@Dao
interface Records {
    @Upsert fun stageProfile(profile: PendingProfile)
    @Query("SELECT * FROM PendingProfile WHERE id=1") fun pendingProfile(): PendingProfile?
    @Query("DELETE FROM PendingProfile") fun clearPendingProfile()
    @Query("SELECT EXISTS(SELECT 1 FROM PendingProfile)") fun restorePending(): Flow<Boolean>
    @Query("SELECT * FROM Routine ORDER BY rowid") fun allTasks(): List<Routine>
    @Query("SELECT * FROM Occurrence") fun allOccurrences(): List<Occurrence>
    @Query("DELETE FROM Occurrence") fun clearHistory()
    @Query("DELETE FROM Routine") fun clearTasks()
    @Query("SELECT * FROM Routine ORDER BY rowid") fun tasks(): Flow<List<Routine>>
    @Query("SELECT * FROM Occurrence WHERE COALESCE(movedDay,day) BETWEEN :start AND :end OR result IS NULL")
    fun history(start: Long, end: Long): Flow<List<Occurrence>>
    @Query("SELECT * FROM Routine WHERE deleted = 0 AND incomplete IS NULL AND scheduledFor IS NULL") fun active(): List<Routine>
    @Query("SELECT * FROM Occurrence WHERE result IS NULL") fun pending(): List<Occurrence>
    @Query("SELECT * FROM Occurrence WHERE task=:id AND day=:day")
    fun find(id: String, day: Long): Occurrence?
    @Query("DELETE FROM Occurrence WHERE task=:id AND result IS NULL")
    fun clearPending(id: String)
    @Query("UPDATE Occurrence SET originalMinute=:minute, label=:label WHERE task=:id AND originalMinute IS NULL")
    fun snapshot(id: String, minute: Int, label: String)
    @Query("SELECT * FROM Routine WHERE id=:id") fun task(id: String): Routine?
    @Query("SELECT * FROM Occurrence WHERE task=:task AND result IS NULL ORDER BY day")
    fun upcoming(task: String): List<Occurrence>
    @Query("DELETE FROM Occurrence WHERE task=:id") fun deleteTaskHistory(id:String)
    @Query("DELETE FROM Routine WHERE id=:id") fun deleteTask(id:String)
    @Query("SELECT COUNT(*) FROM Occurrence WHERE task=:id AND result='DONE'")
    fun confirmed(id:String): Int
    @Query("SELECT task, COUNT(*) AS total FROM Occurrence JOIN Routine ON Routine.id=Occurrence.task WHERE Routine.payment=1 AND result='DONE' GROUP BY task")
    fun paymentCounts(): Flow<List<PaymentCount>>
    @Query("SELECT * FROM Routine WHERE scheduledFor IS NOT NULL") fun scheduled(): List<Routine>
    @Query("DELETE FROM Routine WHERE family=:group AND scheduledFor IS NOT NULL")
    fun cancelChange(group:String)
    @Upsert fun save(r: Routine)
    @Upsert fun store(o: Occurrence)
}

data class PaymentCount(val task:String, val total:Int)

@Database(entities = [Routine::class, Occurrence::class, PendingProfile::class], version = 8, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)])
abstract class Store : RoomDatabase() {
    abstract fun records(): Records
}

class Alerts : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = goAsync()
        val resumeSleep = SleepSignals.consented(context) &&
            (intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED)
        val pending = java.util.concurrent.atomic.AtomicInteger(if(resumeSleep) 2 else 1)
        fun finish() { if(pending.decrementAndGet()==0) token.finish() }
        if(resumeSleep) SleepSignals.restart(context,::finish)
        val path = intent.data?.pathSegments
        val grouped = intent.action == "dismiss-child"
        fun respond() {
            // Android gives no dismissal reason. Only infer a swipe when a sibling remains.
            val individual = !grouped || runCatching {
                val group = intent.getStringExtra("group") ?: return@runCatching false
                val active = context.getSystemService(NotificationManager::class.java).activeNotifications
                val children = active.filter { it.id == 1 && it.notification.group == group }
                children.isNotEmpty() && children.none { it.tag == path?.joinToString("/") }
            }.getOrDefault(false)
            Delivery.run(context, ::finish) { db ->
                if (!individual || path == null || path.size !in 2..3) return@run
                val target = db.find(path[0], path[1].toLongOrNull() ?: return@run) ?: return@run
                val outcome = when (intent.action) {
                    "done" -> Result.DONE
                    "skip" -> Result.SKIPPED
                    "dismiss-child" -> {
                        if (target.sent != intent.getIntExtra("attempt", -1)) return@run
                        Result.SKIPPED
                    }
                    else -> return@run
                }
                if (target.key == path.joinToString("/") && target.sent > 0 && target.result == null) {
                    db.resolve(target, outcome, flexible = context.options().isFlexible())
                }
            }
        }
        // Let Android finish removing the whole batch before checking for siblings.
        if (grouped) android.os.Handler(context.mainLooper).postDelayed({ respond() }, 600)
        else respond()
    }
}

object Delivery {
    val error = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val executor = Executors.newSingleThreadExecutor()
    private var instance: Store? = null
    @Synchronized fun database(c: Context): Store = instance ?: Room.databaseBuilder(
        c.applicationContext, Store::class.java, "helm.db"
    ).build().also { instance = it }

    fun run(context: Context, finished: () -> Unit = {}, committed: () -> Unit = {}, change: (Records) -> Unit = {}) {
        val c = context.applicationContext
        executor.execute {
            try {
                val store = database(c)
                val db = store.records()
                store.runInTransaction(Runnable {
                    PortablePreferences.applyPending(c, db)
                    db.applyScheduleChanges(LocalDate.now())
                    change(db)
                })
                PortablePreferences.applyPending(c, db)
                committed()
                refresh(c, db)
            } catch (e: Exception) {
                android.util.Log.e("Helm", "Reminder update failed: " + e.javaClass.simpleName)
                error.value = "Couldn’t update reminders. Check your schedule in Tasks and try again."
            } finally { finished() }
        }
    }

    private fun intent(c: Context, verb: String, key: String): PendingIntent =
        PendingIntent.getBroadcast(c, 0, Intent(c, Alerts::class.java)
            .setAction(verb).setData("helm://alert/$key".toUri()), PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(c: Context, time: Long) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val pi = intent(c, "wake", "wake")
        if (time == Long.MAX_VALUE) return alarms.cancel(pi)
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
                return
            }
        } catch (_: SecurityException) { /* Access can change after the check. */ }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
    }

    internal fun refresh(c: Context, db: Records) {
        val nm = c.getSystemService(NotificationManager::class.java)
        ReminderFeedback.ensureChannels(nm)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val now = System.currentTimeMillis()
        val tasks = db.active().filterNot { r ->
            val paid = r.installments != null && db.confirmed(r.id) >= r.installments
            if (paid) db.clearPending(r.id)
            paid
        }.associateBy { it.id }
        val keep = mutableSetOf<String>()
        val boundaries=db.scheduled().associate { it.group to checkNotNull(it.scheduledFor) }
        var wake = boundaries.values.minOrNull()?.let {
            LocalDate.ofEpochDay(it).atStartOfDay(zone).toInstant().toEpochMilli()
        } ?: Long.MAX_VALUE
        val relaxed = c.options().isFlexible(today)
        for (r in tasks.values) {
            var date = r.firstDate(today)
            while (true) {
                val day = date.toEpochDay()
                if(day >= (boundaries[r.group] ?: Long.MAX_VALUE)) break
                val occurrence = db.find(r.id, day) ?: r.newOccurrence(day).also { db.store(it) }
                if (occurrence.result == null && occurrence.date > today.toEpochDay() && date > today) break
                date = r.next(date.plusDays(1))
            }
        }
        val pending = db.pending().mapNotNull { o -> tasks[o.task]?.takeIf { r ->
            o.day < (boundaries[r.group] ?: Long.MAX_VALUE) || o.movedDay!=null || o.sent>0
        }?.let { it to o } }
        val concurrent = pending.groupingBy { (r, o) -> o.dueAt(r,zone) }.eachCount()
        val audible = mutableSetOf<Long>()
        val postedGroups = mutableMapOf<String, Int>()
        val postedTags = mutableSetOf<String>()
        for ((r, original) in pending) {
            var o = original
            val due = o.dueAt(r, zone)
            val prep = r.prepMinutes
            if (prep != null && o.prepSent != true && o.sent == 0 && due > now) {
                val prepTime = due - prep * MINUTE
                if (prepTime > now) {
                    wake = minOf(wake, prepTime)
                } else {
                    if (now - prepTime < 30 * MINUTE && (r.changedAt ?: 0) <= prepTime)
                        post(c,nm,r,o,prep = true)
                    o = o.copy(prepSent = true)
                    db.store(o)
                }
            }
            if (o.prepSent == true && due > now) keep.add("prep/" + o.key)
            if (plan(r,o,now,zone) == Step.Post) {
                if (o.flexible == null) o = o.copy(flexible = relaxed)
                val group = if ((concurrent[due] ?: 0) > 1) "due/$due" else null
                o = if (post(c,nm,r,o,group = group,quiet = !audible.add(due)))
                    o.copy(sent=o.sent+1,last=now).also {
                        val expected = if (o.sent == 0) due else o.last + r.interval * MINUTE
                        PostingLog.record(c, now, expected)
                    }
                else o.finish(if (o.sent == 0) Result.UNDELIVERED else Result.UNANSWERED,now)
                if (group != null && o.result==null) {
                    postedGroups[group]=(postedGroups[group] ?: 0)+1
                    postedTags.add(o.key)
                }
                db.store(o)
            }
            when (val step = plan(r,o,now,zone)) {
                is Step.Wait -> {
                    wake = minOf(wake,step.until)
                    if (o.sent > 0) keep.add(o.key)
                }
                is Step.Close -> db.store(o.finish(step.reason,now))
                else -> Unit
            }
        }
        schedule(c,wake)
        // A just-posted child can take time to appear in activeNotifications.
        // Count pending, already-posted children directly for the first summary.
        val groups = postedGroups.toMutableMap()
        for (n in nm.activeNotifications) {
            if (n.id != 1) continue
            if (n.tag !in keep) nm.cancel(n.tag,1)
            else if(n.tag !in postedTags) n.notification.group?.takeIf { it.startsWith("due/") }?.let {
                groups[it] = (groups[it] ?: 0) + 1
            }
        }
        updateSummaries(c,nm,groups)
    }

    @SuppressLint("MissingPermission")
    private fun updateSummaries(databaseContext: Context, nm: NotificationManager, groups: Map<String,Int>) {
        nm.activeNotifications.filter { it.id == 2 && it.tag !in groups }.forEach { nm.cancel(it.tag,2) }
        for ((name,count) in groups) {
            if (!nm.areNotificationsEnabled()) continue
            val summary = Notification.Builder(databaseContext, REMINDERS)
                .setSmallIcon(R.drawable.mark).setGroup(name).setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                .setContentTitle(if (count==1) "1 reminder" else "$count reminders")
                .setOnlyAlertOnce(true).build()
            nm.notify(name,2,summary)
        }
    }

    @SuppressLint("MissingPermission")
    private fun post(c: Context, nm: NotificationManager, r: Routine, o: Occurrence,
                     group: String? = null, quiet: Boolean = false, prep: Boolean = false): Boolean {
        val channel = ReminderFeedback.channelFor(c,nm,o.sent) ?: return false
        fun action(verb: String,label: String) =
            Notification.Action.Builder(null as android.graphics.drawable.Icon?,label,intent(c,verb,o.key)).build()
        val open = PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java)
            .setData("helm://detail/${o.key}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        val time = c.timeFormat().atMinute(o.minuteOf(r))
        val hide = c.options().getBoolean("private",false) || r.financial
        val card = Notification.Builder(c,channel)
            .setSmallIcon(R.drawable.mark)
            .setContentTitle(when {
                r.checkIn -> "Monthly check-in"
                r.payment -> "Payment reminder"
                prep -> "Prepare " + r.title
                else -> r.title
            })
            .setContentText(when {
                r.financial -> "Open Helm to view details"
                prep -> "Meal at $time"
                else -> time
            })
            .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open)
            .setVisibility(if (hide) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE)
        if (group != null) card.setGroup(group).setGroupAlertBehavior(
            if (quiet) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_CHILDREN)
        if (prep) {
            card.setTimeoutAfter(maxOf(1L,o.dueAt(r, ZoneId.systemDefault())-System.currentTimeMillis()))
        } else {
            if (!r.financial) card.addAction(action("done","Done")).addAction(action("skip","Skip"))
            if (group == null) card.setDeleteIntent(intent(c,"skip",o.key))
            else card.setDeleteIntent(PendingIntent.getBroadcast(c, o.sent + 1,
                Intent(c, Alerts::class.java).setAction("dismiss-child").setData("helm://alert/${o.key}".toUri())
                    .putExtra("group",group).putExtra("attempt",o.sent + 1),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val last = o.sent+1 >= r.attempts || (o.flexible == true && !r.financial)
            card.setTimeoutAfter((if(last) 30 else r.interval+30)*MINUTE)
        }
        val tag = if (prep) "prep/"+o.key else o.key
        return try { nm.notify(tag,1,card.build()); true } catch (_: SecurityException) { false }
    }
}
