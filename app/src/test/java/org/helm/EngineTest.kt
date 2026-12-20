package org.helm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private val zone = ZoneId.of("Africa/Casablanca")
    private val date = LocalDate.of(2026,1,31)
    private val day = date.toEpochDay()
    private val task = Routine("Read","Other",480,day)
    private val o = Occurrence(task.id,day)
    private val t = task.due(day,zone)
    @Test fun weekly() {
        assertEquals(date.plusDays(2),task.copy(weekdays=1).next(date))
        assertEquals(date,task.next(date.minusDays(2)))
    }
    @Test fun calendarDays() {
        val r = task.copy(every=3)
        assertEquals(date.plusDays(6),r.next(date.plusDays(4)))
        assertFalse(r.includes(date.minusDays(3)))
    }
    @Test fun february() {
        val r = task.copy(monthDay=31)
        assertTrue(r.includes(LocalDate.of(2026,2,28)))
        assertTrue(r.includes(LocalDate.of(2028,2,29)))
        assertEquals(LocalDate.of(2026,3,31),r.next(LocalDate.of(2026,3,1)))
    }
    @Test fun expiry() {
        var pending=o
        repeat(3) { index ->
            val at=t+index*5*MINUTE
            assertEquals(Step.Wait(at),plan(task,pending,at-1,zone))
            assertEquals(Step.Post,plan(task,pending,at,zone))
            pending=pending.copy(sent=index+1,last=at)
        }
        val end=t+40*MINUTE
        assertEquals(Step.Wait(end),plan(task,pending,end-1,zone))
        assertEquals(Step.Close(Result.UNANSWERED),plan(task,pending,end,zone))
        assertEquals(Step.Wait(t+30*MINUTE),plan(task.copy(attempts=1),o.copy(sent=1,last=t),t,zone))
    }
    @Test fun late() {
        assertEquals(Step.Post,plan(task,o,t+30*MINUTE-1,zone))
        assertEquals(Step.Close(Result.UNDELIVERED),plan(task,o,t+30*MINUTE,zone))
        val midnight=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val bill=task.copy(payment=true)
        assertEquals(Step.Post,plan(bill,o,midnight-1,zone))
        assertEquals(Step.Close(Result.UNDELIVERED),plan(bill,o,midnight,zone))
        assertEquals(Step.Wait(midnight+25*MINUTE),plan(bill,o.copy(sent=3,last=midnight-5*MINUTE),midnight,zone))
    }
    @Test fun firstActionWins() {
        for (result in listOf(Result.DONE,Result.SKIPPED)) {
            val done=o.finish(result,t)
            assertEquals(done,done.finish(Result.SKIPPED,t+100))
            assertEquals(Step.Idle,plan(task,done,t+MINUTE,zone))
        }
    }
    @Test fun rate() {
        assertNull(consistency(listOf(null,Result.UNDELIVERED)))
        assertEquals(75,consistency(List(9){Result.DONE}+List(3){Result.SKIPPED}+listOf(null,Result.UNDELIVERED)))
    }
    @Test fun casablancaOffsetChange() {
        val march = LocalDate.of(2025,3,1)
        val april = LocalDate.of(2025,4,10)
        for (d in listOf(march,april)) {
            val due=Instant.ofEpochMilli(task.due(d.toEpochDay(),zone)).atZone(zone)
            assertEquals(LocalTime.of(8,0),due.toLocalTime())
        }
        assertNotEquals(march.atStartOfDay(zone).offset,april.atStartOfDay(zone).offset)
    }
    @Test fun delayedRetryDoesNotBurst() {
        val late=t+12*MINUTE
        assertEquals(Step.Post,plan(task,o.copy(sent=1,last=t),late,zone))
        assertEquals(Step.Wait(late+5*MINUTE),plan(task,o.copy(sent=2,last=late),late,zone))
        assertEquals(Step.Idle,plan(task.copy(deleted=true),o,t,zone))
    }
}
