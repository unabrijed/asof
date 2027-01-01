package proof.connect

import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceWindowTest {
    @Test fun windowsUseUtcDaysEndingOnTheLastReading() {
        val day=86_400_000L
        val rows=listOf(day*31-1,day*24,day*23,day*16,day*5,0L).map { Row(it,Reading("sample",it/day)) }
        assertEquals(listOf(30L,24L),rows.inWindow(7).map { it.reading.minor })
        assertEquals(listOf(30L,24L,23L),rows.inWindow(14).map { it.reading.minor })
        assertEquals(5,rows.inWindow(30).size)
        assertEquals(0,emptyList<Row>().inWindow(30).size)
    }
}
