package org.helm

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.SleepSegmentEvent
import com.google.android.gms.location.SleepSegmentRequest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val DAY = 24 * 60 * MINUTE
private const val RETENTION = 90 * DAY

internal data class SleepInterval(val start:Long,val end:Long) {
    val duration get() = end-start
}

internal fun validSleepIntervals(intervals:List<SleepInterval>,after:Long,now:Long):List<SleepInterval> =
    intervals.filter { it.start>=maxOf(after,now-RETENTION) && it.end>it.start && it.end<=now+5*MINUTE &&
        it.duration in (30*MINUTE)..(20*60*MINUTE) }
        .distinct().sortedBy { it.start }

internal fun estimatedNights(intervals:List<SleepInterval>,zone:ZoneId):List<Night> {
    val mainSegments=mutableListOf<SleepInterval>()
    var overlapEnd=Long.MIN_VALUE
    for(interval in intervals.sortedBy { it.start }) {
        if(interval.start>=overlapEnd) {
            mainSegments.add(interval)
            overlapEnd=interval.end
        } else {
            if(interval.duration>mainSegments.last().duration) mainSegments[mainSegments.lastIndex]=interval
            overlapEnd=maxOf(overlapEnd,interval.end)
        }
    }
    return mainSegments.groupBy { Instant.ofEpochMilli(it.end).atZone(zone).toLocalDate().toEpochDay() }
        .map { (day,segments) -> Night(day,segments.maxOf { it.duration }) }.sortedBy { it.wakeDay }
}

internal object SleepSignals {
    const val ACTION = "org.helm.SLEEP_SEGMENT"
    private const val LEGACY_PERMISSION = "com.google.android.gms.permission.ACTIVITY_RECOGNITION"
    fun preferences(c:Context):SharedPreferences = c.getSharedPreferences("sleep_estimates",Context.MODE_PRIVATE)
    fun consented(c:Context) = preferences(c).getBoolean("enabled",false)
    fun available(c:Context) = GoogleApiAvailability.getInstance()
        .isGooglePlayServicesAvailable(c)==ConnectionResult.SUCCESS
    fun permitted(c:Context):Boolean {
        val permission=if(Build.VERSION.SDK_INT>=29) Manifest.permission.ACTIVITY_RECOGNITION else LEGACY_PERMISSION
        return ContextCompat.checkSelfPermission(c,permission)==PackageManager.PERMISSION_GRANTED
    }

    private fun pending(c:Context,flags:Int):PendingIntent? {
        val broadcast=Intent(c,SleepReceiver::class.java).setAction(ACTION)
        val mutable=if(Build.VERSION.SDK_INT>=31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(c,57,broadcast,mutable or flags)
    }

    fun read(c:Context):List<SleepInterval> =
        preferences(c).getStringSet("segments",emptySet()).orEmpty().mapNotNull { row ->
            val start=row.substringBefore(':').toLongOrNull()?:return@mapNotNull null
            val end=row.substringAfter(':').toLongOrNull()?:return@mapNotNull null
            SleepInterval(start,end)
        }.let { validSleepIntervals(it,0,System.currentTimeMillis()) }

    fun clear(c:Context) {
        preferences(c).edit {
            remove("segments")
            putLong("after",System.currentTimeMillis())
        }
    }

    fun record(c:Context,segments:List<SleepInterval>) {
        if(!consented(c) || !permitted(c)) return
        val prefs=preferences(c)
        val now=System.currentTimeMillis()
        val accepted=validSleepIntervals(segments,prefs.getLong("after",now),now)
        if(accepted.isEmpty()) return
        val history=validSleepIntervals(read(c)+accepted,0,now).takeLast(180)
        saveHistory(c,history)
    }

    private fun saveHistory(c:Context,history:List<SleepInterval>) {
        val prefs=preferences(c)
        val rows=history.map { "${it.start}:${it.end}" }.toSet()
        if(prefs.getStringSet("segments",emptySet())!=rows) prefs.edit { putStringSet("segments",rows) }
    }

    fun enable(c:Context) {
        if(!permitted(c) || !available(c)) return
        val prefs=preferences(c)
        if(!consented(c)) prefs.edit {
            putBoolean("enabled",true)
            putLong("after",System.currentTimeMillis())
        }
        reconcile(c)
    }

    @SuppressLint("MissingPermission")
    fun disable(c:Context) {
        registered=false
        preferences(c).edit {
            putBoolean("enabled",false)
            remove("registration")
        }
        val token=pending(c,PendingIntent.FLAG_NO_CREATE) ?: return
        try {
            if(available(c)) ActivityRecognition.getClient(c).removeSleepSegmentUpdates(token)
        } catch (_:SecurityException) {
            // Permission may have been revoked since registration.
        } finally {
            // Stop callbacks locally even if Play services cannot process the removal.
            token.cancel()
        }
    }

    private var inFlight:PendingIntent?=null
    private var registered=false

    // Share the existing system-broadcast lifetime while delivering reminders independently.
    fun restart(c:Context,complete:()->Unit) {
        val handler=Handler(Looper.getMainLooper())
        val finished=AtomicBoolean()
        val timeout=Runnable { if(finished.compareAndSet(false,true)) complete() }
        handler.postDelayed(timeout,8_000)
        reconcile(c,restart=true) {
            handler.removeCallbacks(timeout)
            timeout.run()
        }
    }

    @SuppressLint("MissingPermission")
    fun reconcile(context:Context,restart:Boolean=false,complete:()->Unit={}) {
        val c=context.applicationContext
        val prefs=preferences(c)
        if(prefs.contains("segments")) saveHistory(c,read(c))
        if(!consented(c)) {
            complete()
            return
        }
        if(!permitted(c) || !available(c)) {
            registered=false
            prefs.edit { remove("registration") }
            complete()
            return
        }
        if(restart) registered=false
        if(inFlight!=null || registered) {
            complete()
            return
        }
        val token=checkNotNull(pending(c,PendingIntent.FLAG_UPDATE_CURRENT))
        inFlight=token
        prefs.edit { putString("registration","connecting") }
        try {
            val request=SleepSegmentRequest(SleepSegmentRequest.SEGMENT_EVENTS_ONLY)
            ActivityRecognition.getClient(c).requestSleepSegmentUpdates(token,request).addOnCompleteListener { result ->
                inFlight=null
                if(consented(c) && pending(c,PendingIntent.FLAG_NO_CREATE)==token) {
                    registered=result.isSuccessful
                    prefs.edit { putString("registration",if(registered) "ready" else "error") }
                } else if(consented(c)) reconcile(c)
                complete()
            }
        } catch (_:SecurityException) {
            inFlight=null
            prefs.edit { putString("registration","error") }
            complete()
        }
    }
}

class SleepReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=SleepSignals.ACTION || !SleepSignals.consented(context) ||
            !SleepSignals.permitted(context)) return
        if(!SleepSegmentEvent.hasEvents(intent)) return
        val segments=try {
            SleepSegmentEvent.extractEvents(intent)
        } catch (_:RuntimeException) {
            return
        }
        SleepSignals.record(context,segments.filter { it.status==SleepSegmentEvent.STATUS_SUCCESSFUL }
            .map { SleepInterval(it.startTimeMillis,it.endTimeMillis) })
    }
}

@Composable private fun sleepRevision(prefs:SharedPreferences):Int {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> version++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return version
}

@Composable internal fun SleepSettings() {
    val c=LocalContext.current
    val prefs=SleepSignals.preferences(c)
    val version=sleepRevision(prefs)
    var available by remember { mutableStateOf(SleepSignals.available(c)) }
    var permitted by remember { mutableStateOf(SleepSignals.permitted(c)) }
    var denied by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val enabled=remember(version) { SleepSignals.consented(c) }
    val status=remember(version) { prefs.getString("registration",null) }
    val saved=remember(version) { SleepSignals.read(c).isNotEmpty() }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted=granted
        denied=!granted
        if(granted) SleepSignals.enable(c)
    }
    LifecycleResumeEffect(Unit) {
        available=SleepSignals.available(c)
        permitted=SleepSignals.permitted(c)
        SleepSignals.reconcile(c)
        onPauseOrDispose {}
    }
    fun connect() {
        if(permitted) SleepSignals.enable(c)
        else if(Build.VERSION.SDK_INT>=29) request.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        else denied=true
    }
    if(available || enabled) Toggle("Estimate sleep with Android",enabled) { turnOn ->
        denied=false
        if(!turnOn) SleepSignals.disable(c)
        else if(available) connect()
    }
    Note("Google Play services uses movement and light to estimate sleep. Helm keeps up to 90 days of estimates on this phone.")
    when {
        !available -> Note("Sleep estimates need an up-to-date version of Google Play services.")
        (enabled || denied) && !permitted -> {
            Note("Allow Physical activity to estimate sleep. Your reminders work without it.")
            if(Build.VERSION.SDK_INT>=29) TextButton(::connect) { Text("Allow access") }
            TextButton({
                c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package",c.packageName,null)))
            }) { Text("Open Android settings") }
        }
        enabled && status=="error" -> {
            Note("Couldn’t connect to Google Play services.")
            TextButton(::connect) { Text("Try again") }
        }
        enabled && status=="connecting" -> Note("Connecting…")
        enabled -> Note("Estimates can arrive after you wake up. Using your phone or leaving a video playing can affect them.")
    }
    if(saved) TextButton({clear=true}) { Text("Clear sleep estimates") }
    if(clear) AlertDialog(onDismissRequest={clear=false},title={Text("Clear sleep estimates?")},
        text={Text("This removes saved estimates from this phone. Your bedtime and wake-up history stays in Insights.")},
        confirmButton={TextButton({SleepSignals.clear(c);clear=false}) { Text("Clear estimates") }},
        dismissButton={TextButton({clear=false}) { Text("Cancel") }})
}

@Composable internal fun AndroidSleepInsights(start:Long,end:Long,details:Boolean) {
    val c=LocalContext.current
    val prefs=SleepSignals.preferences(c)
    val revision=sleepRevision(prefs)
    val segments=remember(revision) { SleepSignals.read(c) }
    val zone=ZoneId.systemDefault()
    val estimates=remember(segments,zone,start,end) {
        estimatedNights(segments,zone).filter { it.wakeDay in start..end }
    }
    if(estimates.isEmpty() && !SleepSignals.consented(c)) return
    Section("Android sleep estimate")
    if(estimates.isEmpty()) {
        Note("No estimates for these dates. Check Sleep estimates in Settings.")
        return
    }
    Entry("Average estimate",durationText(estimates.sumOf { it.elapsed }/estimates.size),false) {}
    Note(if(estimates.size==1) "Based on the longest sleep estimate for 1 day." else "Based on ${estimates.size} days. Each day counts only the longest period of sleep detected.")
    if(details) {
        val format=DateTimeFormatter.ofPattern("d MMM uuuu",androidx.compose.ui.platform.LocalLocale.current.platformLocale)
        estimates.asReversed().forEach {
            Entry(java.time.LocalDate.ofEpochDay(it.wakeDay).format(format),durationText(it.elapsed),false) {}
        }
    }
}
