package com.projectpandora.api;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.security.JwtService;
import com.projectpandora.api.user.Role;
import com.projectpandora.api.user.UserEntity;
import com.projectpandora.api.user.UserRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:pandora_crm;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "pandora.crm.contract-reminders-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CrmStaffProfileTests {
    private static final String STAFF = "/api/v1/crm/admin/staff";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test void staffProfileUsesCurrentOrganizationDepartmentAndPreservesResponsibilities() throws Exception {
        var admin = user("profile-admin", Role.ADMIN, null);
        var department = user("profile-department", Role.DEPT_HEAD, null);
        department.setDepartmentName("展演部");
        users.saveAndFlush(department);
        var lead = user("profile-team", Role.TEAM_LEAD, department);
        var staff = user("profile-staff", Role.STAFF, lead);
        var hr = user("profile-hr", Role.STAFF, null);
        var row = "$[?(@.id == " + staff.getId() + ")]";

        mvc.perform(put("/api/v1/crm/admin/permissions/{id}", hr.getId())
            .header("Authorization", token(admin)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"permissions\":[\"CONTRACTS\"]}"))
            .andExpect(status().isOk());

        saveProfile(hr, staff, Map.of(
            "department", "旧档案部门", "jobTitle", "活动专员", "responsibilities", "安排演出及协调接待"));
        jdbc.update("UPDATE crm_staff_profiles SET department=? WHERE user_id=?", "旧档案部门", staff.getId());
        mvc.perform(get(STAFF).header("Authorization", token(hr)))
            .andExpect(status().isOk())
            .andExpect(jsonPath(row + ".department", contains("展演部")))
            .andExpect(jsonPath(row + ".role", contains("STAFF")))
            .andExpect(jsonPath(row + ".jobTitle", contains("活动专员")))
            .andExpect(jsonPath(row + ".responsibilities", contains("安排演出及协调接待")));

        department.setDepartmentName("活动运营部");
        users.saveAndFlush(department);
        saveProfile(hr, staff, Map.of("jobTitle", "活动主管"));
        mvc.perform(get(STAFF).header("Authorization", token(hr)))
            .andExpect(status().isOk())
            .andExpect(jsonPath(row + ".department", contains("活动运营部")))
            .andExpect(jsonPath(row + ".jobTitle", contains("活动主管")))
            .andExpect(jsonPath(row + ".responsibilities", contains("安排演出及协调接待")));
    }

    @Test void selfProfileShowsTheEmployeesOwnEmploymentDetails() throws Exception {
        var department = user("archive-department", Role.DEPT_HEAD, null);
        department.setDepartmentName("企业服务部");
        users.saveAndFlush(department);
        var lead = user("archive-lead", Role.TEAM_LEAD, department);
        var employee = user("archive-employee", Role.STAFF, lead);
        var colleague = user("archive-colleague", Role.STAFF, lead);
        jdbc.update("INSERT INTO crm_staff_profiles (user_id,department,job_title,responsibilities) VALUES (?,?,?,?)",
            employee.getId(), "旧部门", "客户专员", "接待来访客户");

        mvc.perform(get("/api/v1/users/me").header("Authorization", token(employee)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.departmentName").value("企业服务部"))
            .andExpect(jsonPath("$.jobTitle").value("客户专员"))
            .andExpect(jsonPath("$.responsibilities").value("接待来访客户"));
        mvc.perform(get("/api/v1/users/me").header("Authorization", token(colleague)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.departmentName").value("企业服务部"))
            .andExpect(jsonPath("$.jobTitle").doesNotExist())
            .andExpect(jsonPath("$.responsibilities").doesNotExist());
    }

    private void saveProfile(UserEntity hr, UserEntity staff, Map<String, String> profile) throws Exception {
        mvc.perform(put(STAFF + "/{id}", staff.getId()).header("Authorization", token(hr))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(profile)))
            .andExpect(status().isNoContent());
    }

    private UserEntity user(String name, Role role, UserEntity manager) {
        var user = new UserEntity();
        user.setUsername(name);
        user.setDisplayName(name);
        user.setPasswordHash("test");
        user.setRole(role);
        user.setManagerId(manager == null ? null : manager.getId());
        return users.saveAndFlush(user);
    }

    private String token(UserEntity user) {
        return "Bearer " + jwt.createToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion());
    }
}
