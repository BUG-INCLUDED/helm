package org.helm

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.time.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[35],qualifiers="w360dp-h800dp-night-xhdpi")
class CopyTest {
    @Test fun reviewMoneyAndBackupLabels() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity=controller.get()
        val day=LocalDate.of(2026,3,24).toEpochDay()
        val bill=Routine("Internet","Finance",600,day,monthDay=24,payment=true,amount=25000)
        var open by mutableStateOf(false)
        activity.setContent {
            MaterialTheme(colorScheme=helmColors(true,Color(0xff141414))) {
                CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(
                    fontFamily=helmFont,letterSpacing=0.sp),LocalFinancialAccess provides FinancialAccess(false) {}) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp)) {
                            PageHeader("Backup and restore","",{},{},{})
                            BackupScreen(false) {}
                        }
                        if(open) OccurrenceSheet(bill,bill.newOccurrence(day)) { open=false }
                    }
                }
            }
        }
        with(RenderPhone(activity.window.decorView,360,800)) {
            render("backup")
            press("Restore from backup")
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            render("restore")
            Assert.assertTrue(contains("Choose backup file"))
            open=true
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            settle()
            val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()
            with(RenderPhone(dialog.window!!.decorView,360,800)) {
                render("record-bill")
                Assert.assertTrue(contains("Record payment"))
                Assert.assertTrue(contains("Skip"))
            }
        }
        controller.pause().stop().destroy()
    }
}
