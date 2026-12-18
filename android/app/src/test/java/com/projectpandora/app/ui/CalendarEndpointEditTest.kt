package com.projectpandora.app.ui
import org.junit.Test
import org.junit.Assert.assertEquals
import java.time.LocalDateTime
class CalendarEndpointEditTest {
 @Test fun editsEndWithoutChangingStartOnSameDay(){assertEquals("2026-12-05 09:00" to "2026-12-05 20:30",taskTimeRangeAfterSelection("2026-12-05 09:00","2026-12-05 18:00",LocalDateTime.of(2026,12,5,20,30),false))}
 @Test fun editsStartWithoutOverwritingEnd(){assertEquals("2026-12-04 08:00" to "2026-12-05 18:00",taskTimeRangeAfterSelection("2026-12-05 09:00","2026-12-05 18:00",LocalDateTime.of(2026,12,4,8,0),true))}
}
