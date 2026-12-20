package org.helm

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val helmFont=FontFamily(
    listOf(FontWeight.Normal,FontWeight.Medium,FontWeight.SemiBold,FontWeight.Bold).map { weight ->
        Font(R.font.inter,weight=weight,variationSettings=FontVariation.Settings(FontVariation.weight(weight.weight)))
    }
)
internal val edge=20.dp
internal val shape=RoundedCornerShape(12.dp)
internal val panel=RoundedCornerShape(18.dp)
internal val subtle @Composable get()=MaterialTheme.colorScheme.surfaceContainer

internal fun Context.timeFormat():DateTimeFormatter {
    val locale=resources.configuration.locales[0]
    val skeleton=if(android.text.format.DateFormat.is24HourFormat(this)) "Hm" else "hm"
    return DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale,skeleton),locale)
}
internal val LocalClock=staticCompositionLocalOf { DateTimeFormatter.ofPattern("HH:mm") }
internal fun DateTimeFormatter.atMinute(minute:Int)=format(LocalTime.ofSecondOfDay(minute*60L))
@Composable internal fun clock(minute:Int)=LocalClock.current.atMinute(minute)

@Composable internal fun Caption(text:String,modifier:Modifier=Modifier) {
    Text(text,modifier,fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun GroupTitle(text:String,count:String="",expanded:Boolean?=null,click:(()->Unit)?=null) {
    val action=if(click!=null) Modifier.clickable(onClick=click).heightIn(min=48.dp).semantics {
        if(expanded!=null) stateDescription=if(expanded) "Expanded" else "Collapsed"
    }
        else Modifier.padding(top=18.dp,bottom=5.dp)
    Row(Modifier.fillMaxWidth().then(action),verticalAlignment=Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f).semantics { heading() },fontSize=15.sp,fontWeight=FontWeight.Bold)
        if(count.isNotEmpty()) Caption(count)
    }
}

@Composable internal fun ItemRow(title:String,subtitle:String,value:String="",rail:Boolean=false,divider:Boolean=true,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).clickable(onClick=click),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if(rail) {
            val line=MaterialTheme.colorScheme.outlineVariant
            val dot=MaterialTheme.colorScheme.onSurfaceVariant
            Canvas(Modifier.width(12.dp).height(60.dp)) {
                drawLine(line,Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx())
                drawCircle(dot,3.dp.toPx())
            }
        }
        Column(Modifier.weight(1f).padding(vertical=9.dp)) {
            Text(title,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold)
            if(subtitle.isNotEmpty()) Caption(subtitle,Modifier.padding(top=2.dp))
        }
        if(value.isNotEmpty()) Caption(value,Modifier.widthIn(max=110.dp))
        Text("›",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=20.sp,
            modifier=Modifier.clearAndSetSemantics {})
    }
    if(divider) HorizontalDivider()
}

@Composable internal fun QuietPanel(title:String,description:String,extra:(@Composable ()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().background(subtle,panel).padding(16.dp)) {
        Text(title,fontWeight=FontWeight.SemiBold,fontSize=20.sp,lineHeight=25.sp)
        if(description.isNotEmpty()) Caption(description,Modifier.padding(top=5.dp))
        if(extra!=null) { Spacer(Modifier.height(12.dp)); extra() }
    }
}

@Composable internal fun MainTabs(tabs:List<String>,page:String,choose:(String)->Unit) {
    Column(Modifier.navigationBarsPadding()) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal=12.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            tabs.forEachIndexed { i,tab ->
                val selected=page==tab
                val tint=if(selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                Column(Modifier.weight(1f).clip(shape).then(if(selected) Modifier.background(subtle) else Modifier)
                    .selectable(selected,role=Role.Tab) { choose(tab) }.padding(vertical=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(20.dp)) {
                        val u=size.width/20
                        fun line(x:Int,y:Int,x2:Int,y2:Int,w:Float=1.8f) =
                            drawLine(tint,Offset(x*u,y*u),Offset(x2*u,y2*u),w*u)
                        when(i) {
                            0 -> { drawCircle(tint,8.5f*u,style=Stroke(1.7f*u)); drawCircle(tint,2.7f*u) }
                            1 -> for(y in listOf(4,10,16)){ line(1,y,4,y);line(7,y,19,y) }
                            else -> repeat(3){j->line(3+j*7,18,3+j*7,12-j*5,3f)}
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(tab,color=tint,fontSize=12.sp,lineHeight=16.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable internal fun PageHeader(page:String,subtitle:String,back:()->Unit,settings:()->Unit,add:()->Unit) {
    val root=page in listOf("Today","Tasks","Insights","Settings")
    if(page !in listOf("Today","Tasks","Insights")) TextButton(back) { Text(if(page=="Settings") "‹ Today" else "‹ Back") }
    Row(Modifier.fillMaxWidth().padding(bottom=14.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if(page=="Routine preferences") "Task preferences" else page,Modifier.semantics { heading() },fontSize=if(root) 34.sp else 26.sp,
                lineHeight=if(root) 39.sp else 32.sp,letterSpacing=(-1).sp,fontWeight=FontWeight.Bold)
            if(subtitle.isNotEmpty()) Caption(subtitle,Modifier.padding(top=4.dp))
        }
        if(page=="Today" || page=="Tasks") OutlinedButton(if(page=="Today") settings else add,
            shape=shape,modifier=Modifier.heightIn(min=48.dp),contentPadding=PaddingValues(horizontal=14.dp)) {
            Text(if(page=="Today") "Settings" else "Add task",fontWeight=FontWeight.SemiBold)
        }
    }
}

internal fun helmColors(dark:Boolean,bg:Color):ColorScheme {
    val ink = if(dark) Color(0xffeeeeee) else Color(0xff171717)
    return (if(dark) darkColorScheme() else lightColorScheme()).copy(
        primary=ink,onPrimary=bg,background=bg,surface=bg,onSurface=ink,onBackground=ink,
        onSurfaceVariant=ink.copy(alpha=.78f), outline=ink.copy(alpha=.54f),
        outlineVariant=ink.copy(alpha=.16f),surfaceTint=bg,secondary=ink,onSecondary=bg,
        surfaceContainer=ink.copy(alpha=.065f).compositeOver(bg),
        surfaceContainerHigh=ink.copy(alpha=.095f).compositeOver(bg),
        surfaceContainerHighest=ink.copy(alpha=.13f).compositeOver(bg),
        surfaceContainerLow=ink.copy(alpha=.035f).compositeOver(bg),
        primaryContainer=ink,onPrimaryContainer=bg,secondaryContainer=ink,onSecondaryContainer=bg,
        error=ink,onError=bg,inverseSurface=ink,inverseOnSurface=bg,inversePrimary=bg)
}
