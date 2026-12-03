package com.projectpandora.app.ui

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class TaskTimeSelectionTest {
    private val start=LocalDateTime.of(2026,11,29,9,0)
    private val due=start.plusDays(1)
    private val minimum=start.minusHours(1)

    @Test fun endpointsEnforceChronologyIncludingSameDayMinutes() {
        assertNotNull(taskTimeSelectionError(due.plusMinutes(1),true,start,due,minimum))
        assertNotNull(taskTimeSelectionError(start.minusMinutes(1),false,start,due,minimum))
        assertNull(taskTimeSelectionError(start,false,start,due,minimum))
        assertNull(taskTimeSelectionError(due,true,start,due,minimum))
    }
    @Test fun deadlineRechecksNowWhileHistoricalStartAndUnsetEndpointsRemainSupported() {
        assertNotNull(taskTimeSelectionError(minimum.minusMinutes(1),false,null,null,minimum))
        assertNull(taskTimeSelectionError(minimum,false,null,null,minimum))
        assertNull(taskTimeSelectionError(minimum.minusDays(30),true,null,null,minimum))
    }
    @Test fun firstConfirmedSelectionStartsRangeAndSecondSetsDeadline() {
        val first=taskTimeRangeAfterSelection("","",start)
        assertEquals("2026-11-29 09:00" to "",first)
        val second=taskTimeRangeAfterSelection(first.first,first.second,due)
        assertEquals("2026-11-29 09:00" to "2026-11-30 09:00",second)
        assertEquals(first.first to "2026-12-01 09:00",taskTimeRangeAfterSelection(second.first,second.second,due.plusDays(1)))
    }
    @Test fun clearedRangeStartsOverAndSameDayTimesRemainDistinct() {
        val first=taskTimeRangeAfterSelection("","",start.plusHours(1))
        val second=taskTimeRangeAfterSelection(first.first,first.second,start.plusHours(2))
        assertEquals("2026-11-29 10:00" to "2026-11-29 11:00",second)
    }
}
