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
    "pandora.mall.demo=true", "pandora.crm.contract-reminders-cron=-"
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
            VALUES ('COMPANY','潮生青年空间','已有对接人','','潮生青年空间','',?,CURRENT_TIMESTAMP)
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
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name == '林初夏')]").isNotEmpty());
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
        assertThat(seed.load(accounts,true,true)).contains("新增会员");
        assertThat(seed.load(accounts,true,true)).contains("新增 0 条");
        assertThat(count("crm_orders")).isEqualTo(33);
        assertThat(count("crm_card_uses")).isEqualTo(18);
        assertThat(count("mall_orders")).isEqualTo(8);
        for (var field : java.util.List.of("crm_customers.name", "crm_services.description", "dispatch_tasks.title",
                "crm_service_events.detail", "business_records.title", "notifications.body", "crm_card_uses.reverse_reason",
                "crm_cash.note", "crm_contracts.title", "mall_ledger.title")) {
            var parts = field.split("[.]");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM " + parts[0] + " WHERE " + parts[1] + " LIKE '%演示%'", Long.class))
                .as(field).isZero();
        }
        var founder=user("founder");
        mvc.perform(get("/api/v1/crm/customers/needing-finance-handler").header("Authorization",token(founder)))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isNotEmpty());
        mvc.perform(get("/api/v1/crm/services").header("Authorization",token(founder)))
            .andExpect(jsonPath("$[?(@.handoverRequired == true)]").isNotEmpty());
        var summary="/api/v1/crm/dashboard";
        mvc.perform(get(summary).header("Authorization",token(founder)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.pendingServiceIds").isNotEmpty());
        var dashboard=mvc.perform(get(summary).header("Authorization",token(ops))).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(dashboard).doesNotContain("pandora-phase2-demo", "二期演示").contains("悦享会员","尊享会员","演出年卡","有效","已过期","已用尽","已退款");
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var json=mapper.readTree(dashboard);
        var pending=mapper.convertValue(json.path("pendingServiceIds"),Long[].class);
        var sid=java.util.stream.StreamSupport.stream(json.path("services").spliterator(),false)
            .filter(r->r.at("/owner/id").asLong()==ops.getId() && r.path("status").asText().equals("PENDING"))
            .map(r->r.path("id").asLong()).filter(id->java.util.Arrays.asList(pending).contains(id)).findFirst().orElseThrow();
        for(int repeat=0;repeat<2;repeat++) mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/crm/services/"+sid+"/confirm")
            .header("Authorization",token(ops))).andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT status FROM crm_services WHERE id=?",String.class,sid)).isEqualTo("PENDING");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM crm_service_confirmations WHERE service_id=?",Long.class,sid)).isEqualTo(1);
        mvc.perform(get(summary).header("Authorization",token(user("admin")))).andExpect(status().isForbidden());
        var base="/api/v1/crm/customers/"+db.queryForObject("SELECT MIN(id) FROM crm_customers",Long.class);
        var invalid=Map.of("visible",true,"fullContact",true,"fields",java.util.List.of("phone"),"startsAt","bad","endsAt","bad");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(base+"/access/"+ops.getId())
            .header("Authorization",token(founder)).contentType("application/json").content(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(invalid)))
            .andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization",token(ops))).andExpect(status().isNotFound());
    }

    private long countDemoTasks(String predicate) {
        return db.queryForObject("SELECT COUNT(*) FROM dispatch_tasks WHERE id IN (SELECT task_id FROM crm_service_tasks) AND "+predicate, Long.class);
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
