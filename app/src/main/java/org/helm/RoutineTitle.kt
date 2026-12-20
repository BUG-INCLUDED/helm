package org.helm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupProperties

@Composable internal fun Chevron(up:Boolean) {
    val ink=LocalContentColor.current
    Canvas(Modifier.padding(start=10.dp).size(16.dp)) {
        val y=if(up) 2.dp.toPx() else -2.dp.toPx()
        for(side in listOf(-1,1)) drawLine(ink,center+Offset(side*4.5.dp.toPx(),y),
            center-Offset(0f,y),1.6.dp.toPx(),StrokeCap.Round)
    }
}

@Composable internal fun RoutineTitle(value:String,category:String,tasks:List<Routine>,suggest:Boolean,
                                    update:(String,Boolean)->Unit) {
    var open by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    val focus=LocalFocusManager.current
    val density=LocalDensity.current
    val compact=density.fontScale>1.25f || LocalWindowInfo.current.containerSize.width<340*density.density
    var filter by remember { mutableStateOf("") }
    val colors=MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical=4.dp).onSizeChanged { width=it.width }) {
        OutlinedTextField(value,{ text ->
            update(text,false)
            filter=text
            if(suggest) open=text.isNotBlank() && titleChoices(category,text,tasks).any { !it.equals(text,true) }
        },Modifier.fillMaxWidth(),singleLine=true,
            label={Text("Title")},placeholder={Text("Enter a title")},shape=shape,
            trailingIcon=if(!suggest) null else {{
                Row(Modifier.heightIn(min=48.dp).widthIn(min=48.dp).clickable(role=Role.Button) {
                    filter=if(titleChoices(category,value,tasks).any { !it.equals(value,true) }) value else ""
                    focus.clearFocus()
                    open=!open
                }.padding(horizontal=10.dp).semantics {
                    stateDescription=if(open) "Expanded" else "Collapsed"
                    if(compact) contentDescription="Title suggestions"
                },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                    if(!compact) {
                        VerticalDivider(Modifier.height(24.dp))
                        Text("Suggestions",Modifier.padding(start=10.dp),fontSize=13.sp,color=colors.onSurface)
                    }
                    Chevron(open)
                }
            }})
        if(open) {
            val choices=remember(category,filter,tasks) { titleChoices(category,filter,tasks) }
            DropdownMenu(expanded=true,onDismissRequest={open=false},containerColor=colors.surfaceContainer,
                shape=shape,modifier=Modifier.width(with(density) { width.toDp() }).heightIn(max=256.dp),
                properties=PopupProperties(focusable=false)) {
                if(choices.isEmpty()) DropdownMenuItem(text={ Text("Use “$value”") },onClick={open=false})
                choices.forEach { choice ->
                    DropdownMenuItem(text={Text(choice)},onClick={
                        update(choice,true)
                        focus.clearFocus()
                        open=false
                    })
                }
            }
            androidx.activity.compose.BackHandler { open=false }
        }
    }
}
