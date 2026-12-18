package com.projectpandora.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.task.TaskExpiryService;
import com.projectpandora.api.user.UserRepository;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class TaskExpiryTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate db;
    @Autowired TaskExpiryService expiry;
    @Autowired EntityManager em;
    @Autowired com.projectpandora.api.notification.NotificationService notifications;

    long create(String actor) throws Exception {
        var payload=json.createObjectNode().put("title","超时审批测试").put("assigneeId",users.findByUsername("staff").orElseThrow().getId())
            .put("startAt","2090-01-01T09:00:00Z").put("dueAt","2090-01-02T18:00:00Z");
        return json.readTree(mvc.perform(post("/api/v1/tasks").header("Authorization",token(actor))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    String token(String actor) throws Exception { return TaskPolicyTestSupport.token(mvc,json,actor); }

    ResultActions decide(long id,String decision,String note) throws Exception {
        return mvc.perform(put("/api/v1/tasks/"+id+"/approval").header("Authorization",token("team_lead"))
            .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("decision",decision).put("note",note).toString()));
    }

    void past(long id) {
        Instant now=Instant.now();
        db.update("update dispatch_tasks set start_at=?, due_at=? where id=?",
            Timestamp.from(now.minusSeconds(60)),Timestamp.from(now.minusSeconds(30)),id);
        em.clear();
    }

    @Test void expiredPendingTaskRemainsInCreatorHistoryAndPreservesAssociations() throws Exception {
        long id=create("staff");
        long creator=users.findByUsername("staff").orElseThrow().getId();
        long manager=users.findByUsername("team_lead").orElseThrow().getId();
        db.update("insert into content_label_sets(kind,content_id,label_ids) values('task',?,'[42]')",id);
        db.update("insert into task_keywords(task_id,created_by,text) values(?,?,'retained')",id,creator);
        db.update("insert into task_notes(task_id,user_id,content,updated_at) values(?,?,'retained',CURRENT_TIMESTAMP)",id,creator);
        db.update("insert into task_reviews(task_id,applicant_id,reviewer_id,operation,payload,status,base_version,created_at) "
            +"values(?,?,?,'CHANGE','{}','rejected',0,CURRENT_TIMESTAMP)",id,creator,manager);

        mvc.perform(get("/api/v1/tasks/pending-approvals").header("Authorization",token("team_lead")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        past(id);
        expiry.expirePendingCreationTasks();
        expiry.expirePendingCreationTasks();
        em.flush();

        for(String table:List.of("task_assignees","task_notes","task_keywords","task_reviews"))
            assertThat(db.queryForObject("select count(*) from "+table+" where task_id=?",Integer.class,id)).as(table).isEqualTo(1);
        assertThat(db.queryForObject("select count(*) from task_events where task_id=? and event_type='created'",Integer.class,id)).isEqualTo(1);
        assertThat(db.queryForObject("select count(*) from task_events where task_id=? and event_type='approval_expired' and actor_id is null",
            Integer.class,id)).isEqualTo(1);
        assertThat(db.queryForObject("select label_ids from content_label_sets where kind='task' and content_id=?",String.class,id)).isEqualTo("[42]");
        assertThat(db.queryForObject("select count(*) from notifications where task_id=? and user_id=? and type='task_approval_pending'",Integer.class,id,manager)).isZero();
        assertThat(db.queryForObject("select count(*) from notifications where task_id=? and user_id=? and type='task_creation_expired'",Integer.class,id,creator)).isEqualTo(1);

        mvc.perform(get("/api/v1/tasks").header("Authorization",token("staff")))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/api/v1/tasks/"+id).header("Authorization",token("staff")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("rejected"))
            .andExpect(jsonPath("$.approvalNote").value(containsString("超时关闭")))
            .andExpect(jsonPath("$.reviewerId").value(nullValue())).andExpect(jsonPath("$.reviewedAt").isNotEmpty())
            .andExpect(jsonPath("$.deleted").value(false)).andExpect(jsonPath("$.status").value("todo"));
        mvc.perform(get("/api/v1/tasks/pending-approvals").header("Authorization",token("team_lead")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        decide(id,"approved","").andExpect(status().isConflict());
    }

    @Test void proposedDeadlineClosesOnlyThePendingRequestOnce() throws Exception {
        long id=create("staff");
        decide(id,"approved","").andExpect(status().isOk());
        long creator=users.findByUsername("staff").orElseThrow().getId();
        long manager=users.findByUsername("team_lead").orElseThrow().getId();
        db.update("insert into task_reviews(task_id,applicant_id,reviewer_id,operation,payload,status,base_version,created_at) "
            +"values(?,?,?,'RESCHEDULE',?,'pending',0,CURRENT_TIMESTAMP)",id,creator,manager,
            json.createObjectNode().put("dueAt",Instant.now().minusSeconds(1).toString()).toString());
        notifications.notifyUser(manager,"task-review","任务待审核","改期申请",id);
        notifications.notifyUser(manager,"task-review","任务审核已批准","历史结果",id);
        em.flush();
        long request=db.queryForObject("select id from task_reviews where task_id=?",Long.class,id);
        mvc.perform(put("/api/v1/task-reviews/"+request).header("Authorization",token("team_lead"))
            .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("status","approved").toString()))
            .andExpect(status().isConflict());
        expiry.expirePendingCreationTasks();
        expiry.expirePendingCreationTasks();
        em.flush();
        assertThat(db.queryForList("select title from notifications where task_id=? and type='task-review'",String.class,id)).containsExactly("任务审核已批准");
        assertThat(db.queryForObject("select status from task_reviews where task_id=?",String.class,id)).isEqualTo("expired");
        assertThat(db.queryForObject("select count(*) from notifications where task_id=? and user_id=? and type='task_review_expired'",Integer.class,id,creator)).isEqualTo(1);
    }

    @Test void automaticClosureHistorySurvivesResubmission() throws Exception {
        long id=create("staff");
        long creator=users.findByUsername("staff").orElseThrow().getId();
        past(id);
        expiry.expirePendingCreationTasks();

        var resubmission=json.createObjectNode().put("title","重新提交").put("assigneeId",creator)
            .put("startAt","2090-02-01T09:00:00Z").put("dueAt","2090-02-02T18:00:00Z");
        mvc.perform(put("/api/v1/tasks/"+id).header("Authorization",token("staff"))
                .contentType(MediaType.APPLICATION_JSON).content(resubmission.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("pending"));

        mvc.perform(get("/api/v1/tasks/"+id).header("Authorization",token("staff")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("pending"))
            .andExpect(jsonPath("$.approvalNote").value(""))
            .andExpect(jsonPath("$.approvalExpiryHistory.length()").value(1))
            .andExpect(jsonPath("$.approvalExpiryHistory[0].reason").value(containsString("超时关闭")))
            .andExpect(jsonPath("$.approvalExpiryHistory[0].closedAt").isNotEmpty());
    }

    @Test void expiryLeavesFutureRequestsAndPriorApprovalDecisionsIntact() throws Exception {
        long future=create("staff"),approved=create("staff"),rejected=create("staff"),deleted=create("staff");
        decide(approved,"approved","manual approval").andExpect(status().isOk());
        decide(rejected,"rejected","manual rejection").andExpect(status().isOk());
        mvc.perform(delete("/api/v1/tasks/"+deleted).header("Authorization",token("staff"))).andExpect(status().isNoContent());
        db.update("update dispatch_tasks set review_status='pending_change' where id=?",approved);
        past(approved);
        past(rejected);
        past(deleted);
        expiry.expirePendingCreationTasks();
        em.flush();

        assertThat(db.queryForObject("select approval_status from dispatch_tasks where id=?",String.class,future)).isEqualTo("pending");
        assertThat(db.queryForObject("select approval_status from dispatch_tasks where id=?",String.class,approved)).isEqualTo("approved");
        assertThat(db.queryForObject("select review_status from dispatch_tasks where id=?",String.class,approved)).isEqualTo("none");
        assertThat(db.queryForObject("select approval_note from dispatch_tasks where id=?",String.class,approved)).isEqualTo("manual approval");
        assertThat(db.queryForObject("select approval_note from dispatch_tasks where id=?",String.class,rejected)).isEqualTo("manual rejection");
        assertThat(db.queryForObject("select approval_status from dispatch_tasks where id=?",String.class,deleted)).isEqualTo("pending");
        assertThat(db.queryForObject("select count(*) from notifications where type='task_creation_expired' and task_id in (?,?,?,?)",
            Integer.class,future,approved,rejected,deleted)).isZero();
    }
}
