package org.helm

import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate

class ReportsTest {
    @Test fun civilTimeAndTypedValidation() {
        assertEquals(0,minuteOfDay("12","00",true,false))
        assertEquals(720,minuteOfDay("12","00",true,true))
        assertEquals(1143,minuteOfDay("7","03",true,true))
        assertEquals(1439,minuteOfDay("23","59",false,false))
        assertNull(minuteOfDay("24","00",false,false))
        assertNull(minuteOfDay("0","30",true,true))
        assertNull(minuteOfDay("12","60",true,true))
        assertNull(minuteOfDay("","15",false,false))
    }

    @Test fun billCycleHandlesMonthEndAndLeapYear() {
        fun epoch(value:String)=LocalDate.parse(value).toEpochDay()
        val march=epoch("2024-03-31")
        assertEquals(Cycle(epoch("2024-03-01"),march),cycleEndingBy(march,31,0))
        val february=Cycle(epoch("2024-02-01"),epoch("2024-02-29"))
        assertEquals(february,cycleEndingBy(march,31,1))
        assertEquals(february,cycleEndingBy(march-1,31,0))
        assertEquals(Cycle(epoch("2026-02-25"),epoch("2026-03-24")),cycleEndingBy(epoch("2026-04-01"),24,0))
    }

    @Test fun incomeIsNeverInferredFromDebtOrFuturePlans() {
        val sample=Occurrence("id",1,balance=40000,borrowed=60000,result=Result.DONE)
        assertEquals(-20000L,sample.position)
        assertNull(sample.received)
        assertNull(shareOfIncome(340000,sample.received))
        assertNull(shareOfIncome(0,0))
        assertEquals("40%",shareOfIncome(340000,sample.copy(income=800000,extraIncome=50000).received))
        assertFalse(validIncome(null,100))
        assertFalse(validIncome(-1,null))
        assertTrue(validIncome(0,100))
    }

    @Test fun overviewRespectsPrivacyAndExclusions() {
        val habit=Routine("Walk","Fitness",600,1)
        val finance=Routine("Rent","Finance",420,1,payment=true,monthDay=2)
        val monthly=finance.copy(payment=false,id="check")
        val events=listOf(habit.newOccurrence(1).finish(Result.DONE,1),habit.newOccurrence(2).finish(Result.SKIPPED,2),
            habit.newOccurrence(3).finish(Result.UNANSWERED,3),habit.newOccurrence(4).finish(Result.UNDELIVERED,4),
            habit.newOccurrence(5).copy(flexible=true,result=Result.SKIPPED),habit.newOccurrence(6),
            finance.newOccurrence(2).copy(paidAmount=500,result=Result.DONE),monthly.newOccurrence(2).finish(Result.DONE,2))
        val tasks=listOf(habit,finance,monthly).associateBy { it.id }
        val hidden=ReportData(tasks,events,true)
        assertTrue(hidden.inRange(1,6,"Finance").isEmpty())
        assertEquals(33,hidden.eligible(hidden.inRange(1,6)).countDone().percent)
        val all=ReportData(tasks,events,false)
        assertEquals(50,all.eligible(all.inRange(1,6)).countDone().percent)
        assertNull(all.eligible(all.inRange(6,7)).countDone().percent)
    }

    @Test fun suggestionsStayInCategoryAndGuidesRespectKind() {
        val walking=Routine("Walking","Fitness",1,1)
        val tasks=listOf(walking,Routine("Personal bill","Finance",1,1))
        assertEquals("Walking",titleChoices("Fitness","",tasks).last())
        assertEquals(listOf("Cycling"),titleChoices("Fitness","cycl",tasks))
        assertFalse("Personal bill" in titleChoices("Other","",tasks))
        assertTrue(activitySession("Cycling","Strength").movements.first().contains("Pedal"))
        assertEquals("Breakfast",titleKind("Nutrition","breakfast"))
    }
}
