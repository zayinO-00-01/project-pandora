package com.projectpandora.api.crm;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.security.JwtService;
import com.projectpandora.api.user.UserEntity;
import com.projectpandora.api.user.UserRepository;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:pandora_crm_seed;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "pandora.crm.contract-reminders-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CrmDemoSeedTests {
    @Autowired CrmDemoSeed seed;
    @Autowired JdbcTemplate db;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;

    @Test void fillsTheExistingWorkspaceAtomicallyAndDoesNotDuplicateRows() throws Exception {
        var accounts = CrmDemoSeed.Accounts.parse("admin,staff,team_lead,leader");
        var ops = user(accounts.operations());
        var finance = user(accounts.finance());
        var hr = user(accounts.hr());
        db.update("INSERT INTO crm_permissions(user_id,permission_code) VALUES (?,?)", ops.getId(), CrmAccess.REVENUE);
        db.update("INSERT INTO crm_staff_profiles(user_id,department,job_title,responsibilities) VALUES (?,'',?,?)",
            ops.getId(), "现有岗位", "现有职责");
        db.update("""
            INSERT INTO crm_customers(kind,name,contact_name,phone,name_key,phone_key,created_by,created_at)
            VALUES ('COMPANY','【二期演示】潮生青年空间','已有对接人','','【二期演示】潮生青年空间','',?,CURRENT_TIMESTAMP)
            """, ops.getId());
        assertThatThrownBy(() -> seed.load(accounts)).isInstanceOf(ApiException.class);
        assertThat(count("crm_orders")).isZero();
        assertThat(count("crm_permissions")).isEqualTo(1);
        assertThat(count("crm_customers")).isEqualTo(1);
        db.update("UPDATE crm_customers SET name='日常客户',name_key='日常客户'");

        assertThat(seed.load(accounts)).contains("18 个客户");
        var tables = Map.of("crm_customers", 19L, "crm_orders", 24L, "crm_services", 36L, "crm_card_uses", 6L,
            "crm_cash", 33L, "crm_contracts", 3L, "crm_staff_profiles", 3L, "business_records", 9L);
        assertThat(tables.keySet().stream().collect(Collectors.toMap(table -> table, this::count))).isEqualTo(tables);
        assertThat(db.queryForObject("SELECT job_title FROM crm_staff_profiles WHERE user_id=?", String.class, ops.getId()))
            .isEqualTo("现有岗位");
        assertThat(db.queryForList("SELECT permission_code FROM crm_permissions WHERE user_id=?", String.class, ops.getId()))
            .contains(CrmAccess.REVENUE, CrmAccess.IMPORT);

        mvc.perform(get("/api/v1/crm/customers").header("Authorization", token(ops)))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name == '【二期演示】林初夏')]").isNotEmpty());
        long transferred = db.queryForObject("SELECT reference_id FROM notifications WHERE user_id=? AND type='crm-service-transfer'",
            Long.class, finance.getId());
        mvc.perform(get("/api/v1/crm/services/{id}", transferred).header("Authorization", token(finance)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.service.status").value("PENDING"));
        mvc.perform(get("/api/v1/crm/admin/revenue").header("Authorization", token(finance)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.receipts").value(org.hamcrest.Matchers.greaterThan(0)));
        var contract = db.queryForObject("SELECT MIN(id) FROM crm_contracts", Long.class);
        mvc.perform(get("/api/v1/crm/admin/contracts/{id}/pdf", contract).header("Authorization", token(hr)))
            .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        mvc.perform(get("/api/v1/crm/admin/contracts/{id}/pdf", contract).header("Authorization", token(ops)))
            .andExpect(status().isForbidden());

        assertThat(seed.load(accounts)).contains("新增 0 条");
        assertThat(tables.keySet().stream().collect(Collectors.toMap(table -> table, this::count))).isEqualTo(tables);
        assertThat(count("notifications")).isEqualTo(1);
        long links = count("crm_service_tasks");
        long tasks = count("dispatch_tasks");
        assertThat(seed.load(accounts, true)).contains("60 条接待活动、120 条关联任务");
        assertThat(count("crm_services")).isEqualTo(96);
        assertThat(count("dispatch_tasks")).isEqualTo(tasks + 120);
        assertThat(count("crm_service_tasks")).isEqualTo(links + 120);
        assertThat(db.queryForList("SELECT COUNT(*) FROM crm_services WHERE id IN (SELECT service_id FROM crm_service_tasks GROUP BY service_id HAVING COUNT(*)=2) GROUP BY kind",Long.class))
            .containsExactlyInAnyOrder(12L,12L,12L,12L,12L);
        assertThat(countDemoTasks("status='done'")).isEqualTo(15);
        assertThat(countDemoTasks("review_status='pending_done'")).isEqualTo(5);
        assertThat(countDemoTasks("review_status='rejected'")).isEqualTo(5);
        assertThat(seed.load(accounts,true)).contains("新增 0 条");
        assertThat(count("dispatch_tasks")).isEqualTo(tasks+120);
        assertThat(count("crm_services")).isEqualTo(96);
    }

    private long countDemoTasks(String predicate) {
        return db.queryForObject("SELECT COUNT(*) FROM dispatch_tasks WHERE title LIKE '【二期演示】%' AND "+predicate, Long.class);
    }

    private long count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }
    private UserEntity user(String username) {
        return users.findByUsername(username).orElseThrow();
    }
    private String token(UserEntity user) {
        return "Bearer " + jwt.createToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion());
    }
}
