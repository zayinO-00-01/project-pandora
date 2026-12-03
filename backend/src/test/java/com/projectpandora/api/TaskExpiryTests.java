package com.projectpandora.api;

import com.fasterxml.jackson.databind.*;
import com.projectpandora.api.task.TaskExpiryService;
import com.projectpandora.api.user.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class TaskExpiryTests {
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired TaskExpiryService expiry;
    @Autowired jakarta.persistence.EntityManager em;
    long create(String actor) throws Exception {
        var payload=json.createObjectNode().put("title","超时审批测试").put("assigneeId",users.findByUsername("staff").orElseThrow().getId())
            .put("startAt","2090-01-01T09:00:00Z").put("dueAt","2090-01-02T18:00:00Z");
        return json.readTree(mvc.perform(post("/api/v1/tasks").header("Authorization",TaskPolicyTestSupport.token(mvc,json,actor))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    void past(long id) {db.update("update dispatch_tasks set due_at=? where id=?",Timestamp.from(Instant.now().minusSeconds(30)),id);em.clear();}
    @Test void expiredPendingTaskIsPhysicallyDeletedWithAssociationsAndNotifiedOnce() throws Exception {
        long id=create("staff");
        db.update("insert into content_label_sets(kind,content_id,label_ids) values('task',?,'[]')",id);
        past(id);expiry.expirePendingCreationTasks();expiry.expirePendingCreationTasks();
        assertThat(db.queryForObject("select count(*) from dispatch_tasks where id=?",Integer.class,id)).isZero();
        for(String table:java.util.List.of("task_assignees","task_events","task_notes","task_keywords","task_reviews"))
            assertThat(db.queryForObject("select count(*) from "+table+" where task_id=?",Integer.class,id)).isZero();
        assertThat(db.queryForObject("select count(*) from content_label_sets where kind='task' and content_id=?",Integer.class,id)).isZero();
        assertThat(db.queryForObject("select count(*) from notifications where task_id=?",Integer.class,id)).isZero();
        assertThat(db.queryForObject("select count(*) from notifications where type='task_creation_expired' and task_id is null",Integer.class)).isEqualTo(1);
        mvc.perform(put("/api/v1/tasks/"+id+"/approval").header("Authorization",TaskPolicyTestSupport.token(mvc,json,"team_lead"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"approved\"}")).andExpect(status().isNotFound());
    }
    @Test void futurePendingAndEffectiveTasksAreNeverDeleted() throws Exception {
        long future=create("staff"),effective=create("founder"),rejected=create("staff");
        db.update("update dispatch_tasks set approval_status='rejected' where id=?",rejected);
        past(effective);past(rejected);expiry.expirePendingCreationTasks();
        for(long id:new long[]{future,effective,rejected})assertThat(db.queryForObject("select count(*) from dispatch_tasks where id=?",Integer.class,id)).isEqualTo(1);
    }
}
