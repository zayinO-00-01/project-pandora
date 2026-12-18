package com.projectpandora.app.data
import org.junit.Test
import org.junit.Assert.*
import java.time.Instant
class TaskDisplayStateTest {
 private val now=Instant.parse("2026-12-05T08:00:00Z")
 private fun task(status: String,start: String?,due: String?)=DispatchTask(1,"t","","normal",status,due,null,"",1,2,"a","b","","").copy(startAt=start)
 @Test fun startTimeAutomaticallyMakesTodoInProgress(){assertEquals("doing",taskDisplayState(task("todo","2026-12-05T07:00:00Z","2026-12-06T08:00:00Z"),now))}
 @Test fun overdueIsExclusiveAndDoneTakesPrecedence(){assertEquals("overdue",taskDisplayState(task("todo",null,"2026-12-04T08:00:00Z"),now));assertEquals("done",taskDisplayState(task("done",null,"2026-12-04T08:00:00Z"),now))}
 @Test fun futureStartIsWaiting(){assertEquals("todo",taskDisplayState(task("todo","2026-12-06T08:00:00Z","2026-12-07T08:00:00Z"),now))}
}
