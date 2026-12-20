package org.helm

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.*
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.net.toUri
import java.time.*
import java.time.format.*
import kotlinx.coroutines.delay

@Composable
private fun ReminderSoundSettings() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(ReminderFeedback.soundOnRepeats(context)) }

    Entry("Android sound and vibration", "›") {
        val settings = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, REMINDERS)
        try {
            context.startActivity(settings)
        } catch (_: android.content.ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    Toggle("Play sound on repeat alerts",enabled) {
        ReminderFeedback.setSoundOnRepeats(context,it)
        enabled=it
    }
}

@Composable
internal fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
        .toggleable(value=checked,role=Role.Switch,onValueChange=onChange),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,onCheckedChange=null,colors=SwitchDefaults.colors(
            checkedTrackColor=MaterialTheme.colorScheme.primary,
            checkedThumbColor=MaterialTheme.colorScheme.onPrimary,
            uncheckedTrackColor=Color.Transparent,
            uncheckedThumbColor=MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

@Composable internal fun Note(text: String) {
    Text(text,Modifier.padding(vertical=6.dp),fontSize=14.sp,
        color=MaterialTheme.colorScheme.onSurfaceVariant,lineHeight=20.sp)
}

@Composable internal fun Section(title: String) {
    HorizontalDivider(Modifier.padding(vertical=12.dp))
    Text(title,Modifier.padding(bottom=6.dp).semantics { heading() },fontSize=15.sp,fontWeight=FontWeight.SemiBold)
}

internal fun chooseDate(c: Context, initial: LocalDate, min: LocalDate?=null,
                        selected: (LocalDate) -> Unit) {
    DatePickerDialog(c,{_,y,m,d -> selected(LocalDate.of(y,m+1,d)) },
        initial.year,initial.monthValue-1,initial.dayOfMonth).apply {
        if(min!=null) datePicker.minDate=min.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.show()
}

@Composable internal fun Preferences(page: String, tasks: List<Routine>, version: Int, navigate: (String)->Unit) {
    val c = LocalContext.current
    val prefs = c.options()
    val formatter=LocalClock.current
    val flexible = prefs.isFlexible()
    val theme = prefs.getString("theme","Follow system")!!
    val total = prefs.getInt("attempts",3)
    val interval = prefs.getInt("interval",5)
    val repeated = prefs.getBoolean("repeat",true)
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalLocale.current.platformLocale)
    fun flexibleUntil(end: Long) {
        prefs.edit { putLong("flexUntil",end) }
        Delivery.run(c)
    }
    when(page) {
        "Settings" -> {
            val access=reminderAccess()
            GroupTitle("Reminders")
            ItemRow("Reminder access","Android notifications and alarms",if(access==AlertAccess.On) "On" else "Off") { navigate("Reminder access") }
            ItemRow("Notifications",if(repeated) "$total alerts · $interval min apart" else "One alert") { navigate("Reminders") }
            Toggle("Flexible mode",flexible) { flexibleUntil(if(it) Long.MAX_VALUE else Long.MIN_VALUE) }
            GroupTitle("Preferences")
            ItemRow("Appearance","",theme) { navigate("Appearance") }
            ItemRow("Task preferences","Meals, sleep and finances") { navigate("Routine preferences") }
            ItemRow("Guided setup","Choose from suggested tasks") { navigate("Guided setup") }
            GroupTitle("Data & privacy")
            ItemRow("Backup and restore","Encrypted backups") { navigate("Backup and restore") }
            ItemRow("Privacy","Financial details and lock screen") { navigate("Privacy") }
            ItemRow("Deleted tasks","Restore or delete permanently") { navigate("Deleted tasks") }
            Note("Helm "+BuildConfig.VERSION_NAME)
        }
        "Routine preferences" -> {
            ItemRow("Meal preferences","Diet, allergies and suggestions") { navigate("Meal preferences") }
            ItemRow("Sleep estimates","Use your phone to estimate sleep") { navigate("Sleep estimates") }
            if(Build.VERSION.SDK_INT>=30) ItemRow("Monthly plan","Currency, income, expenses and savings") { navigate("Monthly plan") }
            Note("To set a fitness goal, open a workout in Tasks.")
        }
        "Reminder access" -> SystemAccess()
        "Appearance" -> {
            listOf("Follow system","Light","Graphite","Carbon","Pitch Black (OLED)").forEach { option ->
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).selectable(theme==option,role=Role.RadioButton) {
                    prefs.edit { putString("theme",option) }
                },verticalAlignment=Alignment.CenterVertically) {
                    Text(option,Modifier.weight(1f))
                    RadioButton(theme==option,onClick=null)
                }
            }
            Note("Follow system uses Carbon when dark mode is on and Light when it’s off.")
        }
        "Reminders" -> {
            Toggle("Repeat notifications",repeated) { prefs.edit { putBoolean("repeat",it) } }
            if(repeated) {
                NumberOption("Time between alerts",interval,1..1440," min") { prefs.edit { putInt("interval",it) } }
                NumberOption("Total alerts",total,2..99,"") { prefs.edit { putInt("attempts",it) } }
            }
            Note((if(repeated) "The total includes the first alert. " else "") +
                "New tasks use the last settings in their category. Existing tasks won’t change.")
            Section("Sound and vibration")
            ReminderSoundSettings()
            Section("Flexible mode")
            Toggle("Use flexible mode",flexible) { flexibleUntil(if(it) Long.MAX_VALUE else Long.MIN_VALUE) }
            if(flexible) {
                val until = prefs.getLong("flexUntil",Long.MAX_VALUE)
                val date = if(until==Long.MAX_VALUE) null else LocalDate.ofEpochDay(until)
                Entry("Ends",date?.format(dateFormat)?:"Until turned off") {
                    chooseDate(c,date?:LocalDate.now(),LocalDate.now()) { flexibleUntil(it.toEpochDay()) }
                }
                if(date!=null) Entry("Remove end date","") { flexibleUntil(Long.MAX_VALUE) }
            }
            Note("One alert per reminder. Finance keeps its usual alerts. These days don’t count towards completion rates.")
            HorizontalDivider()
            Entry("Reminder access","›") { navigate("Reminder access") }
        }
        "Sleep estimates" -> SleepSettings()
        "Meal preferences" -> MealPreferences()
        "Monthly plan" -> if(LocalFinancialAccess.current.locked) UnlockFinance() else MonthlyPlan(tasks)
        "Deleted tasks" -> {
            val deleted=tasks.filter { it.deleted && !it.historyOnly }.sortedByDescending { it.retiredAt }
            if(deleted.isEmpty()) Note("No deleted tasks")
            val locked=LocalFinancialAccess.current.locked
            var confirming by rememberSaveable { mutableStateOf<String?>(null) }
            if(locked && deleted.any { it.financial }) UnlockFinance()
            val visible=deleted.filterNot { locked && it.financial }
            visible.forEach { r ->
                val date=r.retiredAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dateFormat) }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Entry(r.title+" · "+formatter.atMinute(r.minute)+(date?.let { "\n$it" }?:""),"Restore") {
                            Delivery.run(c) { it.restore(r) }
                        }
                    }
                    IconButton(onClick={confirming=r.id},modifier=Modifier.semantics {
                        contentDescription="Permanently delete ${r.title} at ${formatter.atMinute(r.minute)}"
                    }) { Text("⋯") }
                }
            }
            visible.firstOrNull { it.id==confirming }?.let { r ->
                AlertDialog(
                    onDismissRequest={confirming=null},
                    title={Text(if(r.payment) "Delete this bill schedule permanently?" else "Delete this task permanently?")},
                    text={
                        Text(buildString {
                            append(r.title+" · "+formatter.atMinute(r.minute)+"\n\n")
                            append(if(r.payment) "You can’t restore this schedule. Past reminders and recorded payments will stay in Insights."
                                else "This deletes the task and its history from this phone. Insights will update. You can’t undo this.")
                            append(" Older backups may still include it.")
                        })
                    },
                    confirmButton={
                        TextButton({
                            confirming=null
                            Delivery.run(c) { it.deletePermanently(r) }
                        }) { Text("Delete permanently",color=MaterialTheme.colorScheme.error) }
                    },
                    dismissButton={TextButton({confirming=null}) { Text("Cancel") }}
                )
            }
        }
        "Privacy" -> {
            Toggle("Hide reminders on the lock screen",prefs.getBoolean("private",false)) {
                prefs.edit { putBoolean("private",it) }
            }
            Note("Applies to new alerts. Helm always hides financial reminders on the lock screen.")
            if(Build.VERSION.SDK_INT>=30) {
                Toggle("Protect financial details",prefs.getBoolean("guard",false)) { enable ->
                    confirmPayment(c,if(enable) "Protect financial details" else "Remove financial protection",
                        { Delivery.error.value=it }) { prefs.edit { putBoolean("guard",enable) } }
                }
                Note("Unlock to see financial details when you return to Helm. This also blocks screenshots and screen recording throughout the app.")
            }
        }
    }
}

internal enum class AlertAccess { AppOff, ChannelOff, On }

@Composable internal fun reminderAccess():AlertAccess {
    val manager=LocalContext.current.getSystemService(NotificationManager::class.java)
    fun read()=when {
        !manager.areNotificationsEnabled() -> AlertAccess.AppOff
        manager.getNotificationChannel(REMINDERS)?.importance==NotificationManager.IMPORTANCE_NONE -> AlertAccess.ChannelOff
        else -> AlertAccess.On
    }
    var access by remember { mutableStateOf(read()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        access=read()
        onPauseOrDispose {}
    }
    return access
}

@Composable internal fun SystemAccess() {
    val c = LocalContext.current
    val access=reminderAccess()
    var exact by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        exact = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        onPauseOrDispose { }
    }
    Entry("App notifications",if(access==AlertAccess.AppOff) "Off" else "Allowed") {
        c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName))
    }
    if(access!=AlertAccess.AppOff) Entry("Reminder notifications",if(access==AlertAccess.ChannelOff) "Off" else "Allowed") {
        try {
            c.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName).putExtra(Settings.EXTRA_CHANNEL_ID,REMINDERS))
        } catch (_:android.content.ActivityNotFoundException) {
            c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName))
        }
    }
    if(Build.VERSION.SDK_INT>=31) {
        Entry("Alarms & reminders",if(exact) "Allowed" else "Approximate") {
            val i=Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,("package:"+c.packageName).toUri())
            try { c.startActivity(i) } catch (_: android.content.ActivityNotFoundException) {
                c.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        if(!exact) Note("Android may delay alerts. Allow Alarms & reminders for more precise timing.")
    }
}

@Composable internal fun NumberOption(label:String, value:Int, limits:IntRange, suffix:String, save:(Int)->Unit) {
    var edit by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable(value) { mutableStateOf(value.toString()) }
    Entry(label,if(limits.first==0 && value==0) "No limit" else "$value$suffix") { text=value.toString(); edit=true }
    if(edit) AlertDialog(
        onDismissRequest={edit=false},title={Text(label)},
        text={ NumericField(text,"${limits.first}–${limits.last}$suffix") { text=it } },
        confirmButton={ TextButton({save(text.toInt()); edit=false},enabled=text.toIntOrNull()?.let { it in limits }==true){Text("Save")} },
        dismissButton={TextButton({edit=false}) {Text("Cancel")}}
    )
}

@Composable internal fun NumericField(value:String,label:String,decimal:Boolean=false,signed:Boolean=false,onValue:(String)->Unit) {
    OutlinedTextField(value,onValue,Modifier.fillMaxWidth().padding(vertical=4.dp),
        label={Text(label)},singleLine=true,keyboardOptions=KeyboardOptions(
            keyboardType=if(signed) KeyboardType.Text else if(decimal) KeyboardType.Decimal else KeyboardType.Number))
}
