package org.helm

import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.io.File
import java.time.*
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ResilienceTest {
    private val c:Context get()=RuntimeEnvironment.getApplication()
    private fun open()=Room.databaseBuilder(c,Store::class.java,"resilience.db").allowMainThreadQueries().build()
    private fun withDatabase(block:(Store)->Unit) {
        val store=open()
        try { block(store) } finally { store.close() }
    }
    private val secret get()="sample data only".toCharArray()
    private val now=LocalDateTime.of(2026,3,26,10,0)
    private val day=now.toLocalDate().toEpochDay()
    private val routine=Routine("Lunch","Nutrition",750,day,guide="Meal")

    @Before fun reset() {
        c.deleteDatabase("resilience.db")
        c.options().edit().clear().commit()
    }

    @Test fun settingsSurviveInterruptedRestoreAndNeverCopyDeviceCredentials() {
        val p=c.options()
        p.edit().putStringSet("allergies",setOf("Milk")).putString("income","6300")
            .putString("income.USD","920").putString(FINANCE_CURRENCY,"USD")
            .putString("theme","Graphite").putInt("attempts",4).putBoolean("repeat",true)
            .putInt("meal.weight",74).putString("setup.goal","Strength").putString("tree","private")
            .putBoolean("guard",false).putBoolean("introduced",true).commit()
        ReminderFeedback.setSoundOnRepeats(c,false)
        withDatabase { store ->
            val db=store.records()
            db.save(routine)
            val source=Archive.snapshot(store,c)
            val file=Archive.seal(source,secret)
            val copy=Archive.open(file,secret)
            val profile=PortablePreferences.decode(copy.preferences!!)
            assertFalse(profile.keys.any { it in setOf("tree","guard","introduced") })
            p.edit().clear().putBoolean("guard",true).putBoolean("private",true).putString("savings","98").commit()
            ReminderFeedback.setSoundOnRepeats(c,true)
            store.runInTransaction(Runnable {
                copy.replace(db,now)
                db.stageProfile(PendingProfile(payload=copy.preferences))
            })
            assertThrows(IllegalStateException::class.java) { Archive.snapshot(store,c) }
        }
        // Reopen the persisted database as if the process died right after the Room commit.
        withDatabase { store ->
            val db=store.records()
            PortablePreferences.applyPending(c,db)
            assertNull(db.pendingProfile())
            assertEquals(setOf("Milk"),p.mealProfile().allergies)
            assertEquals("Graphite",p.getString("theme",""))
            assertEquals("USD",p.financeCurrency())
            assertEquals("920",p.getString("income.USD",""))
            assertEquals("6300",p.getString("income",""))
            assertEquals(4,p.getInt("attempts",0))
            assertEquals(74,p.mealProfile().weightKg)
            assertEquals("Strength",p.getString("setup.goal",""))
            assertFalse(ReminderFeedback.soundOnRepeats(c))
            assertFalse(p.contains("savings"))
            assertTrue(p.getBoolean("guard",false))
            assertTrue(p.getBoolean("private",false))
            assertFalse(p.getBoolean(REVIEW_ALLERGIES,false))
            assertEquals("Meal",db.active().single().guide)
            db.stageProfile(PendingProfile(payload=null))
            PortablePreferences.applyPending(c,db)
            assertTrue(p.getBoolean(REVIEW_ALLERGIES,false))
            assertEquals(setOf("Milk"),p.mealProfile().allergies)
        }
    }

    @Test fun failedPreferenceCommitKeepsTheJournalForRetry() {
        val actual=c.options()
        val unavailable=object:SharedPreferences by actual {
            override fun edit():SharedPreferences.Editor = object:SharedPreferences.Editor by actual.edit() {
                override fun commit()=false
            }
        }
        val context=object:ContextWrapper(c) {
            override fun getSharedPreferences(name:String,mode:Int):SharedPreferences =
                if(name=="options") unavailable else super.getSharedPreferences(name,mode)
        }
        withDatabase { store ->
            val db=store.records()
            actual.edit().putStringSet("allergies",setOf("Egg")).commit()
            db.stageProfile(PendingProfile(payload=PortablePreferences.capture(c)))
            actual.edit().remove("allergies").commit()
            assertThrows(IllegalStateException::class.java) {
                PortablePreferences.applyPending(context,db)
            }
            assertNotNull(db.pendingProfile())
            assertTrue(actual.mealProfile().allergies.isEmpty())
            PortablePreferences.applyPending(c,db)
            assertNull(db.pendingProfile())
            assertEquals(setOf("Egg"),actual.mealProfile().allergies)
        }
    }

    @Test fun failedReplacementRollsBackSchedulesAndPendingSettings() {
        withDatabase { store ->
            val db=store.records()
            db.save(routine)
            val before=Archive.snapshot(store)
            val incoming=Snapshot(listOf(routine.copy(title="Changed")),emptyList(),PortablePreferences.capture(c))
            assertThrows(SQLiteFullException::class.java) {
                store.runInTransaction(Runnable {
                    incoming.replace(db,now)
                    db.stageProfile(PendingProfile(payload=incoming.preferences))
                    throw SQLiteFullException("simulated full disk")
                })
            }
            assertEquals(before,Archive.snapshot(store))
            assertNull(db.pendingProfile())
            assertThrows(IllegalArgumentException::class.java) {
                incoming.copy(preferences=byteArrayOf(0,0,0,0)).replace(db,now)
            }
            assertEquals(before,Archive.snapshot(store))
        }
    }

    @Test fun fiveYearsOfTasksAndPaymentsRoundTrip() {
        val start=now.toLocalDate().minusYears(5).toEpochDay()
        val daily=(1..8).map { Routine("Routine $it","Other",it*90,start) }
        val bills=(1..6).map { Routine("Bill $it","Finance",600,start,monthDay=it,payment=true,
            amount=it*1200L,currency=if(it%2==0) "MAD" else "USD") }
        val tasks=daily+bills
        val events=tasks.flatMap { r -> (start until day).mapNotNull { d ->
            if(!r.includes(LocalDate.ofEpochDay(d))) return@mapNotNull null
            val result=if(r.payment || d%4!=0L) Result.DONE else Result.UNANSWERED
            r.newOccurrence(d).finish(result,d*1440*MINUTE).copy(paidAmount=r.amount)
        }}
        val data=Snapshot(tasks,events,PortablePreferences.capture(c))
        lateinit var file:ByteArray
        val sealMs=measureTimeMillis { file=Archive.seal(data,secret) }
        val copy=Archive.open(file,secret)
        assertEquals(data.events,copy.events)
        assertTrue(events.size>14900)
        assertTrue(file.size<Archive.LIMIT)
        withDatabase { store ->
            val db=store.records()
            val restoreMs=measureTimeMillis { store.runInTransaction(Runnable { copy.replace(db,now) }) }
            assertEquals(events.size,db.allOccurrences().size)
            val report=ReportData(tasks.associateBy { it.id },db.allOccurrences(),false)
            val insightsMs=measureTimeMillis {
                val recent=report.inRange(day-84,day-1)
                assertEquals(84*8,report.inRange(day-84,day-1,"Other").size)
                assertEquals(180,report.forCurrency("USD").rows.size)
                assertTrue(report.eligible(recent).countDone().total>=672)
            }
            File("build/alpha-history.txt").writeText("events=${events.size} bytes=${file.size} sealMs=$sealMs restoreMs=$restoreMs reportMs=$insightsMs")
        }
    }

    @Test fun lateAlertsKeepGraceAndDiagnosticsExcludeTestNotifications() {
        val zone=ZoneId.of("Africa/Casablanca")
        val due=routine.due(day,zone)
        val final=routine.newOccurrence(day).copy(sent=3,last=due+10*MINUTE)
        assertEquals(Step.Wait(due+40*MINUTE),plan(routine,final,due+39*MINUTE,zone))
        assertEquals(Step.Close(Result.UNANSWERED),plan(routine,final,due+40*MINUTE,zone))
        repeat(14) { PostingLog.record(c,due+it*MINUTE,due) }
        val prefs=PostingLog.prefs(c)
        assertEquals((4L..13L).toList(),PostingLog.delays(prefs))
        val manager=c.getSystemService(NotificationManager::class.java)
        assertTrue(PostingLog.test(c))
        assertEquals(1,manager.activeNotifications.count { it.id==3 })
        Shadows.shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(PostingLog.test(c))
        assertEquals(due+13*MINUTE,prefs.getLong("posted",0))
    }

    @Test fun repeatCorrectionsCannotReopenAMissedAlert() {
        withDatabase { store ->
            val db=store.records()
            db.save(routine)
            val missed=routine.newOccurrence(day).finish(Result.UNANSWERED,800L)
            db.store(missed)
            repeat(100) { i -> db.resolve(missed,if(i==0) Result.DONE else Result.SKIPPED,false) }
            val correction=db.find(routine.id,day)!!
            assertEquals(Result.DONE,correction.result)
            assertTrue(db.undoToday(missed,correction,routine))
            assertEquals(Result.UNANSWERED,db.find(routine.id,day)?.result)
            assertTrue(db.pending().isEmpty())
        }
    }

    @Test fun upgradePublishedMultiCurrencyDatabaseKeepsAmounts() {
        val schema=org.json.JSONObject(File("schemas/org.helm.Store/7.json").readText())
            .getJSONObject("database").getJSONArray("entities")
        c.openOrCreateDatabase("resilience.db",0,null).use { sql ->
            for(i in 0 until schema.length()) {
                val table=schema.getJSONObject(i)
                val name=table.getString("tableName")
                fun create(obj:org.json.JSONObject) =
                    sql.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}",name))
                create(table)
                val indexes=table.optJSONArray("indices") ?: continue
                for(j in 0 until indexes.length()) create(indexes.getJSONObject(j))
            }
            sql.execSQL("INSERT INTO Routine (title,category,minute,anchor,every,weekdays,attempts,interval,monthDay,payment,id,deleted,amount,currency) VALUES ('Internet','Finance',600,1,1,0,3,5,5,1,'bill',0,4900,'USD')")
            sql.execSQL("INSERT INTO Occurrence (task,day,sent,last,result,paidAmount) VALUES ('bill',1,1,100,'DONE',4900)")
            sql.version=7
        }
        withDatabase { store ->
            val records=store.records()
            assertEquals("USD",records.task("bill")?.currency)
            assertEquals(4900L,records.find("bill",1)?.paidAmount)
            assertNull(records.pendingProfile())
        }
    }
}
