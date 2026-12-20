package org.helm

import androidx.room.Room
import android.content.Context
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.*
import java.io.File
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DailyTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var store:Store
    private val db get()=store.records()
    private val day=LocalDate.now().toEpochDay()
    private val morning=LocalDate.now().atTime(7,0)
    private val base=Routine("Breakfast","Nutrition",480,day)

    @Before fun setup() {
        store=Room.inMemoryDatabaseBuilder(ctx,Store::class.java).allowMainThreadQueries().build()
    }

    @After fun end() { store.close() }

    @Test fun upgradeFromPreviousApkPreservesOldData() {
        val name="previous.db"
        ctx.deleteDatabase(name)
        val json=JSONObject(File("schemas/org.helm.Store/1.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name,0,null).use { sql ->
            val tables=json.getJSONArray("entities")
            for(i in 0 until tables.length()) {
                val table=tables.getJSONObject(i)
                val key=table.getString("tableName")
                fun create(obj:JSONObject) = sql.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}",key))
                create(table)
                val indices=table.optJSONArray("indices")?:continue
                for(j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            sql.execSQL("INSERT INTO Routine VALUES ('Tea','Other',540,1,1,0,3,5,0,0,'abc',0)")
            sql.execSQL("INSERT INTO Occurrence VALUES ('abc',1,1,1,'DONE',42)")
            sql.execSQL("INSERT INTO Occurrence VALUES ('abc',2,0,0,NULL,NULL)")
            sql.version=1
        }
        val upgraded=Room.databaseBuilder(ctx,Store::class.java,name).allowMainThreadQueries().build()
        try {
            val records=upgraded.records()
            assertEquals("Tea",records.active().single().title)
            assertEquals(42L,records.find("abc",1)!!.resolved)
            assertEquals(Result.DONE,records.find("abc",1)!!.result)
            assertEquals(2L,records.pending().single().day)
        } finally { upgraded.close() }
    }

    @Test fun editingDoesNotRewriteHistoryOrRecreateCompletedSlot() {
        db.save(base)
        db.store(Occurrence(base.id,day,result=Result.DONE))
        db.store(Occurrence(base.id,day+1))
        db.replaceSlots(listOf(base),base.copy(title="Tea"),listOf(600),morning)
        assertEquals("Breakfast",db.find(base.id,day)!!.label)
        assertEquals(480,db.find(base.id,day)!!.originalMinute)
        assertEquals(Result.DONE,db.find(base.id,day)!!.result)
        assertTrue(db.pending().isEmpty())
        assertEquals(600,db.active().single().minute)
    }

    @Test fun multipleTimesAreIndependent() {
        db.replaceSlots(emptyList(),base,listOf(480,540,480),morning)
        val tasks=db.active()
        assertEquals(2,tasks.size)
        assertEquals(1,tasks.map { it.group }.distinct().size)
        tasks.forEach { db.store(it.newOccurrence(day)) }
        db.resolve(db.pending().first(),Result.DONE,false)
        assertEquals(1,db.pending().size)
    }

    @Test fun movingRejectsTheOldNotificationAndLeavesNextDayAlone() {
        val current=base.newOccurrence(day)
        val next=base.newOccurrence(day+1)
        db.save(base)
        db.store(current)
        db.store(next)
        db.reschedule(current,morning.plusDays(2))
        db.resolve(current,Result.SKIPPED,false)
        val moved=db.find(base.id,day)!!
        assertNull(moved.result)
        assertEquals(day+2,moved.date)
        assertEquals(420,moved.minuteOf(base))
        assertEquals(next,db.find(base.id,day+1))
    }

    @Test fun restoreRetainsCycleAndSkipsInactiveGap() {
        val task=base.copy(every=3)
        db.save(task)
        db.store(task.newOccurrence(day))
        db.retire(task)
        assertTrue(db.pending().isEmpty())
        db.restore(checkNotNull(db.task(task.id)),morning.plusDays(4))
        assertEquals(day+6,db.active().single().firstDate(LocalDate.now()).toEpochDay())
    }

    @Test fun flexibleModeStillRepeatsPayments() {
        val o=Occurrence(base.id,day,sent=1,last=1000,flexible=true)
        assertEquals(Step.Wait(1000+30*MINUTE),plan(base,o,1000+5*MINUTE,ZoneId.systemDefault()))
        assertEquals(Step.Post,plan(base.copy(payment=true),o,1000+5*MINUTE,ZoneId.systemDefault()))
    }

    @Test fun paymentConfirmationIsIdempotentAndEditable() {
        val r=base.copy(payment=true,amount=30000L)
        db.save(r)
        val item=r.newOccurrence(day)
        db.store(item)
        db.resolve(item,Result.DONE,false)
        assertNull(db.find(r.id,day)!!.result)
        db.resolve(item,Result.DONE,false,27500L)
        db.resolve(item,Result.DONE,false,30000L)
        assertEquals(27500L,db.find(r.id,day)!!.paidAmount)
        db.resolve(db.find(r.id,day)!!,Result.SKIPPED,false)
        assertNull(db.find(r.id,day)!!.paidAmount)
        assertEquals(30000L,db.task(r.id)!!.amount)
    }
    @Test fun currencyNeverUsesFloatingPoint() {
        assertEquals(27505L,paidMinorUnits("275,05"))
        assertNull(paidMinorUnits("3.567"))
        assertNull(paidMinorUnits("-10"))
        assertNull(paidMinorUnits("0"))
    }
    @Test fun archiveRoundTripAndFailureIsolation() {
        val r=base.copy(category="Finance",payment=true,amount=40000L,monthDay=5)
        db.save(r)
        val past=r.newOccurrence(day-1).copy(paidAmount=27500L,result=Result.DONE,flexible=false)
        db.store(past)
        db.store(r.newOccurrence(day+7))
        val snapshot=Archive.snapshot(store)
        val password="sample test password".toCharArray()
        val bytes=Archive.seal(snapshot,password)
        assertThrows(java.security.GeneralSecurityException::class.java) {
            Archive.open(bytes,"wrong password".toCharArray())
        }
        assertThrows(java.security.GeneralSecurityException::class.java) {
            Archive.open(bytes.clone().apply { this[lastIndex]=(last()+1).toByte() },password)
        }
        assertEquals(snapshot,Archive.snapshot(store))
        val decoded=Archive.open(bytes,password)
        assertEquals(snapshot,decoded)
        db.clearTasks()
        db.clearHistory()
        store.runInTransaction(Runnable { decoded.replace(db,morning) })
        assertEquals(past,db.find(r.id,day-1))
        assertEquals(40000L,db.task(r.id)!!.amount)
        assertNotEquals(snapshot.events.single { it.result==null }.key,db.pending().single().key)
    }
    @Test fun malformedRestoreNeverClearsData() {
        db.save(base)
        val bad=Snapshot(emptyList(),listOf(base.newOccurrence(day)))
        assertThrows(NoSuchElementException::class.java) {
            store.runInTransaction(Runnable { bad.replace(db,morning) })
        }
        assertEquals(base,db.active().single())
    }
    @Test fun simultaneousRemindersKeepSeparateActions() {
        val minute=LocalTime.now().toSecondOfDay()/60
        val a=base.copy(minute=minute)
        val b=base.copy(minute=minute,id="second",title="Coffee")
        db.save(a)
        db.save(b)
        Delivery.refresh(ctx,db)
        val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
        val cards=manager.activeNotifications.filter { it.id==1 }
        assertEquals(2,cards.size)
        assertEquals(1,cards.map { it.notification.group }.distinct().size)
        assertEquals(1,manager.activeNotifications.count { it.id==2 })
        assertTrue(cards.all { it.notification.actions.size==2 })
        db.resolve(db.find(a.id,day)!!,Result.DONE,false)
        Delivery.refresh(ctx,db)
        assertEquals(1,manager.activeNotifications.count { it.id==1 })
        assertNull(db.find(b.id,day)!!.result)
    }
    @Test fun prepNeverCompletesTheMeal() {
        val target=LocalDateTime.now().plusMinutes(10)
        val meal=base.copy(minute=target.hour*60+target.minute,anchor=target.toLocalDate().toEpochDay(),prepMinutes=15)
        db.save(meal)
        Delivery.refresh(ctx,db)
        val o=db.find(meal.id,meal.anchor)!!
        assertEquals(true,o.prepSent)
        assertNull(o.result)
        assertEquals(0,o.sent)
        val nm=ctx.getSystemService(android.app.NotificationManager::class.java)
        assertTrue(nm.activeNotifications.any { it.tag=="prep/"+o.key })
        db.resolve(o,Result.DONE,false)
        Delivery.refresh(ctx,db)
        assertTrue(nm.activeNotifications.none { it.tag=="prep/"+o.key })
    }

    @Test fun regularAlertAndRepeatUseTheAudibleChannelUntilOptOut() {
        val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
        ReminderFeedback.ensureChannels(manager)
        val primary=manager.getNotificationChannel(REMINDERS)
        assertTrue(primary.shouldVibrate())
        assertNotNull(primary.sound)
        assertEquals(REMINDERS,ReminderFeedback.channelFor(ctx,manager,0))
        assertEquals(REMINDERS,ReminderFeedback.channelFor(ctx,manager,1))
        ReminderFeedback.setSoundOnRepeats(ctx,false)
        assertEquals(QUIET_REPEATS,ReminderFeedback.channelFor(ctx,manager,2))
        assertNull(manager.getNotificationChannel(QUIET_REPEATS).sound)
        ReminderFeedback.setSoundOnRepeats(ctx,true)
    }

    @Test fun setupIsIdempotentAndMissingSchedulesStayInactive() {
        val prefs=ctx.options()
        val drafts=suggestions.map { it.draft(prefs,null) }
        db.save(base)
        repeat(2) { db.addSuggestions(drafts,morning) }
        assertEquals(drafts.size,db.allTasks().size)
        assertEquals(base,db.task(base.id))
        assertEquals(drafts.size-2,db.active().size)
        Delivery.refresh(ctx,db)
        val pending=db.pending().map { it.task }
        val workout=db.allTasks().single { it.category=="Fitness" }
        assertFalse(workout.id in pending)
        assertFalse(db.allTasks().single { it.checkIn }.id in pending)
        db.replaceSlots(listOf(workout),workout.copy(incomplete=null,minute=600),listOf(600),morning)
        Delivery.refresh(ctx,db)
        assertTrue(db.upcoming(workout.id).isNotEmpty())
    }

    @Test fun financeRecordsRoundTripAndCorrectWithoutDuplicates() {
        val check=Routine("Monthly check-in","Finance",600,day,monthDay=31)
        val bill=check.copy(id=java.util.UUID.randomUUID().toString(),payment=true,amount=10000,
            principal=10000,installments=1)
        for(r in listOf(check,bill)) {
            db.save(r)
            db.store(r.newOccurrence(day))
        }
        val o=db.find(check.id,day)!!
        db.resolve(o,Result.DONE,false)
        assertNull(db.find(check.id,day)!!.result)
        db.resolve(o,Result.DONE,false,balance=40000,borrowed=60000)
        assertEquals(-20000L,db.find(check.id,day)!!.position)
        db.resolve(db.find(bill.id,day)!!,Result.DONE,false,11000,updateAmount=true)
        Delivery.refresh(ctx,db)
        assertTrue(db.upcoming(bill.id).isEmpty())
        assertEquals(11000L,db.task(bill.id)!!.amount)
        val data=Archive.snapshot(store)
        val secret="sample test password".toCharArray()
        assertEquals(data,Archive.open(Archive.seal(data,secret),secret))
        db.resolve(db.find(check.id,day)!!,Result.SKIPPED,false)
        assertNull(db.find(check.id,day)!!.balance)
        db.resolve(db.find(bill.id,day)!!,Result.SKIPPED,false)
        Delivery.refresh(ctx,db)
        assertTrue(db.upcoming(bill.id).isNotEmpty())
    }

    @Test fun migratedVersionTwoPreservesMovedRowsAndBillAmounts() {
        val name="second.db"
        ctx.deleteDatabase(name)
        val schema=JSONObject(File("schemas/org.helm.Store/2.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name,0,null).use { sql ->
            val tables=schema.getJSONArray("entities")
            for(i in 0 until tables.length()) {
                val table=tables.getJSONObject(i)
                val key=table.getString("tableName")
                fun create(obj:JSONObject)=sql.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}",key))
                create(table)
                val indexes=table.optJSONArray("indices")?:continue
                for(j in 0 until indexes.length()) create(indexes.getJSONObject(j))
            }
            sql.execSQL("INSERT INTO Routine (title,category,minute,anchor,every,weekdays,attempts,interval,monthDay,payment,id,deleted,amount) VALUES ('Rent','Finance',600,1,1,0,3,5,15,1,'abc',0,25000)")
            sql.execSQL("INSERT INTO Occurrence (task,day,sent,last,movedDay,movedMinute) VALUES ('abc',1,0,0,2,720)")
            sql.version=2
        }
        val upgrade=Room.databaseBuilder(ctx,Store::class.java,name).allowMainThreadQueries().build()
        try {
            assertEquals(25000L,upgrade.records().active().single().amount)
            assertEquals("MAD",upgrade.records().active().single().currency)
            assertEquals(720,upgrade.records().pending().single().movedMinute)
            assertEquals(2L,upgrade.records().pending().single().date)
        } finally { upgrade.close() }
    }

    @Test fun portableExportsAcceptEitherCredentialAndRejectChangedMetadata() {
        val password="sample test password".toCharArray()
        db.save(base)
        val data=Archive.snapshot(store)
        Archive.createKey(password).use { key ->
            val a=key.seal(data)
            val b=key.seal(data)
            val recovery=key.recovery().toCharArray()
            assertFalse(a.contentEquals(b))
            assertEquals(data,Archive.open(a,password))
            assertEquals(data,Archive.open(b,recovery))
            assertThrows(java.security.GeneralSecurityException::class.java) {
                Archive.open(a.clone().apply { this[25]=(this[25]+1).toByte() },recovery)
            }
            Archive.createKey(password).use { other ->
                assertThrows(java.security.GeneralSecurityException::class.java) {
                    Archive.open(b,other.recovery().toCharArray())
                }
            }
        }
    }

    @Test fun futureChangeSwitchesOnceAndKeepsHistory() {
        db.save(base)
        val effective=LocalDate.now().plusDays(2)
        val boundary=effective.toEpochDay()
        val completed=base.newOccurrence(day).finish(Result.DONE,42L)
        db.store(completed)
        val stale=base.newOccurrence(boundary)
        db.store(stale)
        db.scheduleChange(base.group,base.copy(title="Brunch"),listOf(600,720),effective)
        db.applyScheduleChanges(effective.minusDays(1))
        assertEquals(base,db.active().single())
        assertEquals(2,db.scheduled().size)
        db.applyScheduleChanges(effective)
        db.applyScheduleChanges(effective)
        assertTrue(db.scheduled().isEmpty())
        assertEquals(listOf(600,720),db.active().map { it.minute }.sorted())
        assertTrue(db.active().all { it.firstDate(effective.minusDays(1))==effective })
        assertNull(db.find(base.id,boundary))
        assertEquals(completed,db.find(base.id,day))
        val next=db.active().single { it.id==base.id }.newOccurrence(boundary)
        db.store(next)
        db.resolve(stale,Result.DONE,false)
        assertNull(db.find(base.id,boundary)?.result)
    }

    @Test fun amendmentsReplaceTheDraftAndCancellationLeavesActiveScheduleAlone() {
        db.save(base)
        val effective=LocalDate.now().plusDays(2)
        db.scheduleChange(base.group,base,listOf(600),effective)
        db.scheduleChange(base.group,base,listOf(720),effective.plusDays(1))
        assertEquals(720,db.scheduled().single().minute)
        val snapshot=Archive.snapshot(store)
        val secret="sample test password".toCharArray()
        assertEquals(snapshot,Archive.open(Archive.seal(snapshot,secret),secret))
        db.cancelChange(base.group)
        db.applyScheduleChanges(effective.plusDays(1))
        assertEquals(base,db.active().single())
        assertTrue(db.scheduled().isEmpty())
    }

    @Test fun permanentlyDeletingAnOrdinaryTaskRemovesOnlyItsHistory() {
        val other=base.copy(id="other", title="Other task")
        db.save(base)
        db.save(other)
        val done=base.newOccurrence(day).finish(Result.DONE,42L)
        db.store(done)
        db.store(other.newOccurrence(day))
        assertThrows(IllegalStateException::class.java) { db.deletePermanently(base) }
        db.retire(base)
        val retired=checkNotNull(db.task(base.id))
        db.restore(retired)
        assertThrows(IllegalStateException::class.java) { db.deletePermanently(retired) }
        db.retire(base)
        val deleted=checkNotNull(db.task(base.id))
        db.deletePermanently(deleted)
        db.restore(deleted)
        assertNull(db.task(base.id))
        assertNull(db.find(base.id,day))
        assertEquals(other,db.active().single())
        assertEquals(other.id,db.allOccurrences().single().task)
    }

    @Test fun permanentBillDeletionAndBackupPreservePaymentAndInsightsHistory() {
        val bill=base.copy(category="Finance",payment=true,monthDay=10,amount=12000,installments=2,currency="USD")
        db.save(bill)
        val done=bill.newOccurrence(day).finish(Result.DONE,42L).copy(paidAmount=12000)
        val skipped=bill.newOccurrence(day-1).finish(Result.SKIPPED,32L)
        db.store(done)
        db.store(skipped)
        db.store(bill.newOccurrence(day+1))
        db.retire(bill)
        val retired=checkNotNull(db.task(bill.id))
        db.deletePermanently(retired)
        val archived=checkNotNull(db.task(bill.id))
        assertTrue(archived.historyOnly)
        assertEquals("USD",archived.currency)
        assertNull(archived.amount)
        assertNull(archived.installments)
        db.restore(retired)
        db.restore(archived)
        assertTrue(db.active().isEmpty())
        assertEquals(done,db.find(bill.id,day))
        assertEquals(skipped,db.find(bill.id,day-1))
        assertTrue(db.pending().isEmpty())
        val before=Archive.snapshot(store)
        val secret="sample test password".toCharArray()
        val restored=Archive.open(Archive.seal(before,secret),secret)
        assertEquals(before,restored)
        restored.replace(db,morning)
        assertEquals(before,Archive.snapshot(store))
        assertTrue(db.active().isEmpty())
        db.erasePayment(done)
        assertEquals(done.copy(paidAmount=null),db.find(bill.id,day))
    }

    @Test fun erasingARecordedAmountKeepsTheCompletionAndOtherPayments() {
        val bill=base.copy(category="Finance",payment=true,amount=12000,installments=2)
        db.save(bill)
        val old=bill.newOccurrence(day-1).finish(Result.DONE,42L).copy(paidAmount=10000)
        val current=bill.newOccurrence(day).finish(Result.DONE,50L).copy(paidAmount=12000)
        db.store(old)
        db.store(current)
        val stale=current.copy(paidAmount=13000)
        assertThrows(IllegalStateException::class.java) { db.erasePayment(stale) }
        assertEquals(22000L,db.allOccurrences().sumOf { it.paidAmount?:0 })
        db.erasePayment(current)
        assertEquals(10000L,db.allOccurrences().sumOf { it.paidAmount?:0 })
        assertEquals(2,db.confirmed(bill.id))
        assertEquals(old,db.find(bill.id,day-1))
        assertEquals(current.copy(paidAmount=null),db.find(bill.id,day))
        assertThrows(IllegalStateException::class.java) { db.erasePayment(current) }
        Delivery.refresh(ctx,db)
        assertTrue(db.pending().isEmpty())
    }

    @Test fun setupBillsStayDraftsUntilReviewAndKeepInstalmentDetails() {
        val bill=base.copy(category="Finance",title="Loan",payment=true,
            monthDay=31,amount=45000,principal=270000,installments=6)
        val prefs=ctx.options()
        prefs.stageSetupBill(bill)
        assertTrue(db.active().isEmpty())
        val drafts=prefs.setupBills()
        assertEquals(listOf(bill),drafts)
        repeat(2) { db.addSuggestions(drafts,morning) }
        val saved=db.active().single()
        assertEquals(31,saved.monthDay)
        assertEquals(45000L,saved.amount)
        assertEquals(270000L,saved.principal)
        assertEquals(6,saved.installments)
    }

    @Test fun aFutureMoveUsesTheOriginalSlotAndPreservesTheSeries() {
        db.save(base)
        val original=LocalDate.now().plusDays(3)
        val target=original.plusDays(1).atTime(10,30)
        db.moveFutureOccurrence(base,original,target,morning)
        val moved=checkNotNull(db.find(base.id,original.toEpochDay()))
        assertEquals(target.toLocalDate().toEpochDay(),moved.date)
        assertEquals(630,moved.minuteOf(base))
        assertEquals(base,db.active().single())
        db.scheduleChange(base.group,base,listOf(600),original)
        assertThrows(IllegalStateException::class.java) {
            db.moveFutureOccurrence(base,original,target.plusDays(2),morning)
        }
        assertEquals(moved,db.find(base.id,original.toEpochDay()))
    }

    @Test fun upgradesSchemaThreeBillHistoryAndRestoresLegacyBillWithoutAnAmount() {
        val name="third.db"
        ctx.deleteDatabase(name)
        val schema=JSONObject(File("schemas/org.helm.Store/3.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name,0,null).use { sql ->
            val tables=schema.getJSONArray("entities")
            for(i in 0 until tables.length()) {
                val table=tables.getJSONObject(i)
                val tableName=table.getString("tableName")
                fun create(row:JSONObject)=sql.execSQL(row.getString("createSql").replace("\${TABLE_NAME}",tableName))
                create(table)
                val indices=table.optJSONArray("indices")?:continue
                for(j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            sql.execSQL("INSERT INTO Routine (title,category,minute,anchor,every,weekdays,attempts,interval,monthDay,payment,id,deleted,installments,principal) VALUES ('Bill','Finance',600,1,1,0,3,5,25,1,?,0,3,90000)",arrayOf(base.id))
            sql.execSQL("INSERT INTO Occurrence (task,day,sent,last,result,paidAmount) VALUES (?,5,1,42,'DONE',30000)",arrayOf(base.id))
            sql.version=3
        }
        val upgraded=Room.databaseBuilder(ctx,Store::class.java,name).allowMainThreadQueries().build()
        try {
            val snapshot=Archive.snapshot(upgraded)
            assertEquals(3,snapshot.tasks.single().installments)
            assertNull(snapshot.tasks.single().scheduledFor)
            assertNull(snapshot.tasks.single().amount)
            assertEquals(30000L,snapshot.events.single().paidAmount)
            val secret="sample test password".toCharArray()
            Archive.open(Archive.seal(snapshot,secret),secret).replace(db,morning)
            assertEquals(snapshot.events,db.allOccurrences())
            assertEquals(90000L,db.active().single().principal)
            assertNull(db.active().single().amount)
        } finally { upgraded.close() }
    }

    @Test fun renamedSleepRolesSurviveEditsAndPortableBackups() {
        val bed=Routine("Wind down","Sleep",1380,day,sleepRole=SleepRole.BEDTIME)
        val wake=Routine("Start my day","Sleep",420,day+1,sleepRole=SleepRole.WAKE)
        db.save(bed)
        db.save(wake)
        db.store(bed.newOccurrence(day).finish(Result.DONE,1000L))
        db.store(wake.newOccurrence(day+1).finish(Result.DONE,1000L+480*MINUTE))
        db.replaceSlots(listOf(bed),bed.copy(title="Morning",sleepRole=SleepRole.WAKE),listOf(360),morning)
        val original=Archive.snapshot(store)
        val password="fixture secret".toCharArray()
        val decoded=Archive.open(Archive.seal(original,password),password)
        assertEquals(original,decoded)
        decoded.replace(db,morning)
        assertEquals(480*MINUTE,nights(db.allOccurrences(),db.allTasks().associateBy { it.id }).single().elapsed)
        assertEquals(SleepRole.WAKE,db.task(bed.id)!!.sleepRole)
    }

    @Test fun undoOnlyReopensTheSameUnchangedNonfinancialOutcome() {
        db.save(base)
        val original=base.newOccurrence(day).copy(sent=1,last=1000L)
        db.store(original)
        db.resolve(original,Result.DONE,false,at=1100L)
        val result=db.find(base.id,day)!!
        assertFalse(db.undoToday(original,result.copy(resolved=1200L),base))
        assertTrue(db.undoToday(original,result,base))
        val reopened=db.find(base.id,day)!!
        assertNull(reopened.result)
        assertEquals(original.sent,reopened.sent)
        assertNotEquals(original.key,reopened.key)
        db.resolve(original,Result.SKIPPED,false)
        assertEquals(reopened,db.find(base.id,day))
        assertFalse(db.undoToday(original,result,base))
    }

    @Test fun upgradeFromHelm032KeepsLegacySleepPairAndSchedule() {
        val name="fourth.db"
        ctx.deleteDatabase(name)
        val schema=JSONObject(File("schemas/org.helm.Store/4.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name,0,null).use { sql ->
            val tables=schema.getJSONArray("entities")
            for(i in 0 until tables.length()) {
                val table=tables.getJSONObject(i)
                val key=table.getString("tableName")
                fun create(row:JSONObject)=sql.execSQL(row.getString("createSql").replace("\${TABLE_NAME}",key))
                create(table)
                val indices=table.optJSONArray("indices")?:continue
                for(j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            for((i,title) in listOf("Bedtime","Wake up").withIndex()) {
                sql.execSQL("INSERT INTO Routine (title,category,minute,anchor,every,weekdays,attempts,interval,monthDay,payment,id,deleted) VALUES (?,'Sleep',?,1,1,0,3,5,0,0,?,0)",
                    arrayOf<Any>(title,if(i==0) 1380 else 420,"task$i"))
                sql.execSQL("INSERT INTO Occurrence (task,day,sent,last,result,resolved,label) VALUES (?,?,1,42,'DONE',?,?)",
                    arrayOf<Any>("task$i",day+i,1000L+i*480*MINUTE,title))
            }
            sql.version=4
        }
        val upgraded=Room.databaseBuilder(ctx,Store::class.java,name).allowMainThreadQueries().build()
        try {
            val current=upgraded.records()
            assertEquals(2,current.active().size)
            assertEquals(SleepRole.BEDTIME,current.task("task0")!!.effectiveRole)
            assertEquals(480*MINUTE,nights(current.allOccurrences(),current.active().associateBy {it.id}).single().elapsed)
        } finally { upgraded.close() }
    }

    @Test fun monthlyCheckInAndActivityBackUpWithoutChangingPastIncome() {
        val check=Routine("Review","Finance",600,day,monthDay=LocalDate.now().dayOfMonth)
        val pending=check.newOccurrence(day)
        db.save(check)
        db.save(base.copy(activityType="Breakfast",title="Before the gym"))
        db.store(pending)
        db.resolve(pending,Result.DONE,false,balance=40000,borrowed=60000,income=800000,extraIncome=50000)
        val recorded=db.find(check.id,day)!!
        assertEquals(850000L,recorded.received)
        assertEquals(-20000L,recorded.position)
        val secret="sample test password".toCharArray()
        val data=Archive.snapshot(store)
        val decoded=Archive.open(Archive.seal(data,secret),secret)
        assertEquals(data,decoded)
        decoded.replace(db,morning)
        assertEquals("Breakfast",db.task(base.id)!!.activityType)
        assertEquals(recorded,db.find(check.id,day))
        db.resolve(recorded,Result.SKIPPED,false)
        val skipped=db.find(check.id,day)!!
        assertNull(skipped.received)
        assertNull(skipped.position)
        assertNull(skipped.extraIncome)
    }

    @Test fun upgradeFromHelm040PreservesBalanceAndLeavesIncomeUnknown() {
        val name="helm040.db"
        ctx.deleteDatabase(name)
        val schema=JSONObject(File("schemas/org.helm.Store/5.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name,0,null).use { sql ->
            val tables=schema.getJSONArray("entities")
            for(i in 0 until tables.length()) {
                val table=tables.getJSONObject(i)
                val key=table.getString("tableName")
                fun create(row:JSONObject)=sql.execSQL(row.getString("createSql").replace("\${TABLE_NAME}",key))
                create(table)
                val indices=table.optJSONArray("indices")?:continue
                for(j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            sql.execSQL("INSERT INTO Routine (title,category,minute,anchor,every,weekdays,attempts,interval,monthDay,payment,id,deleted) VALUES ('Review','Finance',600,1,1,0,3,5,24,0,?,0)",arrayOf(base.id))
            sql.execSQL("INSERT INTO Occurrence (task,day,sent,last,result,balance,borrowed) VALUES (?,5,1,42,'DONE',40000,60000)",arrayOf(base.id))
            sql.version=5
        }
        val upgraded=Room.databaseBuilder(ctx,Store::class.java,name).allowMainThreadQueries().build()
        try {
            val saved=Archive.snapshot(upgraded).events.single()
            assertEquals(-20000L,saved.position)
            assertNull(saved.received)
            assertNull(saved.cycleStart)
        } finally { upgraded.close() }
    }
}
