package com.projectpandora.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.security.JwtService;
import com.projectpandora.api.user.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:customer_profiles;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CrmCustomerProfileTests {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;

    private UserEntity user(String name, Role role) {
        var user = new UserEntity();
        user.setUsername(name);
        user.setDisplayName(name);
        user.setPasswordHash("not-a-login-account");
        user.setRole(role);
        return users.saveAndFlush(user);
    }

    private JsonNode call(UserEntity user, String method, String path, Object body, int expected) throws Exception {
        var request = request(HttpMethod.valueOf(method), "/api/v1/crm" + path).header("Authorization", "Bearer " +
            jwt.createToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion()));
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return json.readTree(mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
            .getContentAsString(StandardCharsets.UTF_8));
    }

    @Test void profilesPersistAndTimedPermissionsApplyOnlyToSelectedFieldsAndCustomer() throws Exception {
        var founder = user("profile-founder", Role.FOUNDER);
        var staff = user("profile-staff", Role.STAFF);
        var base = Map.of("kind", "COMPANY", "name", "接待测试企业", "contactName", "李女士", "phone", "18000000120");
        var fields = Map.of("companyName", "客户单位", "gender", "女", "jobTitle", "项目经理", "idNumber", "11010519491231002X",
            "email", "test@example.com", "cooperation", "POTENTIAL");
        var input = new HashMap<String, String>(base);
        input.putAll(fields);
        assertThat(call(founder, "GET", "/capabilities", null, 200).path("customerProfileVersion").asInt()).isEqualTo(2);
        long id = call(founder, "POST", "/customers", input, 201).path("id").asLong();
        String path = "/customers/" + id;
        call(founder, "PUT", path, base, 200); // Older clients omit the new fields.
        var founderView = call(founder, "GET", path, null, 200).path("customer");
        fields.forEach((field, value) -> assertThat(founderView.path(field).asText()).isEqualTo(value));
        var viewer = path + "/viewers/" + staff.getId();
        call(founder, "PUT", viewer, null, 204);
        assertThat(call(staff, "GET", path, null, 200).path("customer").path("gender").asText()).isEqualTo("女");
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        var grant = new HashMap<String, Object>(Map.of("userId", staff.getId(), "fields", List.of("email", "name"),
            "startsAt", now.plusDays(1), "endsAt", now.plusDays(2)));
        call(staff, "PUT", path + "/grants", grant, 403);
        assertThat(call(founder, "PUT", path + "/grants", grant, 200).path("saved").asBoolean()).isTrue();
        assertThat(call(staff, "GET", path, null, 200).path("customer").path("email").asText("")).isEmpty();
        grant.put("startsAt", now.minusHours(1));
        grant.put("endsAt", now.minusMinutes(5));
        call(founder, "PUT", path + "/grants", grant, 200);
        assertThat(call(staff, "GET", path, null, 200).path("customer").path("email").asText("")).isEmpty();
        grant.put("endsAt", now.plusHours(1));
        call(founder, "PUT", path + "/grants", grant, 200);
        var partial = call(staff, "GET", path, null, 200).path("customer");
        assertThat(partial.path("email").asText()).isEqualTo("test@example.com");
        assertThat(partial.path("contactName").asText()).isEqualTo("李女士");
        assertThat(partial.path("phone").asText()).isEqualTo("****0120");
        assertThat(partial.path("idNumber").asText("")).isEmpty();
        assertThat(partial.path("grantEndsAt").asText()).isNotBlank();
        assertThat(partial.path("grantRemainingMillis").asLong()).isBetween(3_500_000L, 3_600_000L);
        long otherId = call(founder, "POST", "/customers", Map.of("kind", "PERSON", "name", "另一个客户", "email", "other@example.com"), 201)
            .path("id").asLong();
        call(founder, "PUT", "/customers/" + otherId + "/viewers/" + staff.getId(), null, 204);
        assertThat(call(staff, "GET", "/customers/" + otherId, null, 200).path("customer").path("email").asText("")).isEmpty();
        call(founder, "DELETE", path + "/grants/" + staff.getId(), null, 204);
        assertThat(call(staff, "GET", path, null, 200).path("customer").path("email").asText("")).isEmpty();
        call(founder, "PUT", path + "/grants", grant, 200);
        call(founder, "DELETE", viewer, null, 204);
        call(founder, "PUT", viewer, null, 204);
        assertThat(call(staff, "GET", path, null, 200).path("customer").path("email").asText("")).isEmpty();
    }

    @Test void mobileAccessGrantsOnlyChosenPersonalFieldsAndRevokesThem() throws Exception {
        var founder = user("mobile-founder", Role.FOUNDER);
        var staff = user("mobile-staff", Role.STAFF);
        var input = Map.of("kind", "PERSON", "name", "余秋", "phone", "18000000126", "email", "contact@example.com", "jobTitle", "经理");
        var path = "/customers/" + call(founder, "POST", "/customers", input, 201).path("id").asLong();
        var access = path + "/access/" + staff.getId();
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0).withSecond(0);
        var grant = new HashMap<String, Object>(Map.of("visible", true, "fullContact", false, "fields", List.of("phone", "jobTitle"),
            "startsAt", now.minusHours(1).toString(), "endsAt", now.plusHours(1).toString()));
        call(founder, "PUT", access, grant, 200);
        assertThat(call(founder, "GET", path + "/grants", null, 200).at("/0/userId").asLong()).isEqualTo(staff.getId());
        var visible = call(staff, "GET", path, null, 200).path("customer");
        assertThat(visible.path("phone").asText()).isEqualTo(input.get("phone"));
        assertThat(visible.path("jobTitle").asText()).isEqualTo(input.get("jobTitle"));
        assertThat(visible.path("email").asText()).isEmpty();
        grant.put("fields", List.of());
        call(founder, "PUT", access, grant, 200);
        assertThat(call(staff, "GET", path, null, 200).at("/customer/phone").asText()).isEqualTo("****0126");
        grant.put("fullContact", true);
        call(founder, "PUT", access, grant, 200);
        assertThat(call(staff, "GET", path, null, 200).at("/customer/phone").asText()).isEqualTo(input.get("phone"));
        grant.put("visible", false);
        call(founder, "PUT", access, grant, 200);
        call(staff, "GET", path, null, 404);
    }
}
