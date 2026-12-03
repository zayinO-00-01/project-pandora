package com.projectpandora.api;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class ContentLabelsTests {
@Autowired org.springframework.test.web.servlet.MockMvc mvc;
@Autowired com.fasterxml.jackson.databind.ObjectMapper json;
@Autowired org.springframework.jdbc.core.JdbcTemplate db;
@Autowired jakarta.persistence.EntityManager entities;
String token(String name)throws Exception{return TaskPolicyTestSupport.token(mvc,json,name);}
@Test void archivedExistingLabelsDoNotBlockEditsButCannotBeNewlySelected()throws Exception {
 long owner=db.queryForObject("select id from users where username='staff'",Long.class);
 var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
 db.update("insert into work_logs(user_id,log_date,end_date,content,status,created_at,updated_at) values(?,?,?,'test','submitted',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",owner,today,today);
 long id=db.queryForObject("select max(id) from work_logs",Long.class);
 db.update("insert into work_labels(name,color,active) values('Historical','#ABCDEF',true)");
 long label=db.queryForObject("select id from work_labels where name='Historical'",Long.class);
 String selected=json.writeValueAsString(java.util.Map.of("labelIds",java.util.List.of(label)));
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(selected)).andExpect(status().isOk());
 db.update("update work_labels set active=false where id=?",label);
 entities.clear();
 String edit=json.writeValueAsString(java.util.Map.of("logDate",today.toString(),"content","edited","status","submitted","labelIds",java.util.List.of(label)));
 mvc.perform(put("/api/v1/logs/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isOk()).andExpect(jsonPath("$.content").value("edited"));
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(selected)).andExpect(status().isOk());
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content("{\"labelIds\":[]}")).andExpect(status().isOk());
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(selected)).andExpect(status().isBadRequest());
}
@Test void archivedTaskLabelSurvivesDefinitionChangeApproval()throws Exception {
 long owner=db.queryForObject("select id from users where username='staff'",Long.class);
 db.update("insert into work_labels(name,color,active) values('TaskHistory','#ABCDEF',true)");
 long label=db.queryForObject("select id from work_labels where name='TaskHistory'",Long.class);
 var values=new java.util.HashMap<String,Object>();
 values.put("title","task history");values.put("assigneeId",owner);
 values.put("startAt",java.time.Instant.now().toString());
 values.put("dueAt",java.time.Instant.now().plusSeconds(86400).toString());
 values.put("labelIds",java.util.List.of(label));
 var created=mvc.perform(post("/api/v1/tasks").header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(values))).andExpect(status().isCreated()).andReturn();
 long id=json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
 mvc.perform(put("/api/v1/tasks/"+id+"/approval").header("Authorization",token("team_lead")).contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"approved\"}")).andExpect(status().isOk());
 db.update("update work_labels set active=false where id=?",label);entities.clear();
 values.put("title","edited task history");
 mvc.perform(put("/api/v1/tasks/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(values))).andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("pending_change"));
 mvc.perform(post("/api/v1/tasks/"+id+"/approve").header("Authorization",token("team_lead")).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"approved\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("edited task history"));
}
@Test void multiLabelsPersistAndOtherAuthorsCannotChangeThem()throws Exception {
 long owner=db.queryForObject("select id from users where username='staff'",Long.class);
 var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
 db.update("insert into work_logs(user_id,log_date,end_date,content,status,created_at,updated_at) values(?,?,?,'test','submitted',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",owner,today,today);
 long id=db.queryForObject("select max(id) from work_logs",Long.class);
 db.update("insert into work_labels(name,color,active) values('A','#ABCDEF',true),('B','#123456',true)");
 var ids=db.queryForList("select id from work_labels where name in ('A','B') order by id",Long.class);
 String body=json.writeValueAsString(java.util.Map.of("labelIds",ids));
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.labels.length()").value(2));
 mvc.perform(get("/api/v1/content-labels").header("Authorization",token("staff"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].labels.length()").value(2));
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("team_lead")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
 mvc.perform(put("/api/v1/content-labels/log/"+id).header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content("{\"labelIds\":[]}")).andExpect(status().isOk()).andExpect(jsonPath("$.labels.length()").value(0));
 mvc.perform(get("/api/v1/content-labels")).andExpect(status().isUnauthorized());
}
@Test void newLogAndTaskSaveMultipleLabelsInTheirCreateTransaction()throws Exception {
 db.update("insert into work_labels(name,color,active) values('CreateA','#ABCDEF',true),('CreateB','#123456',true)");
 var ids=db.queryForList("select id from work_labels where name in ('CreateA','CreateB') order by id",Long.class);
 long owner=db.queryForObject("select id from users where username='founder'",Long.class);
 var start=java.time.Instant.now().plusSeconds(3600);
 String body=json.writeValueAsString(java.util.Map.of("title","multi","assigneeId",owner,"startAt",start.toString(),"dueAt",start.plusSeconds(3600).toString(),"labelIds",ids));
 mvc.perform(post("/api/v1/tasks").header("Authorization",token("founder")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
 body=json.writeValueAsString(java.util.Map.of("logDate",java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString(),"content","multi","labelIds",ids));
 mvc.perform(post("/api/v1/logs").header("Authorization",token("founder")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
 mvc.perform(get("/api/v1/content-labels").header("Authorization",token("founder"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].labels.length()").value(2)).andExpect(jsonPath("$[1].labels.length()").value(2));
}
@Test void initialReviewerReadsEveryLabelButCannotEditAndFounderCanEditReadableTask()throws Exception {
 db.update("insert into work_labels(name,color,active) values('ApprovalA','#ABCDEF',true),('ApprovalB','#123456',true)");
 var ids=db.queryForList("select id from work_labels where name in ('ApprovalA','ApprovalB') order by id",Long.class);
 long staff=db.queryForObject("select id from users where username='staff'",Long.class);
 var start=java.time.Instant.now().plusSeconds(60);
 var created=mvc.perform(post("/api/v1/tasks").header("Authorization",token("team_lead"))
     .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
         "title","标签审核任务","assigneeId",staff,"startAt",start.toString(),"dueAt",start.plusSeconds(86400).toString(),"labelIds",ids))))
     .andExpect(status().isCreated()).andReturn().getResponse();
 long id=json.readTree(created.getContentAsString()).get("id").asLong();
 String reviewer=token("leader");
 mvc.perform(get("/api/v1/tasks/"+id).header("Authorization",reviewer)).andExpect(status().isOk());
 mvc.perform(get("/api/v1/content-labels").header("Authorization",reviewer)).andExpect(status().isOk())
     .andExpect(jsonPath("$[0].contentId").value(id)).andExpect(jsonPath("$[0].labels.length()").value(2));
 mvc.perform(put("/api/v1/content-labels/task/"+id).header("Authorization",reviewer)
     .contentType(MediaType.APPLICATION_JSON).content("{\"labelIds\":[]}")).andExpect(status().isForbidden());
 mvc.perform(get("/api/v1/content-labels").header("Authorization",token("staff"))).andExpect(status().isOk())
     .andExpect(jsonPath("$.length()").value(0));
 mvc.perform(put("/api/v1/tasks/"+id+"/approval").header("Authorization",reviewer)
     .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"approved\"}")).andExpect(status().isOk());
 mvc.perform(put("/api/v1/content-labels/task/"+id).header("Authorization",token("founder"))
     .contentType(MediaType.APPLICATION_JSON).content("{\"labelIds\":[]}"))
     .andExpect(status().isOk()).andExpect(jsonPath("$.labels.length()").value(0));
 mvc.perform(put("/api/v1/content-labels/task/"+id).header("Authorization",reviewer)
     .contentType(MediaType.APPLICATION_JSON).content("{\"labelIds\":[]}")).andExpect(status().isForbidden());
}
@Test void managersReadLabelledSubmittedLogsButNeverAnotherUsersDraftLabels()throws Exception {
 db.update("insert into work_labels(name,color,active) values('VisibleLog','#ABCDEF',true)");
 long label=db.queryForObject("select id from work_labels where name='VisibleLog'",Long.class);
 String staff=token("staff");
 var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
 long submitted=0;
 for(String state:java.util.List.of("submitted","draft")) {
  var date=state.equals("submitted")?today:today.minusDays(1);
  var response=mvc.perform(post("/api/v1/logs").header("Authorization",staff).contentType(MediaType.APPLICATION_JSON)
      .content(json.writeValueAsString(java.util.Map.of("logDate",date.toString(),"content",state,"status",state,"labelIds",java.util.List.of(label)))))
      .andExpect(status().isCreated()).andReturn().getResponse();
  if(state.equals("submitted"))submitted=json.readTree(response.getContentAsString()).get("id").asLong();
 }
 mvc.perform(get("/api/v1/content-labels").header("Authorization",staff)).andExpect(status().isOk())
     .andExpect(jsonPath("$.length()").value(2));
 mvc.perform(get("/api/v1/content-labels").header("Authorization",token("team_lead"))).andExpect(status().isOk())
     .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].contentId").value(submitted))
     .andExpect(jsonPath("$[0].labels.length()").value(1));
}

@Test void deletingLabelClearsTaskAndLogReferencesButKeepsOtherLabelsAndRecords()throws Exception {
 db.update("insert into work_labels(name,color,active) values('RemoveMe','#ABCDEF',true),('KeepMe','#123456',true)");
 long removed=db.queryForObject("select id from work_labels where name='RemoveMe'",Long.class);
 long kept=db.queryForObject("select id from work_labels where name='KeepMe'",Long.class);
 long owner=db.queryForObject("select id from users where username='founder'",Long.class);
 var task=java.util.Map.of("title","KeepTask","assigneeId",owner,"startAt","2090-01-01T09:00:00Z","dueAt","2090-01-02T18:00:00Z","labelId",removed,"labelIds",java.util.List.of(removed,kept));
 mvc.perform(post("/api/v1/tasks").header("Authorization",token("founder")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(task))).andExpect(status().isCreated());
 var log=java.util.Map.of("logDate",java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString(),"content","KeepLog","labelId",removed,"labelIds",java.util.List.of(removed,kept));
 mvc.perform(post("/api/v1/logs").header("Authorization",token("founder")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(log))).andExpect(status().isCreated());
 mvc.perform(delete("/api/v1/labels/"+removed).header("Authorization",token("staff"))).andExpect(status().isForbidden());
 mvc.perform(delete("/api/v1/labels/"+removed).header("Authorization",token("founder"))).andExpect(status().isOk());
 entities.clear();
 org.assertj.core.api.Assertions.assertThat(db.queryForObject("select count(*) from dispatch_tasks where title='KeepTask' and label_id is null",Integer.class)).isEqualTo(1);
 org.assertj.core.api.Assertions.assertThat(db.queryForObject("select count(*) from work_logs where content='KeepLog' and label_id is null",Integer.class)).isEqualTo(1);
 for(String ids:db.queryForList("select label_ids from content_label_sets where kind in ('task','log')",String.class))
  org.assertj.core.api.Assertions.assertThat(json.readValue(ids,Long[].class)).doesNotContain(removed).contains(kept);
 mvc.perform(get("/api/v1/content-labels").header("Authorization",token("founder"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].labels.length()").value(1));
}
@Autowired com.projectpandora.api.label.DeletedLabelCleanup cleanup;
@Test void startupCleanupRemovesPreviouslyDeletedLabelsAndIsRepeatable()throws Exception {
 db.update("insert into work_labels(name,color,active) values('PreviouslyDeleted','#ABCDEF',false)");
 long id=db.queryForObject("select id from work_labels where name='PreviouslyDeleted'",Long.class);
 db.update("insert into content_label_sets(kind,content_id,label_ids) values('task',99999,?)","["+id+"]");
 cleanup.run(null);cleanup.run(null);
 org.assertj.core.api.Assertions.assertThat(db.queryForObject("select label_ids from content_label_sets where content_id=99999",String.class)).isEqualTo("[]");
}
}
