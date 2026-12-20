package org.helm

import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.*
import java.util.Locale
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) open = intent.data?.path?.removePrefix("/")
        setContent { Helm(open) { open = null } }
    }
    private var open by mutableStateOf<String?>(null)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open = intent.data?.path?.removePrefix("/")
    }
    override fun onResume() {
        super.onResume()
        Delivery.run(this)
        SleepSignals.reconcile(this)
    }
}


internal val types = listOf("Sleep","Nutrition","Fitness","Finance","Other")
internal fun Routine.frequency(locale: Locale) = when {
    monthDay > 0 -> "Monthly · day $monthDay"
    weekdays != 0 -> DayOfWeek.values().filter { weekdays and (1 shl (it.value-1)) != 0 }
        .joinToString { it.getDisplayName(TextStyle.SHORT,locale) }
    every > 1 -> "Every $every days"
    else -> "Daily"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Helm(notification: String?, handled: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.options()
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val theme = remember(version) { prefs.getString("theme", "Follow system") }
    val dark = when(theme) {
        "Follow system" -> isSystemInDarkTheme()
        "Light" -> false
        else -> true
    }
    val bg = when {
        !dark -> Color(0xfffafafa)
        theme == "Graphite" -> Color(0xff282828)
        theme == "Pitch Black (OLED)" -> Color.Black
        else -> Color(0xff141414)
    }
    val colors=helmColors(dark,bg)
    val view = androidx.compose.ui.platform.LocalView.current
    val activity=LocalActivity.current as MainActivity
    SideEffect {
        val window = activity.window
        val controller = androidx.core.view.WindowCompat.getInsetsController(window,view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
    val db = remember { Delivery.database(ctx).records() }
    var formatter by remember { mutableStateOf(ctx.timeFormat()) }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        formatter=ctx.timeFormat()
        now = ZonedDateTime.now()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        while(true) {
            now=ZonedDateTime.now()
            delay(60000-System.currentTimeMillis()%60000)
        }
    }
    val day = now.toLocalDate().toEpochDay()
    val taskList by remember { db.tasks() }.collectAsStateWithLifecycle(null)
    val rows by remember(day) { db.history(day-31,day) }.collectAsStateWithLifecycle(emptyList())
    val scheduled = taskList.orEmpty().filter { it.scheduledFor!=null }
    val tasks = taskList.orEmpty().filter { it.scheduledFor==null }
    val boundaries=scheduled.associate { it.group to checkNotNull(it.scheduledFor) }
    val taskGroups=tasks.associate { it.id to it.group }
    var page by rememberSaveable { mutableStateOf("Loading") }
    var type by rememberSaveable { mutableStateOf("") }
    var editId by rememberSaveable { mutableStateOf("") }
    var editingChange by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var generation by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf("") }
    var settingsParent by rememberSaveable { mutableStateOf("Settings") }
    var setupRestore by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(taskList) {
        if(taskList!=null) prefs.initializeCurrency(tasks,java.util.Locale.getDefault().country)
        if(taskList!=null && page=="Loading") {
            page=if(tasks.isEmpty() && !prefs.getBoolean("introduced",false)) "Guided setup" else "Today"
        }
    }
    fun exitSetup() {
        prefs.edit { putBoolean("introduced",true) }
        setupRestore=false
        page="Today"
    }
    val tabs=listOf("Today","Tasks","Insights")
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Delivery.run(ctx) }
    fun permissions() {
        if(Build.VERSION.SDK_INT>=33 && !ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    fun add() { saveFailed=false; type="Other"; editId=""; generation++ }
    fun edit(r:Routine) { saveFailed=false; editId=r.group; type=r.category; generation++ }
    fun back() {
        if(saving) return
        if(editingChange) editingChange=false
        else if(type.isNotEmpty()) { type=""; editId="" }
        else if(page=="Backup and restore" && setupRestore) {
            setupRestore=false
            page="Guided setup"
        } else page=when(page) {
            "Reminder access","Reminders" -> settingsParent
            "Monthly plan","Meal preferences","Sleep estimates" -> "Routine preferences"
            "Routine preferences","Backup and restore","Deleted tasks","Appearance","Reminders","Privacy" -> "Settings"
            else -> "Today"
        }
    }
    LaunchedEffect(notification,taskList!=null) {
        if(notification!=null && taskList!=null) {
            selected=notification
            handled()
        }
    }
    BackHandler(page!="Today" || type.isNotEmpty()) { back() }
    val failure by Delivery.error.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(failure) {
        failure?.let {
            snack.showSnackbar(it)
            Delivery.error.value=null
        }
    }
    val access=privacySession(prefs.getBoolean("guard",false),page=="Backup and restore")
    val pages=rememberSaveableStateHolder()
    MaterialTheme(colorScheme=colors,shapes=Shapes(small=shape,medium=shape,large=panel)) {
        CompositionLocalProvider(LocalFinancialAccess provides access,LocalClock provides formatter,LocalTextStyle provides LocalTextStyle.current.copy(
            fontFamily=helmFont,fontSize=16.sp,letterSpacing=0.sp)) {
            Scaffold(snackbarHost={ SnackbarHost(snack) },bottomBar={
                if(page in tabs) MainTabs(tabs,page) { page=it }
            }) { insets ->

                if(taskList == null || page=="Loading") {
                    Box(Modifier.fillMaxSize().padding(insets),contentAlignment=Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    return@Scaffold
                }
                if(page=="Guided setup") {
                    BoxWithConstraints(Modifier.padding(insets).fillMaxSize().imePadding()) {
                        Setup(tasks,version,maxHeight,{
                            setupRestore=true
                            page="Backup and restore"
                        }) { ask ->
                            exitSetup()
                            if(ask && !activity.isFinishing && !activity.isDestroyed) permissions()
                        }
                    }
                    return@Scaffold
                }
                @Composable fun Page() {
                    val scroll=rememberScrollState()
                    val locale=LocalLocale.current.platformLocale
                    Column(Modifier.padding(insets).fillMaxSize().imePadding()
                        .verticalScroll(scroll).padding(horizontal=edge,vertical=12.dp)) {
                        val subtitle=when(page) {
                            "Today" -> now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM",locale))
                            "Reminder access" -> "Check notifications and alarm permissions in Android."
                            else -> ""
                        }
                        if(page!="Insights") PageHeader(page,subtitle,::back,{page="Settings"},::add)
                        when(page) {
                            "Today" -> Today(now,tasks,rows.filter { o -> o.result!=null || o.movedDay!=null || o.sent>0 ||
                                o.day < (boundaries[taskGroups[o.task]] ?: Long.MAX_VALUE) },{selected=it},::add,{settingsParent="Today";page=it},snack)
                            "Tasks" -> TaskGroups(tasks,version,::add,::edit)
                            "Insights" -> Insights(tasks,day,scroll)
                            "Backup and restore" -> BackupScreen(setupRestore) { if(setupRestore) exitSetup() }
                            else -> Preferences(page,tasks,version) { if(page=="Settings") settingsParent="Settings"; page=it }
                        }
                    }
                }
                if(page in tabs || page=="Settings") pages.SaveableStateProvider(page) { Page() }
                else key(page) { Page() }
                if(type.isNotEmpty()) key(generation,editingChange) {
                    ModalBottomSheet(onDismissRequest=::back,containerColor=bg,
                        sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded)),
                        dragHandle=null) {
                        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal=edge).padding(top=12.dp,bottom=8.dp)) {
                            val old=tasks.filter { !it.deleted && it.group==editId }
                            val last=tasks.filter { it.category==type }.maxByOrNull { it.changedAt ?: 0L }
                            val pending=scheduled.filter { it.group==editId }
                            val date=pending.firstOrNull()?.scheduledFor
                            if(!editingChange && date!=null && !(type=="Finance" && access.locked)) {
                                Entry("Scheduled change",LocalDate.ofEpochDay(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) { editingChange=true }
                            }
                            if(saveFailed) Note("Couldn’t save your changes. Your entries are still here. Try again.")
                            Editor(type,if(editingChange && pending.isNotEmpty()) pending else old,last,saving,::back,
                                scheduledDay=if(editingChange) date else null,
                                cancelChange=if(editingChange && date!=null) {{
                                    Delivery.run(ctx,committed={
                                        Handler(Looper.getMainLooper()).post { editingChange=false }
                                    }) { it.cancelChange(pending.first().group) }
                                }} else null,
                                editLater=if(!editingChange && old.any { it.incomplete==null } && date==null) {{
                                    editingChange=true
                                }} else null,
                                editingChange=editingChange,allTasks=tasks) { draft, times, again, start ->
                                val origin=generation
                                val originalId=editId
                                saveFailed=false
                                saving=true
                                var saved=false
                                Delivery.run(ctx, committed={saved=true}, finished={
                                    Handler(Looper.getMainLooper()).post {
                                        saving=false
                                        saveFailed=!saved
                                        if(saved && generation==origin && editId==originalId &&
                                            !activity.isFinishing && !activity.isDestroyed) {
                                            editingChange=false
                                            editId=""
                                            type=""
                                            page="Tasks"
                                            if(again) add()
                                            permissions()
                                        }
                                    }
                                }) { records ->
                                    val current=records.allTasks().filter { it.group==originalId && !it.deleted && it.scheduledFor==null }
                                    if(start!=null) records.scheduleChange(originalId,draft,times,start)
                                    else {
                                        check(originalId.isEmpty() || current.isNotEmpty())
                                        records.replaceSlots(current,draft,times)
                                    }
                                }
                            }
                        }
                    }
                }
                if(selected.isNotEmpty()) {
                    val o=rows.find { it.key==selected }
                    val r=tasks.find { it.id==o?.task && !it.deleted }
                    if(o!=null && r!=null) key(o.key) {
                        OccurrenceSheet(r,o,edit=if(type.isEmpty()) {{ selected=""; edit(r) }} else null) { selected="" }
                    }
                }
            }
        }
    }
}

@Composable internal fun Entry(label:String,value:String,enabled:Boolean=true,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(enabled=enabled,onClick=click)
        .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value,Modifier.widthIn(max=160.dp),color=LocalContentColor.current.copy(alpha=.76f))
    }
}
