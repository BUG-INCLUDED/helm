package org.helm

import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

internal fun minuteOfDay(hour:String,minute:String,twelve:Boolean,pm:Boolean):Int? {
    val h=hour.toIntOrNull() ?: return null
    val m=minute.toIntOrNull() ?: return null
    if(m !in 0..59 || h !in (if(twelve) 1..12 else 0..23)) return null
    return (if(twelve) h%12 + if(pm) 12 else 0 else h)*60+m
}

private data class ClockRequest(val title:String,val minute:Int,val apply:(Int)->Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun rememberTimeChooser():(String,Int,(Int)->Unit)->Unit {
    var request by remember { mutableStateOf<ClockRequest?>(null) }
    val focus=LocalFocusManager.current
    request?.let { req ->
        ModalBottomSheet(onDismissRequest={ request=null },containerColor=MaterialTheme.colorScheme.surface,
            sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))) {
            ClockPanel(req.title,req.minute,!DateFormat.is24HourFormat(LocalContext.current),{request=null}) {
                request=null
                req.apply(it)
            }
        }
    }
    return { title,minute,apply ->
        focus.clearFocus()
        request=ClockRequest(title,if(minute<0) LocalTime.now().toSecondOfDay()/60 else minute,apply)
    }
}

@Composable internal fun ClockPanel(title:String,start:Int,twelve:Boolean,close:()->Unit,apply:(Int)->Unit) {
    val locale=LocalLocale.current.platformLocale
    fun digits(n:Int)=String.format(locale,"%02d",n)
    var pm by rememberSaveable { mutableStateOf(start>=720) }
    var h by rememberSaveable { mutableIntStateOf(if(twelve) (start/60+11)%12+1 else start/60) }
    var m by rememberSaveable { mutableIntStateOf(start%60) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var reset by remember { mutableIntStateOf(0) }
    var hours by rememberSaveable(stateSaver=TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var minutes by rememberSaveable(stateSaver=TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val typed=mode!=0
    val value=minuteOfDay(if(typed) hours.text else h.toString(),if(typed) minutes.text else m.toString(),twelve,pm)
    fun type(field:Int) {
        fun selected(n:Int)=TextFieldValue(digits(n),TextRange(0,2))
        hours=selected(h)
        minutes=selected(m)
        mode=field
    }
    val scale=LocalDensity.current.fontScale
    val compact=LocalWindowInfo.current.containerSize.height < 650*LocalDensity.current.density || scale>1.3f
    val row=if(scale>1.3f) 80.dp else 60.dp
    val visible=if(compact) 3 else 5
    val ampm=remember(locale) { val f=DateTimeFormatter.ofPattern("a",locale)
        listOf(LocalTime.MIDNIGHT.format(f),LocalTime.NOON.format(f)) }
    val colors=MaterialTheme.colorScheme
    var hourMoving by remember { mutableStateOf(false) }
    var minuteMoving by remember { mutableStateOf(false) }
    val enabled=value!=null && (typed || !hourMoving && !minuteMoving)
    @Composable fun Period(horizontal:Boolean) {
        @Composable fun Option(i:Int) {
            val chosen=pm==(i==1)
            TextButton({pm=i==1},shape=shape,modifier=Modifier.heightIn(min=48.dp).semantics { selected=chosen },
                colors=ButtonDefaults.textButtonColors(containerColor=if(chosen) colors.primary else colors.surface,
                    contentColor=if(chosen) colors.onPrimary else colors.primary)) { Text(ampm[i]) }
        }
        if(horizontal) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) { Option(0);Option(1) }
        else Column { Option(0);Option(1) }
    }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal=edge).padding(bottom=12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f).semantics { heading() },fontSize=21.sp,fontWeight=FontWeight.Bold)
            TextButton({
                if(!typed) type(1) else {
                    value?.let { h=hours.text.toInt();m=minutes.text.toInt() }
                    mode=0
                }
            }) { Text(if(typed) "Scroll" else "Type") }
        }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
            if(typed) {
                val first=remember { FocusRequester() }
                val second=remember { FocusRequester() }
                val keyboard=LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) { (if(mode==2) second else first).requestFocus() }
                Row(Modifier.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    @Composable fun RowScope.Field(label:String,content:TextFieldValue,focus:FocusRequester,change:(TextFieldValue)->Unit) {
                        OutlinedTextField(content,{ input ->
                            if(input.text.length<=2 && input.text.all { it.isDigit() }) change(input)
                        },Modifier.weight(1f).focusRequester(focus),label={ Text(label) },shape=shape,singleLine=true,
                            textStyle=LocalTextStyle.current.copy(fontSize=32.sp,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,
                                imeAction=if(focus==first) ImeAction.Next else ImeAction.Done),
                            keyboardActions=KeyboardActions(onNext={ second.requestFocus() },onDone={ keyboard?.hide() }))
                    }
                    Field("Hour",hours,first) { hours=it }
                    Text(":",Modifier.padding(horizontal=10.dp),fontSize=30.sp)
                    Field("Minute",minutes,second) { minutes=it }
                }
                if(value==null) Caption(if(twelve) "Hours 1–12 · Minutes 00–59" else "Hours 00–23 · Minutes 00–59")
            } else {
                val side=twelve && scale<=1.3f
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(row).background(subtle,shape))
                        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            TimeWheel(Modifier.weight(1f),"Hour",h,if(twelve) 1 else 0,if(twelve) 12 else 24,
                                row,visible,{ if(twelve) String.format(locale,"%d",it) else digits(it) },
                                {hourMoving=it},{type(1)}) { h=it }
                            Text(":",fontSize=32.sp,fontWeight=FontWeight.Bold,modifier=Modifier.clearAndSetSemantics {})
                            key(reset) {
                                TimeWheel(Modifier.weight(1f),"Minute",m,0,60,row,visible,::digits,
                                    {minuteMoving=it},{type(2)}) { m=it }
                            }
                        }
                    }
                    if(side) Period(false)
                }
                Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for(i in listOf(0,15,30,45)) {
                        val chosen=i==m
                        OutlinedButton({m=i;minuteMoving=false;reset++},Modifier.weight(1f).heightIn(min=48.dp)
                            .semantics { selected=chosen; contentDescription=if(i==0) "On the hour" else "$i minutes past the hour" },
                            contentPadding=PaddingValues(0.dp),shape=shape,
                            border=BorderStroke(1.dp,if(chosen) colors.primary else colors.outlineVariant),
                            colors=ButtonDefaults.outlinedButtonColors(containerColor=if(chosen) subtle else colors.surface)) {
                            Text(":"+digits(i))
                        }
                    }
                }
            }
            if(twelve && (typed || scale>1.3f)) Period(true)
        }
        Row(Modifier.padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            TextButton(close,Modifier.weight(1f).heightIn(min=50.dp)) { Text("Cancel") }
            Button({ value?.let(apply) },Modifier.weight(1.8f).heightIn(min=50.dp),enabled=enabled,shape=shape) { Text("Set time") }
        }
    }
}

@Composable private fun TimeWheel(modifier:Modifier,label:String,value:Int,min:Int,count:Int,
    row:Dp,visible:Int,format:(Int)->String,moving:(Boolean)->Unit,type:()->Unit,select:(Int)->Unit) {
    val pad=visible/2
    val list=rememberLazyListState(count*500+value-min-pad)
    val scope=rememberCoroutineScope()
    val haptic=LocalHapticFeedback.current
    val px=with(LocalDensity.current) { row.roundToPx() }
    val center by remember(list,px,pad) { derivedStateOf {
        list.firstVisibleItemIndex+pad+if(list.firstVisibleItemScrollOffset*2>=px) 1 else 0
    } }
    val scrolling=list.isScrollInProgress
    val fontScale=LocalDensity.current.fontScale.coerceAtLeast(1f)
    val maxSize=if(fontScale>1.3f) (54f/fontScale).coerceAtMost(40f) else 40f
    fun step(index:Int) { scope.launch { list.scrollToItem((index-pad).coerceIn(0,count*1000-visible)) } }
    LaunchedEffect(center,scrolling) {
        moving(scrolling)
        val next=min+center%count
        if(next!=value) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            select(next)
        }
    }
    LazyColumn(modifier.height(row*visible).clearAndSetSemantics {
        contentDescription=label
        stateDescription=format(value)
        onClick("Enter $label") { type();true }
        customActions=listOf(CustomAccessibilityAction("Increase $label") { step(center+1);true },
            CustomAccessibilityAction("Decrease $label") { step(center-1);true })
        scrollBy { _,dy -> step(center+if(dy>0) 1 else -1);true }
    },state=list,flingBehavior=rememberSnapFlingBehavior(list)) {
        items(count*1000) { index ->
            val distance=kotlin.math.abs(center-index)
            val tint=MaterialTheme.colorScheme.onSurface
            Box(Modifier.fillMaxWidth().height(row).clickable { if(distance==0) type() else step(index) },
                contentAlignment=Alignment.Center) {
                Text(format(min+index%count),fontSize=when(distance) { 0->maxSize.sp;1->(maxSize*.65f).sp;else->(maxSize*.5f).sp },
                    color=tint.copy(alpha=when(distance) { 0->1f;1->.74f;else->.51f }),
                    maxLines=1,softWrap=false,fontWeight=if(distance==0) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}
