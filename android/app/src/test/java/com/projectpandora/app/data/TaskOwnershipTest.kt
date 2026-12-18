package com.projectpandora.app.data
import org.junit.Test
import org.junit.Assert.*
class TaskOwnershipTest {
 private fun task(id:Long,creator:Long,assignee:Long)=DispatchTask(id,"相同标题","演示任务：测试","normal","todo",null,null,"",creator,assignee,"创建人$creator","责任人$assignee","","")
 @Test fun sameTitleDoesNotMeanSameTaskOrTransferOwnershipOnAccountSwitch(){
  val a=task(1,10,20);val b=task(2,20,10);val tasks=listOf(a,b)
  assertEquals(listOf(1L),tasks.filter{personalTaskMatch(it,10,"created")}.map{it.id})
  assertEquals(listOf(2L),tasks.filter{personalTaskMatch(it,20,"created")}.map{it.id})
  assertEquals(listOf(2L),tasks.filter{personalTaskMatch(it,10,"assigned")}.map{it.id})
  assertEquals(listOf(1L),tasks.filter{personalTaskMatch(it,20,"assigned")}.map{it.id})
  assertEquals(10L,a.createdBy);assertEquals(20L,a.assigneeId);assertEquals("创建人10",a.creatorName)
  assertNotEquals(taskDisplayTitle(a),taskDisplayTitle(b))
  assertFalse(taskDisplayTitle(a).contains("演示"))
 }
 @Test fun allResponsiblePeopleAreMatchedWithoutChangingCreator(){val t=task(3,10,20).copy(assigneeIds=listOf(20,30));assertTrue(personalTaskMatch(t,30,"assigned"));assertFalse(personalTaskMatch(t,30,"created"));assertFalse(personalTaskMatch(t,40,"all"))}
 @Test fun oldRepeatedTemplatesAreHiddenButRealAndEditedTasksArePreserved(){
  val old=task(8,10,10).copy(title="项目执行 · 梳理本周交付清单",detail="演示任务：旧模板")
  assertTrue(isLegacyTaskExample(old))
  assertTrue(isLegacyTaskExample(old.copy(title="项目执行 · 核对项目验收流程",detail="任务内容：核对项目验收流程。\n目标：明确交付范围，记录过程与结果。")))
  assertFalse(isLegacyTaskExample(old.copy(detail="任务内容：梳理本周交付清单。")))
  assertFalse(isLegacyTaskExample(old.copy(detail="用户真实创建的任务")))
  assertFalse(isLegacyTaskExample(old.copy(title="用户已经重新编辑标题")))
  assertTrue(taskBoardTasks(listOf(old),10).isEmpty());assertTrue(relatedTasks(listOf(old),10).isEmpty())
 }
 @Test fun roleExamplesAreDistinctDraftSuggestions(){val examples=listOf("FOUNDER","DEPT_HEAD","TEAM_LEAD","STAFF").map{roleTaskExample(it)};assertEquals(4,examples.map{it.first}.toSet().size);assertTrue(examples.all{it.second.isNotBlank() && !it.second.contains("示例") && !it.first.contains("DEMO")})}

 @Test fun legacyResponseMissingDetailIsNotMistakenForDemo(){val value=com.google.gson.Gson().fromJson("""{"id":1,"title":"真实任务","createdBy":10,"assigneeId":10}""",DispatchTask::class.java);assertFalse(isLegacyTaskExample(value));assertEquals("真实任务",taskDisplayTitle(value))}

}
