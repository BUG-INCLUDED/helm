package org.helm

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CurrencyTest {
    @Test fun recommendationsUseCountryAndSupportSharedCurrencies() {
        for ((region, code) in mapOf("ma" to "MAD", "US" to "USD", "GB" to "GBP", "FR" to "EUR",
            "DE" to "EUR", "CA" to "CAD", "JP" to "JPY", "KW" to "KWD", "AE" to "AED")) {
            assertEquals(code, currencyForRegion(region))
        }
        assertNull(currencyForRegion(""))
        assertNull(currencyForRegion("ZZ"))
        val rows=currencyOptions(Locale.US)
        val euro=rows.single { it.code=="EUR" }
        assertTrue(euro.regions.containsAll(listOf("Germany","France")))
        assertTrue(rows.all { validCurrency(it.code) })
    }

    @Test fun formatAndEditDoNotRoundValuesOrIncludeSymbolsInFields() {
        assertEquals(4999L,paidMinorUnits("49.99","USD"))
        assertEquals(4999L,paidMinorUnits("٤٩٫٩٩","MAD"))
        assertEquals(75L,paidMinorUnits("75","JPY"))
        assertNull(paidMinorUnits("75.2","JPY"))
        assertEquals(75321L,paidMinorUnits("75,321","KWD"))
        assertNull(paidMinorUnits("75.321","EUR"))
        assertNull(money("1000000000000",code="JPY"))
        assertEquals("-$49.99",(-4999L).asAmount("USD"))
        assertEquals("49.99",4999L.asInput("USD"))
        for(item in currencyOptions(Locale.US)) for(n in listOf(-1L,0L,24501L,999999999999L)) {
            assertEquals(n,money(n.asInput(item.code),true,item.code))
        }
    }

    @Test fun plansReportsAndArchiveKeepCurrenciesSeparate() {
        val a=Routine("Rent","Finance",600,1,monthDay=1,payment=true,amount=5600)
        val b=Routine("Service","Finance",600,1,monthDay=1,payment=true,amount=900,currency="USD")
        val c=Routine("Check-in","Finance",800,1,monthDay=1,currency="USD")
        val tasks=listOf(a,b,c)
        val events=listOf(a,b).map { it.newOccurrence(1).copy(result=Result.DONE,paidAmount=it.amount) } +
            c.newOccurrence(1).copy(result=Result.DONE,balance=5000,borrowed=6000,income=9000)
        val data=ReportData(tasks.associateBy { it.id },events,false)
        assertEquals(5600L,monthlyBills(tasks,emptyMap(),"MAD"))
        assertEquals(900L,monthlyBills(tasks,emptyMap(),"USD"))
        assertEquals(0L,monthlyBills(tasks,emptyMap(),"EUR"))
        assertEquals("income",planKey("income","MAD"))
        assertNotEquals(planKey("income","MAD"),planKey("income","USD"))
        val usd=data.forCurrency("USD").inRange(1,1,"Finance")
        assertEquals(2,usd.size)
        assertEquals("10%",shareOfIncome(usd.sumOf { it.paidAmount?:0 },usd.last().received))
        assertEquals(listOf(events.first()),data.forCurrency("MAD").rows)
        val snapshot=Snapshot(tasks,events)
        val password="currency test password".toCharArray()
        assertEquals(snapshot,Archive.open(Archive.seal(snapshot,password),password))
        assertThrows(IllegalArgumentException::class.java) {
            Snapshot(listOf(a.copy(currency="ZZZ")),emptyList()).validate()
        }
    }
}
