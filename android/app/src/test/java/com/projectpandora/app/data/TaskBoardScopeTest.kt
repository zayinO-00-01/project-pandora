package com.projectpandora.app.data
import org.junit.Test
import org.junit.Assert.*
import java.time.Instant
class TaskBoardScopeTest {
 private val now=Instant.parse("2026-12-05T12:00:00Z")
 private fun task(id: Long,creator: Long,assignee: Long)=DispatchTask(id,"任务$id","","normal","todo","2026-12-08T12:00:00Z",null,"",creator,assignee,"创建人","责任人","","")
 @Test fun newlyCreatedTaskAssignedToSomeoneElseImmediatelyAppears(){
  val existing=task(1,2,1);val created=task(2,1,3)
  assertEquals(listOf(1L),taskBoardTasks(listOf(existing),1,now).map{it.id})
  assertEquals(setOf(1L,2L),taskBoardTasks(listOf(created,existing),1,now).map{it.id}.toSet())
 }
 @Test fun pendingCreatedAndMultiAssigneeTasksAreIncludedButUnrelatedAndDeletedAreNot(){
  val pending=task(1,1,2).copy(approvalStatus="pending")
  val shared=task(2,3,4).copy(assigneeIds=listOf(4,1))
  assertEquals(listOf(1L,2L),taskBoardTasks(listOf(pending,shared,task(3,3,4),task(4,1,2).copy(deleted=true)),1,now).map{it.id})
  assertTrue(taskBoardTasks(listOf(pending),null,now).isEmpty())
 }
}
