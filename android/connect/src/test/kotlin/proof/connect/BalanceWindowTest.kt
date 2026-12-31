package proof.connect

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Currency

class BalanceWindowTest {
    @Test fun displayKeepsMinorUnitsAndGroupsLargeNumbers() {
        val locale=java.util.Locale.US
        assertEquals("1,234",Currency.getInstance("JPY").displayAmount(1234,locale))
        assertEquals("-1,234.001",Currency.getInstance("KWD").displayAmount(-1234001,locale))
        assertEquals("-92,233,720,368,547,758.08",Currency.getInstance("GBP").displayAmount(Long.MIN_VALUE,locale))
    }

    @Test fun windowsUseUtcDaysAndRetainEarlierReadings() {
        val day = 86_400_000L
        val details = BankDetails("GB","Test bank","","")
        var log = ManualLog("sample",details,Currency.getInstance("GBP"),emptyList())
        for(i in listOf(0L,5L,16L,23L,24L,30L)) log=log.record(ManualEntry(day*i,i))
        log=log.record(ManualEntry(day*31-1,99))
        assertEquals(listOf(99L,24L),log.entries.inWindow(7).map { it.minor })
        assertEquals(listOf(99L,24L,23L),log.entries.inWindow(14).map { it.minor })
        assertEquals(5,log.entries.inWindow(30).size)
        assertEquals(6,log.entries.size)
    }
    @Test fun savedWhenCountsCalendarDays() {
        val india=java.time.ZoneId.of("Asia/Kolkata")
        val late=1_798_653_600_000L // 23:30 in India
        fun at(later:Long)=savedWhen(late,late+later,india)
        assertEquals("Saved today",at(0))
        assertEquals("Saved yesterday. Add today’s balance.",at(3_600_000))
        assertEquals("Saved 3 days ago. Add today’s balance.",at(3*86_400_000L))
        assertEquals("Saved today",at(-86_400_000))
    }
}
