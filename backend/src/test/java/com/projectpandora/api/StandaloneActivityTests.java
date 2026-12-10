package com.projectpandora.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.security.JwtService;
import com.projectpandora.api.user.Role;
import com.projectpandora.api.user.UserEntity;
import com.projectpandora.api.user.UserRepository;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class StandaloneActivityTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    @Test
    void ownedAndParticipatedActivitiesSurviveReloadAndRespectOrganizationScope() throws Exception {
        var founder = user("activity-founder", Role.FOUNDER, null);
        var department = user("activity-department", Role.DEPT_HEAD, founder);
        var lead = user("activity-lead", Role.TEAM_LEAD, department);
        var creator = user("activity-creator", Role.STAFF, lead);
        var attendee = user("activity-attendee", Role.STAFF, lead);
        var uninvolved = user("activity-uninvolved", Role.STAFF, lead);

        var created = read(create(creator, "activity", "scheduled", List.of(attendee.getId())).andExpect(status().isCreated()));
        long id = created.path("id").asLong();
        long ownService = read(create(creator, "service", "service", List.of()).andExpect(status().isCreated())).path("id").asLong();
        em.flush();
        em.clear();

        assertThat(ids(list(attendee, false))).contains(id);
        var activity = list(attendee, true).get(0);
        assertThat(activity.path("id").asLong()).isEqualTo(id);
        assertThat(activity.path("ownerId").asLong()).isEqualTo(creator.getId());
        assertThat(activity.path("ownerName").asText()).isEqualTo("activity-creator");
        assertThat(activity.path("participantIds").get(0).asLong()).isEqualTo(attendee.getId());
        assertThat(activity.path("participants").get(0).path("name").asText()).isEqualTo("activity-attendee");
        assertThat(activity.path("title").asText()).isEqualTo("Standalone workshop");
        assertThat(activity.path("activityDate").asText()).isEqualTo("2026-12-10");
        assertThat(activity.path("detail").asText()).isEqualTo("Visit preparation");
        assertThat(ids(list(creator, true))).contains(id).doesNotContain(ownService);
        assertThat(ids(list(lead, false))).contains(id);
        assertThat(ids(list(lead, true))).doesNotContain(id);
        assertThat(ids(list(uninvolved, false))).doesNotContain(id);
    }

    @Test
    void participantIdsMustBeActiveAndInDirectoryScope() throws Exception {
        var founder = user("candidate-founder", Role.FOUNDER, null);
        var first = user("candidate-department-a", Role.DEPT_HEAD, founder);
        var second = user("candidate-department-b", Role.DEPT_HEAD, founder);
        var creator = user("candidate-creator", Role.STAFF, first);
        var peer = user("candidate-peer", Role.STAFF, first);
        var outsider = user("candidate-outsider", Role.STAFF, second);
        var disabled = user("candidate-disabled", Role.STAFF, first);
        disabled.setDisabled(true);
        users.saveAndFlush(disabled);
        var admin = user("candidate-admin", Role.ADMIN, null);

        for (long invalid : List.of(outsider.getId(), disabled.getId(), admin.getId(), Long.MAX_VALUE)) {
            create(creator, "activity", "forbidden-" + invalid, List.of(invalid)).andExpect(status().isBadRequest());
        }
        create(creator, "service", "not-activity", List.of(peer.getId())).andExpect(status().isBadRequest());
        var accepted = read(create(creator, "activity", "retry", List.of(first.getId(), peer.getId())).andExpect(status().isCreated()));
        var same = read(create(creator, "activity", "retry", List.of(peer.getId(), first.getId())).andExpect(status().isOk()));
        assertThat(same.path("id").asLong()).isEqualTo(accepted.path("id").asLong());
        create(creator, "activity", "retry", List.of(peer.getId())).andExpect(status().isConflict());
    }

    private UserEntity user(String username, Role role, UserEntity manager) {
        var user = new UserEntity();
        user.setUsername(username);
        user.setDisplayName(username);
        user.setRole(role);
        user.setPasswordHash("not-a-login-password");
        user.setManagerId(manager == null ? null : manager.getId());
        return users.saveAndFlush(user);
    }

    private String token(UserEntity user) {
        return "Bearer " + jwt.createToken(user.getId(), user.getUsername(), user.getRole());
    }

    private ResultActions create(UserEntity actor, String kind, String request, List<Long> participants) throws Exception {
        var body = Map.of("kind", kind, "requestId", request, "title", "Standalone workshop",
            "activityDate", "2026-12-10", "detail", "Visit preparation", "participantIds", participants);
        return mvc.perform(post("/api/v1/business").header("Authorization", token(actor)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
    }

    private JsonNode list(UserEntity actor, boolean mine) throws Exception {
        return read(mvc.perform(get("/api/v1/business").param("mine", Boolean.toString(mine))
            .header("Authorization", token(actor))).andExpect(status().isOk()));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static List<Long> ids(JsonNode records) {
        var ids = new ArrayList<Long>();
        records.forEach(record -> ids.add(record.path("id").asLong()));
        return ids;
    }
}
