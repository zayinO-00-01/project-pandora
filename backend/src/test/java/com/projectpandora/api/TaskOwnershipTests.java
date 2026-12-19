package com.projectpandora.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class TaskOwnershipTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test void accountTokensAndTaskIdentitiesRemainStableAcrossViewsAndRelogin() throws Exception {
        db.update("""
            insert into users(username,password_hash,role,display_name,manager_id)
            select 'task_ownership_peer',password_hash,role,display_name,manager_id from users where username='staff'
            """);
        var founder = login("founder");
        var primary = login("staff");
        var secondary = login("team_lead");
        var peer = login("task_ownership_peer");
        assertThat(primary.role()).isEqualTo(peer.role());
        assertThat(primary.id()).isNotEqualTo(peer.id());
        assertThat(primary.token()).isNotEqualTo(peer.token());
        assertThat(read(mvc.perform(get("/api/v1/users/me").header("Authorization",primary.token()))).path("id").asLong()).isEqualTo(primary.id());
        assertThat(read(mvc.perform(get("/api/v1/users/me").header("Authorization",peer.token()))).path("id").asLong()).isEqualTo(peer.id());

        var day = LocalDate.of(2036, 5, 14);
        var shared = create(founder, List.of(primary.id(), secondary.id()), peer.id(), day);
        var sameTitle = create(founder, List.of(peer.id()), primary.id(), day);
        long sharedId = shared.path("id").asLong(), peerId = sameTitle.path("id").asLong();
        assertThat(shared.path("title")).isEqualTo(sameTitle.path("title"));
        assertThat(sharedId).isNotEqualTo(peerId);
        assertThat(shared.path("createdBy").asLong()).isEqualTo(founder.id());
        assertThat(shared.path("assigneeId").asLong()).isEqualTo(primary.id());
        assertThat(shared.path("assigneeIds")).extracting(JsonNode::asLong).containsExactly(primary.id(), secondary.id());
        assertThat(shared.path("creatorName").asText()).isNotBlank();
        assertThat(shared.path("assigneeName").asText()).contains(primary.name(), secondary.name());

        assertThat(ids(list(founder))).contains(sharedId, peerId);
        assertThat(ids(list(primary))).contains(sharedId).doesNotContain(peerId);
        assertThat(ids(list(secondary))).contains(sharedId).doesNotContain(peerId);
        assertThat(ids(list(peer))).contains(peerId).doesNotContain(sharedId);
        assertThat(ids(read(mvc.perform(get("/api/v1/tasks").param("userId",String.valueOf(primary.id()))
            .header("Authorization",founder.token()))))).contains(sharedId).doesNotContain(peerId);

        for (var account : List.of(founder, primary, secondary)) {
            checkViews(account,shared,sharedId,day);
        }
        checkViews(login("staff"),shared,sharedId,day);
        mvc.perform(get("/api/v1/tasks/"+sharedId).header("Authorization",primary.token())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/tasks/"+sharedId).header("Authorization",peer.token())).andExpect(status().isForbidden());
    }
    private void checkViews(Login account, JsonNode shared, long sharedId, LocalDate day) throws Exception {
            var detail = read(mvc.perform(get("/api/v1/tasks/"+sharedId).header("Authorization",account.token())));
            assertSameOwnership(shared, detail);
            var agenda = read(mvc.perform(get("/api/v1/tasks/calendar/day").param("date",day.toString())
                .header("Authorization",account.token())));
            var calendarTask = StreamSupport.stream(agenda.path("items").spliterator(),false)
                .map(item -> item.path("task")).filter(task -> task.path("id").asLong() == sharedId).findFirst().orElseThrow();
            assertSameOwnership(shared, calendarTask);
    }

    private record Login(long id,String role,String name,String token) {}

    private Login login(String username) throws Exception {
        var result = read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("username",username,"password","demo1234")))));
        var id = result.path("userId").asLong();
        assertThat(id).isEqualTo(db.queryForObject("select id from users where username=?",Long.class,username));
        return new Login(id,result.path("role").asText(),result.path("displayName").asText(),"Bearer "+result.path("token").asText());
    }

    private JsonNode create(Login creator,List<Long> assignees,long forgedCreator,LocalDate date) throws Exception {
        var start = date.atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant();
        var payload = Map.of("title","同名任务","assigneeId",assignees.get(0),"assigneeIds",assignees,"createdBy",forgedCreator,
            "startAt",start.toString(),"dueAt",start.plusSeconds(3600).toString());
        return json.readTree(mvc.perform(post("/api/v1/tasks").header("Authorization",creator.token())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode list(Login login) throws Exception {
        return read(mvc.perform(get("/api/v1/tasks").header("Authorization",login.token())));
    }

    private List<Long> ids(JsonNode tasks) {
        return StreamSupport.stream(tasks.spliterator(),false).map(task -> task.path("id").asLong()).toList();
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void assertSameOwnership(JsonNode expected, JsonNode actual) {
        for (var key : List.of("id","createdBy","assigneeId","assigneeIds","creatorName","assigneeName"))
            assertThat(actual.get(key)).as(key).isEqualTo(expected.get(key));
    }
}
