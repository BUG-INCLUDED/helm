package org.helm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.robolectric.Shadows
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.core.view.allViews
import java.io.File
import java.time.Duration

internal class RenderPhone(private val v:View,private val width:Int,private val height:Int) {
    fun settle() {
        repeat(20) {
            Thread.sleep(20)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
        }
    }
    private fun nodes(): Sequence<SemanticsNode> {
        fun SemanticsNode.walk():Sequence<SemanticsNode> = sequence {
            yield(this@walk)
            for(child in children) yieldAll(child.walk())
        }
        return v.allViews.filterIsInstance<RootForTest>()
            .flatMap { it.semanticsOwner.rootSemanticsNode.walk() }
    }
    fun contains(label:String)=nodes().any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text==label }==true }
    fun enterTitle(text:String)=enterField(0,text)
    fun enterField(index:Int,text:String) {
        val field=nodes().filter { it.config.contains(SemanticsActions.SetText) }.elementAt(index)
        check(field.config[SemanticsActions.SetText].action?.invoke(androidx.compose.ui.text.AnnotatedString(text))==true)
        settle()
    }
    fun press(label:String) {
        val target=nodes().firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text==label }==true &&
                n.config.contains(SemanticsActions.OnClick)
        }
        checkNotNull(target) { "Missing action: $label" }
        check(target.config[SemanticsActions.OnClick].action?.invoke()==true)
        settle()
    }
    fun tap(x:Int,y:Int) {
        val t=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
            val e=MotionEvent.obtain(t,t+action*30L,action,x*v.width/width.toFloat(),y*v.height/height.toFloat(),0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        settle()
    }
    fun render(name:String) {
        settle()
        val bitmap=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bitmap))
        val file=File("build/screens/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
}
