package com.projectpandora.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.security.JwtService;
import com.projectpandora.api.user.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:pandora_crm;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "pandora.crm.contract-reminders-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CrmAcceptanceTests {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String HEADER = "source,memberNumber,orderNumber,product,status,amount,refundAmount,paidOn,refundedOn,name,phone,ownerId\n";
    private static final String MALL_HEADER = HEADER.stripTrailing() + ",orderAmount,productDescription,orderedAt,membershipExpiresOn\n";
    @org.springframework.boot.test.mock.mockito.MockBean com.projectpandora.api.crm.ContractSms sms;
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;

    private UserEntity user(String name, Role role, UserEntity manager) {
        var u = new UserEntity();
        u.setUsername("phase2-" + name);
        u.setDisplayName(name);
        u.setPasswordHash("test");
        u.setRole(role);
        u.setManagerId(manager == null ? null : manager.getId());
        return users.saveAndFlush(u);
    }
    private String token(UserEntity user) {
        return "Bearer " + jwt.createToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion());
    }
    private JsonNode call(UserEntity user, String method, String path, Object body, int code) throws Exception {
        var req = request(HttpMethod.valueOf(method), "/api/v1" + path).header("Authorization", token(user));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        var response = mvc.perform(req).andExpect(status().is(code)).andReturn().getResponse();
        return json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }
    private JsonNode crm(UserEntity user, String method, String path, Object body, int code) throws Exception {
        return call(user, method, "/crm" + path, body, code);
    }
    @Test void mallExportBooksOnlyActualPaymentAndKeepsOrderIdentity() throws Exception {
        var admin = user("mall-admin", Role.ADMIN, null);
        var founder = user("mall-founder", Role.FOUNDER, null);
        var operator = user("mall-operator", Role.STAFF, null);
        grants(admin, operator, "SHOP_IMPORT", "FINANCE");
        var day = LocalDate.now(ZONE);
        String tail = ",Excel试读客户,2025550171," + operator.getId() + ",1000,演出商品," + day + "T08:00:00,";
        String prefix = "mall-export,o-000001,000001,GENERAL,";
        String unpaid = prefix + "UNPAID,0,,," + tail;
        assertThat(upload(operator, unpaid, true).path("committed").asBoolean()).isTrue();
        assertThat(upload(operator, unpaid, true).path("alreadyImported").asBoolean()).isTrue();
        long customer = importedCustomer(founder, "Excel试读客户", operator);
        assertThat(crm(operator, "GET", "/customers/" + customer + "/orders", null, 200).get(0).path("status").asText()).isEqualTo("UNPAID");
        String paid = prefix + "PAID,800,," + day + "," + tail;
        assertThat(upload(operator, paid, false).path("rows").get(0).path("result").asText()).isEqualTo("UPDATED");
        assertThat(upload(operator, paid, true).path("committed").asBoolean()).isTrue();
        assertThat(upload(operator, paid, true).path("alreadyImported").asBoolean()).isTrue();
        String refunded = prefix + "PARTIAL_REFUND,800,50," + day + "," + day + tail;
        assertThat(upload(operator, refunded, true).path("committed").asBoolean()).isTrue();
        var cash = crm(operator, "GET", "/admin/shop-cash?month=" + YearMonth.from(day), null, 200);
        var amounts = new HashMap<String, Long>();
        cash.forEach(line -> {
            if (line.path("orderNumber").asText().equals("000001"))
                assertThat(amounts.put(line.path("direction").asText(), line.path("amountCents").asLong())).isNull();
        });
        assertThat(amounts).containsExactlyInAnyOrderEntriesOf(Map.of("RECEIPT", 80_000L, "REFUND", 5_000L));
    }
    @Test void importedRebateBelongsToPaidOrderAndSurvivesLegacyUpdates() throws Exception {
        var founder=user("rebate-founder",Role.FOUNDER,null);
        grants(user("rebate-admin",Role.ADMIN,null),founder,"SHOP_IMPORT");
        var day=LocalDate.now(ZONE);
        String row="mall-export,m-rebate,r001,GENERAL,PAID,100,,"+day+",,Rebate,18999994411,"+founder.getId()+",100,Product,"+day+"T09:00:00,";
        String header=MALL_HEADER.strip()+",cashbackAmount\n";
        var added=crm(founder,"POST","/admin/imports",Map.of("csv",header+row+",8.90","apply",true),200);
        assertThat(added.path("committed").asBoolean()).isTrue();
        long customer=importedCustomer(founder,"Rebate");
        assertThat(upload(founder,row,true).path("committed").asBoolean()).isTrue();
        var order=crm(founder,"GET","/customers/"+customer+"/orders",null,200).get(0);
        assertThat(order.path("cashbackCents").asLong()).isEqualTo(890);
        assertThat(order.path("paidCents").asLong()).isEqualTo(10000);
        String cashback="/orders/"+order.path("id").asLong()+"/cashback";
        crm(founder,"PUT",cashback,Map.of("cents",10001),400);
        assertThat(crm(founder,"PUT",cashback,Map.of("cents",1250),200).path("cashbackCents").asLong()).isEqualTo(1250);
        assertThat(crm(founder,"GET","/customers/"+customer+"/orders",null,200).get(0).path("cashbackCents").asLong()).isEqualTo(1250);
        assertThat(crm(founder,"POST","/admin/imports",Map.of("csv",header+row+",120","apply",true),200).path("committed").asBoolean()).isFalse();
    }
    @Test void completingSalonAndVisitUsesTheSharedMembershipQuotaOnce() throws Exception {
        var founder=user("shared-quota-founder",Role.FOUNDER,null);
        long customer=companyFor(founder,"SharedQuota","19900008001");
        String orders="/customers/"+customer+"/orders";
        assertThat(crm(founder,"GET",orders,null,200).get(0).path("remaining").asInt()).isEqualTo(6);
        long salon=complete(founder,customer,"SALON");
        complete(founder,customer,"VISIT");
        crm(founder,"PUT","/services/"+salon+"/status",Map.of("status","COMPLETED"),409);
        var membership=crm(founder,"GET",orders,null,200).get(0);
        assertThat(membership.path("remaining").asInt()).isEqualTo(4);
        assertThat(membership.path("uses").size()).isEqualTo(2);
    }

    @Test void serviceNotesRequireAnAuthorizedHostAndServerAuthorship() throws Exception {
        var founder=user("note-founder",Role.FOUNDER,null);
        var host=user("note-host",Role.STAFF,founder);
        long cid=companyFor(founder,"NoteCustomer","19999994422",host);
        long sid=crm(founder,"POST","/services",service(cid,"OTHER",host.getId()),201).at("/service/id").asLong();
        String path="/services/"+sid+"/notes";
        crm(host,"POST",path,Map.of("text","wrong","actorId",founder.getId()),400);
        var result=crm(host,"POST",path,Map.of("text","arrived"),200);
        assertThat(result.at("/history/0/actor").asText()).isEqualTo(host.getDisplayName());
        assertThat(result.at("/service/latestNote").asText()).isEqualTo("arrived");
        crm(founder,"DELETE","/customers/"+cid+"/viewers/"+host.getId(),null,204);
        crm(host,"POST",path,Map.of("text","removed"),404);
    }
    private void grants(UserEntity admin, UserEntity target, String... rights) throws Exception {
        crm(admin, "PUT", "/admin/permissions/" + target.getId(), Map.of("permissions", rights), 200);
    }
    private Map<String, Object> company(String name, String phone) {
        return Map.of("kind", "COMPANY", "name", name, "contactName", "李女士", "phone", phone);
    }
    private void allow(UserEntity founder, long customer, UserEntity... viewers) throws Exception {
        for (var viewer : viewers) crm(founder, "PUT", "/customers/" + customer + "/viewers/" + viewer.getId(), null, 204);
    }
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    private void giveMembership(long id,long owner,String plan) {
        jdbc.update("INSERT INTO crm_shop_members VALUES ('test-tier',?,?)",String.valueOf(id),id);
        jdbc.update("""
            INSERT INTO crm_orders(source_code,member_number,external_number,customer_id,owner_id,product,total_cents,paid_on,refunded_cents,membership_plan)
            VALUES ('test-tier',?,?,?,?,'MEMBERSHIP',100,?,0,?)
            """,String.valueOf(id),String.valueOf(id),id,owner,LocalDate.now(ZONE).minusDays(3),plan);
    }
    @Test void checkLevelAndSeparateEmployeesFromHosts() throws Exception {
        var founder=user("tier-founder",Role.FOUNDER,null);
        var guest=user("tier-guest",Role.STAFF,founder);
        long id=crm(founder,"POST","/customers",company("普通客户","19900000411"),201).path("id").asLong();
        crm(founder,"POST","/services",service(id,"VISIT"),400);
        var input=new HashMap<>(service(id,"OTHER"));
        input.put("guestIds",List.of(guest.getId()));
        var record=crm(founder,"POST","/services",input,201).path("service");
        assertThat(record.path("guests").get(0).path("id").asLong()).isEqualTo(guest.getId());
        crm(guest,"GET","/services/"+record.path("id").asLong(),null,404);
        allow(founder,id,guest);
        grants(user("tier-admin",Role.ADMIN,null),founder,"SERVICE_CORRECT");
        String path="/services/"+record.path("id").asLong();
        var completed=crm(founder,"PUT",path+"/status",Map.of("status","COMPLETED"),200).path("service");
        crm(founder,"POST",path+"/corrections",Map.of("ownerId",guest.getId(),"actualAt",completed.path("actualAt").asText(),
            "description","ordinary event","reason","correct host"),400);
        giveMembership(id,founder.getId(),"JOY");
        input.put("kind","VISIT");
        crm(founder,"POST","/services",input,400);
        crm(founder,"POST","/services",service(id,"VISIT"),201);
        crm(founder,"POST","/services",service(id,"BANQUET"),400);
        crm(founder,"POST","/services",service(id,"SHOW"),400);
    }
    @Test void hierarchyAndOfflineAnnualCard() throws Exception {
        var founder=user("org-founder",Role.FOUNDER,null);
        long parent=companyFor(founder,"上级公司","18911112000");
        var child=new HashMap<>(company("下级公司","18911112001"));
        child.put("parentId",parent);
        child.put("annualPurchased",true);
        child.put("annualCardLevel",4);
        crm(founder,"POST","/customers",child,400);
        child.put("annualCardLevel",2);
        var saved=crm(founder,"POST","/customers",child,201);
        assertThat(saved.path("parentId").asLong()).isEqualTo(parent);
        assertThat(saved.path("annualPurchased").asBoolean()).isTrue();
        assertThat(saved.path("annualCardLevel").asInt()).isEqualTo(2);
        long childId=saved.path("id").asLong();
        String customerPath="/customers/"+childId;
        String check=customerPath+"/admission?kind=SHOW&day="+LocalDate.now(ZONE)+"&showLevel=3&cardType=THEATRE";
        assertThat(crm(founder,"GET",check,null,200).path("reason").asText()).contains("年卡等级不足");
        var show=new HashMap<>(service(childId,"SHOW"));
        show.put("showLevel",3);
        crm(founder,"POST","/services",show,400);
        child.put("annualCardLevel",3);
        assertThat(crm(founder,"PUT",customerPath,child,200).path("annualCardLevel").asInt()).isEqualTo(3);
        assertThat(crm(founder,"GET",customerPath,null,200).at("/customer/annualCardLevel").asInt()).isEqualTo(3);
        assertThat(crm(founder,"GET",check,null,200).path("reason").asText()).isEmpty();
        long showId=crm(founder,"POST","/services",show,201).at("/service/id").asLong();
        crm(founder,"POST","/services",service(childId,"VISIT"),400);
        child.put("annualCardLevel",1);
        crm(founder,"PUT",customerPath,child,200);
        crm(founder,"PUT","/services/"+showId+"/status",Map.of("status","COMPLETED"),400);
        var loop=new HashMap<>(company("上级公司","18911112000"));
        loop.put("parentId",saved.path("id").asLong());
        crm(founder,"PUT","/customers/"+parent,loop,400);
    }
    private long companyFor(UserEntity founder, String name, String phone, UserEntity... viewers) throws Exception {
        long id = crm(founder, "POST", "/customers", company(name, phone), 201).path("id").asLong();
        giveMembership(id,founder.getId(),"PREMIUM");
        allow(founder, id, viewers);
        return id;
    }
    private long importedCustomer(UserEntity founder, String name, UserEntity... viewers) throws Exception {
        long id = crm(founder, "GET", "/customers?q=" + name, null, 200).get(0).path("id").asLong();
        allow(founder, id, viewers);
        return id;
    }
    private Map<String, Object> service(long customer, String kind, Object... people) {
        return Map.of("customerId", customer, "kind", kind, "scheduledAt", LocalDateTime.now(ZONE).withNano(0).toString(),
            "description", "确认活动安排", "participantIds", people, "showLevel", 1);
    }
    private long complete(UserEntity owner, long customer, String kind) throws Exception {
        long service = crm(owner, "POST", "/services", service(customer, kind), 201).path("service").path("id").asLong();
        crm(owner, "PUT", "/services/" + service + "/status", Map.of("status", "COMPLETED"), 200);
        return service;
    }
    private JsonNode upload(UserEntity operator, String row, boolean apply) throws Exception {
        String header = row.startsWith("mall-export,") ? MALL_HEADER : HEADER;
        return crm(operator, "POST", "/admin/imports", Map.of("csv", header + row + "\n", "apply", apply), 200);
    }

    @Test void onlySubmittingOperatorCanConfirmAnImportBeforeCustomerGrant() throws Exception {
        var admin = user("receipt-admin", Role.ADMIN, null);
        var operator = user("receipt-operator", Role.STAFF, null);
        var other = user("receipt-other", Role.STAFF, null);
        var founder = user("receipt-founder", Role.FOUNDER, null);
        grants(admin, operator, "SHOP_IMPORT");
        grants(admin, other, "SHOP_IMPORT");
        String row = "receipt-shop,m1,o1,GENERAL,PAID,100,," + LocalDate.now(ZONE)
            + ",,商城回执测试客户,19900000051," + operator.getId();
        assertThat(upload(operator, row, false).path("alreadyImported").asBoolean()).isFalse();
        assertThat(upload(operator, row, true).path("committed").asBoolean()).isTrue();
        long customer = importedCustomer(founder, "商城回执测试客户");
        crm(operator, "GET", "/customers/" + customer, null, 404);
        var confirmation = upload(operator, row, false);
        assertThat(confirmation.path("alreadyImported").asBoolean()).isTrue();
        assertThat(confirmation.path("rows").get(0).path("result").asText()).isEqualTo("SKIPPED");
        assertThat(upload(operator, row, true).path("alreadyImported").asBoolean()).isTrue();
        assertThat(upload(operator, row.replace(",100,", ",101,"), true).path("ready").asBoolean()).isFalse();
        var otherResult = upload(other, row, true);
        assertThat(otherResult.path("alreadyImported").asBoolean()).isFalse();
        assertThat(otherResult.path("ready").asBoolean()).isFalse();
        assertThat(crm(operator, "GET", "/admin/imports", null, 200).size()).isEqualTo(1);
    }

    @Test void serviceScopeDuplicateReviewHandoverAndCompletedRecord() throws Exception {
        var founder = user("workspace-founder", Role.FOUNDER, null);
        var admin = user("workspace-admin", Role.ADMIN, null);
        var head = user("workspace-head", Role.DEPT_HEAD, founder);
        var otherHead = user("workspace-other-head", Role.DEPT_HEAD, founder);
        var owner = user("workspace-owner", Role.STAFF, head);
        var other = user("workspace-other", Role.STAFF, otherHead);
        var outsider = user("workspace-outsider", Role.STAFF, otherHead);
        var participant = user("workspace-participant", Role.STAFF, head);
        long customer = companyFor(founder, "青禾演示企业", "19900000021", owner);
        var input = service(customer, "VISIT", participant.getId());
        crm(owner, "POST", "/services", input, 400);
        allow(founder, customer, participant);
        long first = crm(owner, "POST", "/services", input, 201).path("service").path("id").asLong();
        crm(founder, "DELETE", "/customers/" + customer + "/viewers/" + participant.getId(), null, 204);
        crm(head, "GET", "/customers/" + customer, null, 404);
        crm(participant, "GET", "/services/" + first, null, 404);
        crm(owner, "PUT", "/customers/" + customer + "/viewers/" + other.getId(), null, 403);
        crm(admin, "PUT", "/customers/" + customer + "/viewers/" + other.getId(), null, 403);
        crm(owner, "POST", "/customers", company("青禾演示企业", "19900000021"), 403);
        crm(owner, "POST", "/services/" + first + "/transfer", Map.of("ownerId", other.getId(), "reason", "尚未授权"), 400);
        allow(founder, customer, head, participant, other);
        assertThat(crm(founder, "GET", "/customers/" + customer + "/viewers", null, 200).size()).isEqualTo(4);
        assertThat(crm(head, "GET", "/customers/" + customer, null, 200).path("customer").path("phone").asText()).isEqualTo("****0021");
        crm(outsider, "GET", "/customers/" + customer, null, 404);
        crm(admin, "GET", "/customers/" + customer, null, 403);
        crm(head, "PUT", "/services/" + first, input, 403);
        var entry=crm(participant, "POST", "/services/" + first + "/notes", Map.of("text", "已接待"), 200).path("history").get(0);
        assertThat(entry.path("actor").asText()).isEqualTo(participant.getDisplayName());
        assertThat(entry.path("recordedAt").asText()).isNotBlank();
        crm(head,"POST","/services/"+first+"/notes",Map.of("text","无权上传"),403);
        var linkedCustomer = crm(other, "GET", "/customers/" + customer, null, 200).path("customer");
        assertThat(linkedCustomer.path("canRegisterService").asBoolean()).isTrue();
        assertThat(linkedCustomer.path("phone").asText()).isEqualTo("****0021");
        crm(other, "PUT", "/customers/" + customer, company("青禾演示企业", "19900000021"), 403);
        long second = crm(other, "POST", "/services", service(customer, "SALON"), 201).path("service").path("id").asLong();
        assertThat(crm(other, "GET", "/customers/" + customer, null, 200).path("customer").path("phone").asText())
            .isEqualTo("****0021");
        assertThat(crm(head, "GET", "/customers/" + customer, null, 200).path("services").size()).isEqualTo(1);
        assertThat(crm(founder, "GET", "/customers/" + customer, null, 200).path("services").size()).isEqualTo(2);

        crm(owner, "POST", "/services/" + first + "/transfer", Map.of("ownerId", other.getId(), "reason", "改由活动组接待"), 200);
        crm(owner, "GET", "/services/" + first, null, 404);
        var transferred = crm(other, "GET", "/services/" + first, null, 200);
        assertThat(transferred.path("history").get(0).path("detail").asText()).contains("改由活动组接待");
        assertThat(transferred.path("service").path("participants").get(0).path("id").asLong()).isEqualTo(participant.getId());
        crm(other, "PUT", "/services/" + first + "/status", Map.of("status", "COMPLETED"), 200);
        crm(other, "PUT", "/services/" + first, input, 409);
        var finished = crm(other, "POST", "/services/" + first + "/notes", Map.of("text", "参访后安排沟通"), 200);
        assertThat(finished.path("history").get(0).path("detail").asText()).isEqualTo("参访后安排沟通");
        var correction = Map.of("actualAt", finished.path("service").path("actualAt").asText(),
            "description", "补正参访说明", "reason", "核对接待记录");
        crm(other, "POST", "/services/" + first + "/corrections", correction, 403);
        grants(admin, other, "SERVICE_CORRECT");
        crm(other, "POST", "/services/" + first + "/corrections", correction, 200);
        var corrected = crm(other, "GET", "/services/" + first, null, 200);
        assertThat(corrected.path("service").path("description").asText()).isEqualTo("补正参访说明");
        assertThat(corrected.path("history").get(0).path("detail").asText()).contains("确认活动安排", "核对接待记录");

        String otherContact = "/customers/" + customer + "/contact-viewers/" + other.getId();
        crm(other, "PUT", otherContact, null, 403);
        crm(founder, "PUT", otherContact, null, 204);
        crm(founder, "DELETE", "/customers/" + customer + "/viewers/" + other.getId(), null, 409);
        var pending = crm(founder, "GET", "/services/" + second, null, 200);
        assertThat(pending.path("service").path("canTransfer").asBoolean()).isTrue();
        assertThat(pending.path("transferCandidates").findValues("id"))
            .anyMatch(id -> id.asLong() == owner.getId()).noneMatch(id -> id.asLong() == outsider.getId());
        crm(founder, "POST", "/services/" + second + "/transfer", Map.of("ownerId", owner.getId(), "reason", "创始人安排交接"), 200);
        assertThat(crm(other, "GET", "/customers/" + customer, null, 200).path("customer").path("phone").asText())
            .isEqualTo("19900000021");
        crm(founder, "DELETE", "/customers/" + customer + "/viewers/" + other.getId(), null, 204);
        crm(other, "GET", "/customers/" + customer, null, 404);
        crm(other, "GET", "/customers/" + customer + "/orders", null, 404);
        crm(other, "GET", "/services/" + first, null, 404);
        assertThat(crm(other, "GET", "/services", null, 200).isEmpty()).isTrue();
        allow(founder, customer, other);
        assertThat(crm(other, "GET", "/customers/" + customer, null, 200).path("customer").path("phone").asText())
            .isEqualTo("****0021");

        long task = call(founder, "POST", "/tasks", Map.of(
            "title", "参访跟进", "detail", "整理会后清单", "assigneeId", founder.getId(), "priority", "normal",
            "startAt", Instant.now().toString(), "dueAt", Instant.now().plusSeconds(86400).toString()), 201).path("id").asLong();
        long founderCustomer = crm(founder, "POST", "/customers", company("创始人跟进客户", "19900000027"), 201).path("id").asLong();
        long own = crm(founder, "POST", "/services", service(founderCustomer, "OTHER"), 201).path("service").path("id").asLong();
        assertThat(crm(founder,"GET","/services/"+own,null,200).path("tasks").isEmpty()).isTrue();
        assertThat(call(founder, "GET", "/tasks/" + task, null, 200).path("status").asText()).isEqualTo("todo");
        jdbc.update("UPDATE dispatch_tasks SET reception_example=TRUE WHERE id=?",task);
        assertThat(call(founder,"GET","/tasks",null,200).toString()).doesNotContain("参访跟进");
    }

    @Test void cancelledServicesKeepHistoryButDoNotGrantFullCustomerAccess() throws Exception {
        var owner = user("cancel-scope-owner", Role.STAFF, null);
        var recipient = user("cancel-scope-recipient", Role.STAFF, null);
        var founder = user("cancel-scope-founder", Role.FOUNDER, null);
        long customer = companyFor(founder, "取消服务客户", "19900000028", owner, recipient);
        long sid = crm(owner, "POST", "/services", service(customer, "VISIT"), 201).path("service").path("id").asLong();
        crm(owner, "POST", "/services/" + sid + "/transfer", Map.of("ownerId", recipient.getId(), "reason", "交接"), 200);
        crm(recipient, "PUT", "/services/" + sid + "/status", Map.of("status", "CANCELLED"), 200);
        var customerView = crm(recipient, "GET", "/customers/" + customer, null, 200).path("customer");
        assertThat(customerView.path("editable").asBoolean()).isFalse();
        assertThat(customerView.path("canRegisterService").asBoolean()).isTrue();
        assertThat(customerView.path("phone").asText()).isEqualTo("****0028");
        assertThat(crm(recipient, "GET", "/services/" + sid, null, 200).path("service").path("status").asText())
            .isEqualTo("CANCELLED");
    }

    @Test void importPreviewReplayRefundAndReversibleCardUse() throws Exception {
        var admin = user("card-admin", Role.ADMIN, null);
        var operator = user("card-operator", Role.STAFF, null);
        grants(admin, operator, "SHOP_IMPORT", "CARD_CORRECT");
        var today = LocalDate.now(ZONE);
        String middle = "testshop,member1,order1,ANNUAL_CARD,", tail = ",\"商城,演示客户\",19900000022," + operator.getId() + "\n";
        String paid = middle + "PAID,600,," + today + "," + tail;
        var preview = upload(operator, paid, false);
        assertThat(preview.path("ready").asBoolean()).isTrue();
        assertThat(preview.path("committed").asBoolean()).isFalse();
        assertThat(crm(operator, "GET", "/customers", null, 200).size()).isZero();
        var badBatch = upload(operator, paid + "not,enough,columns", true);
        assertThat(badBatch.path("committed").asBoolean()).isFalse();
        assertThat(crm(operator, "GET", "/customers", null, 200).size()).isZero();
        assertThat(upload(operator, paid, true).path("committed").asBoolean()).isTrue();
        assertThat(crm(operator, "GET", "/customers", null, 200).isEmpty()).isTrue();
        var founder = user("card-founder", Role.FOUNDER, null);
        long customer = importedCustomer(founder, "商城,演示客户", operator);
        assertThat(upload(operator, paid, true).path("rows").get(0).path("result").asText()).isEqualTo("SKIPPED");
        var order = crm(operator, "GET", "/customers/" + customer + "/orders", null, 200).get(0);
        long orderId = order.path("id").asLong();
        assertThat(order.path("remaining").asInt()).isEqualTo(6);
        var music=new HashMap<>(service(customer,"SHOW"));
        music.put("cardType","MUSIC");
        crm(operator,"POST","/services",music,400);
        var check=crm(operator,"GET","/customers/"+customer+"/admission?kind=SHOW&day="+today+"&showLevel=1&cardType=THEATRE",null,200);
        assertThat(check.path("available").asInt()).isEqualTo(6);
        assertThat(check.path("reason").asText()).isEmpty();
        assertThat(crm(operator,"GET","/roster",null,200).get(0).path("level").asInt()).isEqualTo(1);
        assertThat(crm(operator,"GET","/customers/"+customer,null,200).at("/customer/annualPurchased").asBoolean()).isTrue();
        long completed = complete(operator, customer, "SHOW");
        var used = crm(operator, "POST", "/orders/" + orderId + "/uses", Map.of("serviceId", completed), 200);
        assertThat(used.path("remaining").asInt()).isEqualTo(5);
        long useId = used.path("uses").get(0).path("id").asLong();
        crm(operator, "POST", "/orders/" + orderId + "/uses", Map.of("serviceId", completed), 409);
        var undo = crm(operator, "POST", "/orders/" + orderId + "/uses/" + useId + "/reverse", Map.of("reason", "误登记"), 200);
        assertThat(undo.path("remaining").asInt()).isEqualTo(6);
        assertThat(undo.path("uses").get(0).path("reverseReason").asText()).isEqualTo("误登记");
        crm(operator, "POST", "/orders/" + orderId + "/uses/" + useId + "/reverse", Map.of("reason", "重复撤销"), 409);
        var partial = upload(operator, middle + "PARTIAL_REFUND,600,100," + today + "," + today + tail, true);
        assertThat(partial.path("committed").asBoolean()).isTrue();
        assertThat(crm(operator, "GET", "/customers/" + customer + "/orders", null, 200).get(0).path("usable").asBoolean()).isTrue();
        var full = upload(operator, middle + "REFUNDED,600,600," + today + "," + today + tail, true);
        assertThat(full.path("committed").asBoolean()).isTrue();
        assertThat(crm(operator,"GET","/customers/"+customer,null,200).at("/customer/annualPurchased").asBoolean()).isFalse();
        var refunded = crm(operator, "GET", "/customers/" + customer + "/orders", null, 200).get(0);
        assertThat(refunded.path("usable").asBoolean()).isFalse();
        assertThat(refunded.path("uses").size()).isEqualTo(1);
        crm(operator, "GET", "/admin/shop-cash", null, 403);
        crm(operator,"POST","/services",service(customer,"SHOW"),400);
        crm(operator, "POST", "/orders/" + orderId + "/uses", Map.of("serviceId", completed), 409);
    }

    @Test void receptionRequiresCustomerAccessBeforeAssigningOrChangingCustomer() throws Exception {
        var founder = user("assign-founder", Role.FOUNDER, null);
        var staff = user("assign-staff", Role.STAFF, founder);
        long first = companyFor(founder, "接待甲方", "19900000092");
        long second = companyFor(founder, "接待乙方", "19900000093");
        var input = service(first, "VISIT", staff.getId());
        var error = crm(founder, "POST", "/services", input, 400);
        assertThat(error.toString()).contains("assign-staff", "客户可见权限");
        assertThat(call(staff, "GET", "/notifications", null, 200).path("items").isEmpty()).isTrue();
        allow(founder, first, staff);
        long id = crm(founder, "POST", "/services", input, 201).path("service").path("id").asLong();
        var changed = new HashMap<>(service(second, "VISIT", staff.getId()));
        changed.put("description", "新客户安排");
        crm(founder, "PUT", "/services/" + id, changed, 400);
        assertThat(crm(staff, "GET", "/services/" + id, null, 200).path("service").path("customerId").asLong()).isEqualTo(first);
    }

    @Test void correctingCompletedServiceRechecksRetainedParticipantsBeforeChangingCustomer() throws Exception {
        var admin = user("correct-admin", Role.ADMIN, null);
        var founder = user("correct-founder", Role.FOUNDER, null);
        var owner = user("correct-owner", Role.STAFF, founder);
        var guest = user("correct-guest", Role.STAFF, founder);
        grants(admin, owner, "SERVICE_CORRECT");
        long first = companyFor(founder, "更正原客户", "19900000094", owner, guest);
        long second = companyFor(founder, "更正新客户", "19900000095", owner);
        long id = crm(owner, "POST", "/services", service(first, "VISIT", guest.getId()), 201).path("service").path("id").asLong();
        String path = "/services/" + id;
        crm(owner, "PUT", path + "/status", Map.of("status", "COMPLETED"), 200);
        var before = crm(owner, "GET", path, null, 200);
        var correction = Map.of("customerId", second, "actualAt", before.path("service").path("actualAt").asText(),
            "description", "新客户参访安排", "reason", "核实到访名单");
        var error = crm(owner, "POST", path + "/corrections", correction, 400);
        assertThat(error.toString()).contains("correct-guest", "客户可见权限");
        assertThat(crm(owner, "GET", path, null, 200)).isEqualTo(before);
        allow(founder, second, guest);
        crm(owner, "POST", path + "/corrections", correction, 200);
        assertThat(crm(guest, "GET", path, null, 200).path("service").path("customerId").asLong()).isEqualTo(second);
    }

    @Test void founderNotifiesOnlyChangedGrantsAndNewParticipants() throws Exception {
        var founder = user("notify-founder", Role.FOUNDER, null);
        var first = user("notify-first", Role.STAFF, null);
        var next = user("notify-next", Role.STAFF, null);
        long customer = companyFor(founder, "接待通知企业", "19900000091", first, next);
        var start = LocalDateTime.now(ZONE).withNano(0).plusDays(1);
        var grant = Map.of("userId", first.getId(), "fields", List.of("name","phone"), "startsAt", start, "endsAt", start.plusHours(2));
        for (int i=0;i<2;i++) crm(founder,"PUT","/customers/"+customer+"/grants",grant,200);
        var notices = call(first,"GET","/notifications",null,200).path("items");
        assertThat(notices.size()).isEqualTo(1);
        assertThat(notices.get(0).path("type").asText()).isEqualTo("crm-customer-grant");
        assertThat(notices.get(0).path("referenceId").asLong()).isEqualTo(customer);
        assertThat(notices.toString()).contains(start.toLocalDate().toString()).doesNotContain("19900000091","接待通知企业");
        long id = crm(founder,"POST","/services",service(customer,"VISIT",first.getId()),201).path("service").path("id").asLong();
        assertThat(call(next,"GET","/notifications",null,200).path("items").isEmpty()).isTrue();
        crm(founder,"PUT","/services/"+id,service(customer,"VISIT",first.getId(),next.getId()),200);
        assertThat(call(first,"GET","/notifications",null,200).path("items").size()).isEqualTo(2);
        var assigned=call(next,"GET","/notifications",null,200).path("items").get(0);
        assertThat(assigned.path("type").asText()).isEqualTo("crm-service-assigned");
        assertThat(assigned.path("referenceId").asLong()).isEqualTo(id);
        assertThat(assigned.toString()).doesNotContain("19900000091","接待通知企业","确认活动安排");
        crm(next,"GET","/services/"+id,null,200);
    }

    @Test void handoverNotifiesNewOwnerButAnOldNotificationDoesNotGrantAccess() throws Exception {
        var owner = user("handover-owner", Role.STAFF, null);
        var recipient = user("handover-recipient", Role.STAFF, null);
        var next = user("handover-next", Role.STAFF, null);
        var founder = user("handover-founder", Role.FOUNDER, null);
        long customer = companyFor(founder, "交接演示企业", "19900000024", owner, recipient, next);
        long sid = crm(owner, "POST", "/services", service(customer, "VISIT"), 201).path("service").path("id").asLong();
        String path = "/services/" + sid;
        crm(owner, "POST", path + "/transfer", Map.of("ownerId", recipient.getId(), "reason", "跨部门交接"), 200);
        var inbox = call(recipient, "GET", "/notifications", null, 200);
        assertThat(inbox.path("items").size()).isEqualTo(1);
        var notice = inbox.path("items").get(0);
        assertThat(notice.path("type").asText()).isEqualTo("crm-service-transfer");
        assertThat(notice.path("taskId").isNull()).isTrue();
        assertThat(notice.path("referenceId").asLong()).isEqualTo(sid);
        assertThat(notice.toString()).doesNotContain("交接演示企业", "19900000024", "跨部门交接");
        assertThat(call(next, "GET", "/notifications", null, 200).path("items").isEmpty()).isTrue();
        assertThat(crm(recipient, "GET", path, null, 200).path("service").path("owner").path("id").asLong())
            .isEqualTo(recipient.getId());

        crm(recipient, "POST", path + "/transfer", Map.of("ownerId", next.getId(), "reason", "再次交接"), 200);
        var oldNotice = call(recipient, "GET", "/notifications", null, 200).path("items").get(0);
        crm(recipient, "GET", "/services/" + oldNotice.path("referenceId").asLong(), null, 404);
        call(recipient, "POST", "/notifications/" + oldNotice.path("id").asLong() + "/read", null, 204);
        assertThat(call(recipient, "GET", "/notifications", null, 200).path("unreadCount").asLong()).isZero();
        crm(next, "GET", path, null, 200);
    }

    @Test void transferredShowOwnerCanRedeemWithoutSeeingUnrelatedOrders() throws Exception {
        var admin = user("card-transfer-admin", Role.ADMIN, null);
        var owner = user("card-transfer-owner", Role.STAFF, null);
        var recipient = user("card-transfer-recipient", Role.STAFF, null);
        var participant = user("card-transfer-participant", Role.STAFF, null);
        grants(admin, owner, "SHOP_IMPORT");
        grants(admin, recipient, "CARD_CORRECT");
        var date = LocalDate.now(ZONE);
        String customerFields = ",,顾客年卡交接,19900000029," + owner.getId();
        assertThat(upload(owner, "private-shop,card-transfer,private-card,ANNUAL_CARD,PAID,600,," + date
            + customerFields + "\nprivate-shop,card-transfer,private-order,GENERAL,PAID,100,," + date + customerFields, true)
            .path("committed").asBoolean()).isTrue();
        var founder = user("card-transfer-founder", Role.FOUNDER, null);
        long customer = importedCustomer(founder, "顾客年卡交接", owner, recipient, participant);
        String ordersPath = "/customers/" + customer + "/orders";
        long annual = 0, general = 0;
        for (var order : crm(owner, "GET", ordersPath, null, 200)) {
            if (order.path("product").asText().equals("ANNUAL_CARD")) annual = order.path("id").asLong();
            if (order.path("product").asText().equals("GENERAL")) general = order.path("id").asLong();
        }
        assertThat(annual).isPositive();
        assertThat(general).isPositive();
        long earlierShow = complete(owner, customer, "SHOW");
        crm(owner, "POST", "/orders/" + annual + "/uses", Map.of("serviceId", earlierShow), 200);
        long sid = crm(owner, "POST", "/services", service(customer, "SHOW", participant.getId()), 201)
            .path("service").path("id").asLong();
        crm(owner, "POST", "/services/" + sid + "/transfer", Map.of("ownerId", recipient.getId(), "reason", "观演交接"), 200);
        assertThat(crm(recipient, "GET", ordersPath, null, 200).isEmpty()).isTrue();
        crm(recipient, "PUT", "/services/" + sid + "/status", Map.of("status", "COMPLETED"), 200);
        assertThat(crm(participant, "GET", ordersPath, null, 200).isEmpty()).isTrue();
        var cards = crm(recipient, "GET", ordersPath, null, 200);
        assertThat(cards.size()).isEqualTo(1);
        var card = cards.get(0);
        assertThat(card.path("id").asLong()).isEqualTo(annual);
        assertThat(card.path("remaining").asInt()).isEqualTo(5);
        assertThat(card.path("usable").asBoolean()).isTrue();
        assertThat(card.path("mayReverse").asBoolean()).isFalse();
        assertThat(card.path("uses").isEmpty()).isTrue();
        assertThat(cards.toString()).doesNotContain("private-shop", "private-card", "private-order");
        crm(recipient, "POST", "/orders/" + general + "/uses", Map.of("serviceId", sid), 404);
        var used = crm(recipient, "POST", "/orders/" + annual + "/uses", Map.of("serviceId", sid), 200);
        assertThat(used.path("remaining").asInt()).isEqualTo(4);
        assertThat(used.path("uses").size()).isEqualTo(1);
        assertThat(used.path("uses").get(0).path("serviceId").asLong()).isEqualTo(sid);
        assertThat(used.toString()).doesNotContain("private-shop", "private-card");
        var listed = crm(recipient, "GET", ordersPath, null, 200).get(0);
        assertThat(listed.path("uses").get(0).path("serviceId").asLong()).isEqualTo(sid);
        assertThat(listed.path("usable").asBoolean()).isFalse();
        crm(recipient, "POST", "/orders/" + annual + "/uses/" + used.path("uses").get(0).path("id").asLong() + "/reverse",
            Map.of("reason", "无订单权限"), 404);
    }

    @Test void commerceMatchesOnlyPeopleAndBothCustomerKindsCanKeepASharedPhone() throws Exception {
        var admin = user("import-phone-admin", Role.ADMIN, null);
        var operator = user("import-phone-operator", Role.STAFF, null);
        grants(admin, operator, "SHOP_IMPORT");
        String phone = "19900000030";
        var founder = user("import-phone-founder", Role.FOUNDER, null);
        long companyId = companyFor(founder, "商城手机同号企业", phone, operator);
        assertThat(crm(operator, "POST", "/admin/imports/matches", Map.of("phone", phone), 200).isEmpty()).isTrue();
        String row = "phone-shop,new-member,phone-order,GENERAL,PAID,100,," + LocalDate.now(ZONE) +
            ",,商城个人客户," + phone + "," + operator.getId();
        assertThat(upload(operator, row, true).path("committed").asBoolean()).isTrue();
        assertThat(crm(operator, "POST", "/admin/imports/matches", Map.of("phone", phone), 200).isEmpty()).isTrue();
        long personId = importedCustomer(founder, "商城个人客户", operator);
        assertThat(crm(operator, "POST", "/admin/imports/matches", Map.of("phone", phone), 200).isEmpty()).isTrue();
        var masked = crm(operator, "POST", "/admin/imports/matches", Map.of("name", "商城个人客户"), 200);
        assertThat(masked.get(0).path("phone").asText()).isEqualTo("****0030");
        crm(founder, "PUT", "/customers/" + personId + "/contact-viewers/" + operator.getId(), null, 204);
        var matches = crm(operator, "POST", "/admin/imports/matches", Map.of("phone", phone), 200);
        assertThat(matches.size()).isEqualTo(1);
        assertThat(matches.get(0).path("kind").asText()).isEqualTo("PERSON");
        assertThat(matches.get(0).path("name").asText()).isEqualTo("商城个人客户");
        assertThat(matches.get(0).path("phone").asText()).isEqualTo(phone);
        crm(founder, "PUT", "/customers/" + personId,
            Map.of("kind", "PERSON", "name", "更新后商城个人客户", "phone", phone), 200);
        crm(founder, "PUT", "/customers/" + companyId, company("更新后商城手机同号企业", phone), 200);
        crm(founder, "POST", "/customers",
            Map.of("kind", "PERSON", "name", "实际重复的个人档案", "phone", phone), 409);
        crm(founder, "POST", "/customers", company("实际重复的企业档案", phone), 409);
    }

    private Map<String, Object> cashInput(String direction, int amount, LocalDate date, String note) {
        return Map.of("direction", direction, "amountCents", amount, "bookedOn", date, "note", note, "requestId", UUID.randomUUID());
    }

    @Test void receiptAndRefundDoNotDependOnServiceCompletion() throws Exception {
        var admin = user("cash-admin", Role.ADMIN, null);
        var founder = user("cash-founder", Role.FOUNDER, null);
        var operator = user("cash-operator", Role.STAFF, founder);
        var finance = user("cash-finance", Role.STAFF, founder);
        var partner = user("cash-partner", Role.STAFF, founder);
        grants(admin, finance, "FINANCE");
        grants(admin, partner, "REVENUE_SUMMARY");
        long customer = companyFor(founder, "财务演示企业", "19900000023", operator);
        long sid = complete(operator, customer, "VISIT");
        String ledger = "/admin/receivables/" + sid;
        assertThat(crm(finance, "GET", "/admin/receivables", null, 200).isEmpty()).isTrue();
        crm(finance, "GET", ledger + "/cash", null, 404);
        allow(founder, customer, finance);
        crm(finance, "PUT", ledger, Map.of("amountCents", 300_000), 204);
        var service = crm(operator, "GET", "/services/" + sid, null, 200);
        assertThat(service.path("service").path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertThat(service.path("service").has("receivableCents")).isFalse();
        crm(operator, "GET", ledger + "/cash", null, 403);
        crm(founder, "GET", ledger + "/cash", null, 403);
        crm(admin, "GET", "/admin/revenue", null, 403);
        crm(operator, "GET", "/admin/revenue", null, 403);
        crm(partner, "GET", ledger + "/cash", null, 403);
        crm(partner, "GET", "/admin/shop-cash", null, 403);
        var today = LocalDate.now(ZONE);
        var receipt = cashInput("RECEIPT", 300_000, today, "参访已到账");
        crm(finance, "POST", ledger + "/cash", receipt, 204);
        crm(finance, "POST", ledger + "/cash", receipt, 204);
        var refund = cashInput("REFUND", 50_000, today, "退回部分款项");
        crm(finance, "POST", ledger + "/cash", refund, 204);
        crm(finance, "POST", ledger + "/cash", refund, 204);
        crm(finance, "POST", ledger + "/cash", cashInput("REFUND", 260_000, today, "超过实收"), 409);
        assertThat(crm(finance, "GET", ledger + "/cash", null, 200).size()).isEqualTo(2);
        var founderRevenue = crm(founder, "GET", "/admin/revenue", null, 200);
        assertThat(crm(partner, "GET", "/admin/revenue", null, 200)).isEqualTo(founderRevenue);
        var byKind = founderRevenue.path("byKind");
        var visit = new ArrayList<JsonNode>();
        byKind.forEach(row -> { if (row.path("kind").asText().equals("VISIT")) visit.add(row); });
        assertThat(visit).hasSize(1);
        assertThat(visit.get(0).path("receipts").asLong() - visit.get(0).path("refunds").asLong()).isEqualTo(250_000);
    }

    @Test void disablingEmployeeClearsGrantsAndLeavesPendingServicesForFounder() throws Exception {
        var founder = user("lifecycle-founder", Role.FOUNDER, null);
        var admin = user("lifecycle-admin", Role.ADMIN, null);
        var owner = user("lifecycle-owner", Role.STAFF, founder);
        var backup = user("lifecycle-backup", Role.STAFF, founder);
        long customer = companyFor(founder, "员工停用交接客户", "19900000049", owner, backup);
        String path = "/customers/" + customer;
        crm(founder, "PUT", path + "/contact-viewers/" + owner.getId(), null, 204);
        long pending = crm(owner, "POST", "/services", service(customer, "VISIT"), 201).path("service").path("id").asLong();
        long completed = complete(owner, customer, "VISIT");
        String oldToken = token(owner);
        call(admin, "PATCH", "/admin/users/" + owner.getId(), Map.of("disabled", true), 200);
        var viewers = crm(founder, "GET", path + "/viewers", null, 200);
        assertThat(viewers.size()).isEqualTo(1);
        assertThat(viewers.get(0).asLong()).isEqualTo(backup.getId());
        assertThat(crm(founder, "GET", path + "/contact-viewers", null, 200).isEmpty()).isTrue();
        assertThat(crm(founder, "GET", "/services/" + pending, null, 200).path("service").path("handoverRequired").asBoolean()).isTrue();
        assertThat(crm(founder, "GET", "/services/" + completed, null, 200).path("service").path("handoverRequired").asBoolean()).isFalse();
        call(admin, "PATCH", "/admin/users/" + owner.getId(), Map.of("disabled", false), 200);
        mvc.perform(get("/api/v1/crm/customers").header("Authorization", oldToken)).andExpect(status().isUnauthorized());
        var reenabled = users.findById(owner.getId()).orElseThrow();
        crm(reenabled, "GET", path, null, 404);
        allow(founder, customer, reenabled);
        assertThat(crm(founder, "GET", "/services/" + pending, null, 200).path("service").path("handoverRequired").asBoolean()).isFalse();
        crm(founder, "POST", "/services/" + pending + "/transfer", Map.of("ownerId", backup.getId(), "reason", "账号停用交接"), 200);
        var transferred = crm(founder, "GET", "/services/" + pending, null, 200).path("service");
        assertThat(transferred.path("handoverRequired").asBoolean()).isFalse();
        assertThat(transferred.path("owner").path("id").asLong()).isEqualTo(backup.getId());
    }

    @Test void outstandingReceivableNeedsAnotherActiveFinanceHandlerBeforeRevocation() throws Exception {
        var admin = user("finance-handover-admin", Role.ADMIN, null);
        var founder = user("finance-handover-founder", Role.FOUNDER, null);
        var main = user("finance-handover-main", Role.STAFF, founder);
        var backup = user("finance-handover-backup", Role.STAFF, founder);
        grants(admin, main, "FINANCE");
        grants(admin, backup, "FINANCE");
        long customer = companyFor(founder, "未结财务交接客户", "19900000050", main);
        long sid = complete(founder, customer, "VISIT");
        String ledger = "/admin/receivables/" + sid;
        String path = "/customers/" + customer + "/viewers/";
        crm(main, "PUT", ledger, Map.of("amountCents", 1500), 204);
        crm(main, "POST", ledger + "/cash", cashInput("RECEIPT", 500, LocalDate.now(ZONE), "部分到账"), 204);
        crm(founder, "DELETE", path + main.getId(), null, 409);
        allow(founder, customer, backup);
        crm(founder, "DELETE", path + main.getId(), null, 204);
        crm(main, "GET", ledger + "/cash", null, 404);
        assertThat(crm(backup, "GET", ledger + "/cash", null, 200).size()).isEqualTo(1);
        crm(founder, "DELETE", path + backup.getId(), null, 409);
        crm(backup, "POST", ledger + "/cash", cashInput("RECEIPT", 1000, LocalDate.now(ZONE), "尾款到账"), 204);
        crm(founder, "DELETE", path + backup.getId(), null, 204);
    }

    @Test void losingTheOnlyFinanceHandlerFlagsTheCustomerUntilAnotherCanAct() throws Exception {
        var admin = user("unassigned-finance-admin", Role.ADMIN, null);
        var founder = user("unassigned-finance-founder", Role.FOUNDER, null);
        var main = user("unassigned-finance-main", Role.STAFF, founder);
        var backup = user("unassigned-finance-backup", Role.STAFF, founder);
        grants(admin, main, "FINANCE");
        grants(admin, backup, "FINANCE");
        long customer = companyFor(founder, "无人经办财务测试", "19900000052", main);
        long service = complete(founder, customer, "VISIT");
        String ledger = "/admin/receivables/" + service;
        String queue = "/customers/needing-finance-handler";
        crm(main, "PUT", ledger, Map.of("amountCents", 1000), 204);
        crm(main, "GET", queue, null, 403);
        assertThat(crm(founder, "GET", queue, null, 200)).noneMatch(id -> id.asLong() == customer);
        call(admin, "PATCH", "/admin/users/" + main.getId(), Map.of("disabled", true), 200);
        assertThat(crm(founder, "GET", queue, null, 200)).anyMatch(id -> id.asLong() == customer);
        allow(founder, customer, backup);
        assertThat(crm(founder, "GET", queue, null, 200)).noneMatch(id -> id.asLong() == customer);
        grants(admin, backup);
        assertThat(crm(founder, "GET", queue, null, 200)).anyMatch(id -> id.asLong() == customer);
        grants(admin, backup, "FINANCE");
        crm(backup, "POST", ledger + "/cash", cashInput("RECEIPT", 1000, LocalDate.now(ZONE), "结清尾款"), 204);
        grants(admin, backup);
        assertThat(crm(founder, "GET", queue, null, 200)).noneMatch(id -> id.asLong() == customer);
    }

    @Test void changingServiceOwnerToAdministratorMarksPendingWorkForHandover() throws Exception {
        var admin = user("role-handover-admin", Role.ADMIN, null);
        var founder = user("role-handover-founder", Role.FOUNDER, null);
        var owner = user("role-handover-owner", Role.STAFF, founder);
        var backup = user("role-handover-backup", Role.STAFF, founder);
        long customer = companyFor(founder, "角色变动交接测试", "19900000053", owner, backup);
        long service = crm(owner, "POST", "/services", service(customer, "VISIT"), 201).path("service").path("id").asLong();
        String path = "/services/" + service;
        call(admin, "PATCH", "/admin/users/" + owner.getId(), Map.of("role", "ADMIN", "clearManager", true), 200);
        assertThat(crm(founder, "GET", path, null, 200).path("service").path("handoverRequired").asBoolean()).isTrue();
        assertThat(crm(founder, "GET", "/customers/" + customer + "/viewers", null, 200))
            .noneMatch(id -> id.asLong() == owner.getId());
        crm(founder, "POST", path + "/transfer", Map.of("ownerId", backup.getId(), "reason", "岗位变化交接"), 200);
        assertThat(crm(backup, "GET", path, null, 200).path("service").path("owner").path("id").asLong()).isEqualTo(backup.getId());
    }

    @Test void cashHistoryLocksServiceCustomerAndKindEvenAfterAFullRefund() throws Exception {
        var admin = user("cash-scope-admin", Role.ADMIN, null);
        var owner = user("cash-scope-owner", Role.STAFF, null);
        grants(admin, owner, "FINANCE", "SERVICE_CORRECT");
        var founder = user("cash-scope-founder", Role.FOUNDER, null);
        long customer = companyFor(founder, "有流水的客户", "19900000031", owner);
        long other = companyFor(founder, "另一个流水测试客户", "19900000032", owner);
        long sid = crm(owner, "POST", "/services", service(customer, "OTHER"), 201).path("service").path("id").asLong();
        String ledger = "/admin/receivables/" + sid;
        var date = LocalDate.now(ZONE);
        crm(owner, "PUT", ledger, Map.of("amountCents", 100), 204);
        crm(owner, "POST", ledger + "/cash", cashInput("RECEIPT", 100, date, "已到账"), 204);
        crm(owner, "PUT", "/services/" + sid, service(customer, "BANQUET"), 409);
        crm(owner, "POST", ledger + "/cash", cashInput("REFUND", 100, date, "已全退"), 204);
        crm(owner, "PUT", "/services/" + sid, service(customer, "BANQUET"), 409);
        crm(owner, "PUT", "/services/" + sid, service(other, "OTHER"), 409);
        crm(owner, "PUT", "/services/" + sid, service(customer, "OTHER"), 200);
        var completed = crm(owner, "PUT", "/services/" + sid + "/status", Map.of("status", "COMPLETED"), 200);
        crm(owner, "POST", "/services/" + sid + "/corrections", Map.of("customerId", other,
            "actualAt", completed.path("service").path("actualAt").asText(), "description", "变更客户", "reason", "录入核查"), 409);
    }

    @Test void financeMustClearAnUncollectedReceivableBeforeChangingCustomer() throws Exception {
        var admin = user("due-customer-admin", Role.ADMIN, null);
        var founder = user("due-customer-founder", Role.FOUNDER, null);
        var owner = user("due-customer-owner", Role.STAFF, founder);
        grants(admin, owner, "FINANCE", "SERVICE_CORRECT");
        long original = companyFor(founder, "应收原企业", "19900000101", owner);
        long destination = companyFor(founder, "应收新企业", "19900000102", owner);
        long sid = crm(owner, "POST", "/services", service(original, "VISIT"), 201).path("service").path("id").asLong();
        String path = "/services/" + sid, ledger = "/admin/receivables/" + sid;
        crm(owner, "PUT", ledger, Map.of("amountCents", 8_800), 204);
        crm(owner, "PUT", path, service(destination, "VISIT"), 409);
        var completed = crm(owner, "PUT", path + "/status", Map.of("status", "COMPLETED"), 200);
        var correction = Map.of("customerId", destination, "actualAt", completed.path("service").path("actualAt").asText(),
            "description", "更正服务对象", "reason", "录入对象有误");
        crm(owner, "POST", path + "/corrections", correction, 409);
        assertThat(crm(owner, "GET", path, null, 200).path("service").path("customerId").asLong()).isEqualTo(original);
        crm(owner, "PUT", ledger, Map.of("amountCents", 0), 204);
        crm(owner, "POST", path + "/corrections", correction, 200);
        var updated = crm(owner, "GET", path, null, 200).path("service");
        assertThat(updated.path("customerId").asLong()).isEqualTo(destination);
        assertThat(updated.path("paymentStatus").asText()).isEqualTo("NOT_APPLICABLE");
    }

    @Test void lateRefundChecksClosingBalancesRegardlessOfSameDayEntryOrder() throws Exception {
        var admin = user("refund-date-admin", Role.ADMIN, null);
        var founder = user("refund-date-founder", Role.FOUNDER, null);
        var finance = user("refund-date-finance", Role.STAFF, founder);
        grants(admin, finance, "FINANCE");
        long customer = companyFor(founder, "退款日期测试", "19900000103", finance);
        var first = LocalDate.now(ZONE).minusDays(4);
        for (boolean laterReceiptFirst : List.of(false, true)) {
            String ledger = "/admin/receivables/" + complete(finance, customer, "VISIT");
            crm(finance, "PUT", ledger, Map.of("amountCents", 1_000), 204);
            crm(finance, "POST", ledger + "/cash", cashInput("RECEIPT", 100, first, "首笔到账"), 204);
            var receipt = cashInput("RECEIPT", 100, first.plusDays(2), "后续到账");
            var refund = cashInput("REFUND", 90, first.plusDays(2), "后续退款");
            crm(finance, "POST", ledger + "/cash", laterReceiptFirst ? receipt : refund, 204);
            crm(finance, "POST", ledger + "/cash", laterReceiptFirst ? refund : receipt, 204);
            crm(finance, "POST", ledger + "/cash", cashInput("RECEIPT", 100, first.plusDays(3), "再次到账"), 204);
            crm(finance, "POST", ledger + "/cash", cashInput("REFUND", 100, first.plusDays(1), "补录退款"), 204);
            crm(finance, "POST", ledger + "/cash", cashInput("REFUND", 1, first, "补录后当天超退"), 409);
            crm(finance, "POST", ledger + "/cash", cashInput("REFUND", 11, first.plusDays(2), "补录后后续到账前超退"), 409);
            assertThat(crm(finance, "GET", ledger + "/cash", null, 200).size()).isEqualTo(5);
        }
    }

    @Test void historyFollowsItsOriginalCustomerAfterServiceMoves() throws Exception {
        var founder = user("history-founder", Role.FOUNDER, null);
        var admin = user("history-admin", Role.ADMIN, null);
        var owner = user("history-owner", Role.STAFF, founder);
        grants(admin, owner, "SERVICE_CORRECT");
        long original = companyFor(founder, "历史原客户", "19900000061", owner);
        long destination = companyFor(founder, "历史新客户", "19900000062", owner);
        long sid = complete(owner, original, "VISIT");
        String path = "/services/" + sid;
        long originalTask = call(owner, "POST", "/tasks", Map.of(
            "title", "原客户跟进", "detail", "准备接待", "assigneeId", owner.getId(), "priority", "normal",
            "startAt", Instant.now().toString(), "dueAt", Instant.now().plusSeconds(86400).toString()), 201).path("id").asLong();
        var old = crm(owner, "POST", path + "/notes", Map.of("text", "原客户的跟进内容"), 200);
        crm(owner, "POST", path + "/corrections", Map.of(
            "customerId", destination, "actualAt", old.path("service").path("actualAt").asText(),
            "description", old.path("service").path("description").asText(), "reason", "核对原客户档案"), 409);
        crm(owner, "POST", path + "/corrections", Map.of(
            "customerId", destination, "actualAt", old.path("service").path("actualAt").asText(),
            "description", "新客户的服务说明", "reason", "核对原客户档案"), 200);
        crm(owner, "POST", path + "/notes", Map.of("text", "新客户的跟进内容"), 200);

        String grant = "/customers/" + original + "/viewers/" + owner.getId();
        crm(founder, "DELETE", grant, null, 204);
        var result = crm(owner, "GET", path, null, 200);
        assertThat(result.path("service").path("customerId").asLong()).isEqualTo(destination);
        assertThat(result.path("history").size()).isEqualTo(1);
        assertThat(result.path("history").get(0).path("detail").asText()).isEqualTo("新客户的跟进内容");
        assertThat(result.path("tasks").isEmpty()).isTrue();
        assertThat(crm(founder, "GET", path, null, 200).path("history").toString())
            .contains("原客户的跟进内容", "确认活动安排", "核对原客户档案");
        allow(founder, original, owner);
        var bothCustomers = crm(owner, "GET", path, null, 200);
        assertThat(bothCustomers.path("tasks").isEmpty()).isTrue();
        assertThat(bothCustomers.path("history").toString())
            .contains("原客户的跟进内容", "确认活动安排", "新客户的跟进内容");
    }

    @Test void originalCashSubmitterCanConfirmAfterCustomerRevocation() throws Exception {
        var admin = user("replay-admin", Role.ADMIN, null);
        var founder = user("replay-founder", Role.FOUNDER, null);
        var finance = user("replay-finance", Role.STAFF, founder);
        var backup = user("replay-backup", Role.STAFF, founder);
        grants(admin, finance, "FINANCE");
        grants(admin, backup, "FINANCE");
        long customer = companyFor(founder, "流水确认客户", "19900000063", finance, backup);
        long service = complete(founder, customer, "VISIT");
        String ledger = "/admin/receivables/" + service;
        crm(finance, "PUT", ledger, Map.of("amountCents", 100_000), 204);
        var date = LocalDate.now(ZONE);
        var receipt = cashInput("RECEIPT", 10_000, date, "已入账但未收到确认");
        crm(finance, "POST", ledger + "/cash", receipt, 204);
        crm(founder, "DELETE", "/customers/" + customer + "/viewers/" + finance.getId(), null, 204);
        crm(finance, "GET", ledger + "/cash", null, 404);
        crm(finance, "POST", ledger + "/cash", receipt, 204);
        var changed = new HashMap<>(receipt);
        changed.put("amountCents", 20_000);
        crm(finance, "POST", ledger + "/cash", changed, 404);
        var unrecorded = cashInput("RECEIPT", 10_000, date, "未入账");
        crm(finance, "POST", ledger + "/cash", unrecorded, 404);
        assertThat(crm(backup, "GET", ledger + "/cash", null, 200).size()).isEqualTo(1);
    }

    @Test void simultaneousCashRetriesWriteOnceAndIdenticalNewBookingsRemainIndependent() throws Exception {
        var admin = user("cash-retry-admin", Role.ADMIN, null);
        var finance = user("cash-retry-finance", Role.STAFF, null);
        grants(admin, finance, "FINANCE");
        var founder = user("cash-retry-founder", Role.FOUNDER, null);
        long customer = companyFor(founder, "流水防重企业", "19900000025", finance);
        long sid = complete(finance, customer, "SALON");
        long other = complete(finance, customer, "SALON");
        String ledger = "/admin/receivables/" + sid;
        String otherLedger = "/admin/receivables/" + other;
        crm(finance, "PUT", ledger, Map.of("amountCents", 100_000), 204);
        crm(finance, "PUT", otherLedger, Map.of("amountCents", 100_000), 204);
        var date = LocalDate.now(ZONE);
        var receipt = cashInput("RECEIPT", 10_000, date, "同额分笔到账");
        var threads = Executors.newFixedThreadPool(2);
        try {
            Callable<JsonNode> attempt = () -> crm(finance, "POST", ledger + "/cash", receipt, 204);
            for (var result : threads.invokeAll(List.of(attempt, attempt), 15, TimeUnit.SECONDS)) result.get();
        } finally { threads.shutdownNow(); }
        assertThat(crm(finance, "GET", ledger + "/cash", null, 200).size()).isEqualTo(1);
        var changed = new HashMap<>(receipt);
        changed.put("amountCents", 20_000);
        crm(finance, "POST", ledger + "/cash", changed, 409);
        crm(finance, "POST", otherLedger + "/cash", receipt, 409);
        changed.remove("requestId");
        crm(finance, "POST", ledger + "/cash", changed, 400);
        crm(finance, "POST", ledger + "/cash", cashInput("RECEIPT", 10_000, date, "同额分笔到账"), 204);
        assertThat(crm(finance, "GET", ledger + "/cash", null, 200).size()).isEqualTo(2);
        assertThat(crm(finance, "GET", otherLedger + "/cash", null, 200).isEmpty()).isTrue();
        grants(admin, finance);
        crm(finance, "POST", ledger + "/cash", receipt, 403);
    }

    @Test void contractReadIsIndependentOfRoleAndReminderDoesNotRepeat() throws Exception {
        var admin = user("contract-admin", Role.ADMIN, null);
        var hr = user("contract-hr", Role.STAFF, null);
        var staff = user("contract-staff", Role.STAFF, null);
        grants(admin, hr, "CONTRACTS");
        crm(hr, "PUT", "/admin/staff/" + staff.getId(), Map.of("department", "展演部", "jobTitle", "课程演示"), 204);
        var date = LocalDate.now(ZONE);
        byte[] data = "%PDF-1.4\nsample\n%%EOF".getBytes(StandardCharsets.US_ASCII);
        var upload = mvc.perform(multipart("/api/v1/crm/admin/contracts")
            .file(new MockMultipartFile("file", "demo.pdf", "application/pdf", data))
            .param("userId", staff.getId().toString()).param("title", "课程演示合同")
            .param("startOn", date.minusMonths(1).toString()).param("endOn", date.plusDays(30).toString())
            .header("Authorization", token(hr))).andExpect(status().isCreated()).andReturn();
        long id = json.readTree(upload.getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(get("/api/v1/crm/admin/contracts/" + id + "/pdf").header("Authorization", token(hr)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andExpect(content().bytes(data));
        crm(admin, "GET", "/admin/contracts/" + id + "/pdf", null, 403);
        crm(staff, "GET", "/admin/contracts", null, 403);
        jdbc.update("UPDATE users SET phone=? WHERE id=?","13900001234",staff.getId());
        for(int days:new int[]{61,60,59,30,7}) {
            var end=date.plusDays(days);
            jdbc.update("UPDATE crm_contracts SET end_on=? WHERE id=?",end,id);
            org.mockito.Mockito.when(sms.send("contract-"+id+"-"+end+"-"+days,"13900001234",end,days)).thenReturn(true);
            assertThat(crm(hr,"POST","/admin/contract-reminders",null,200).path("sent").asInt())
                .isEqualTo(days==60 || days==30 ? 1 : 0);
            assertThat(crm(hr,"POST","/admin/contract-reminders",null,200).path("sent").asInt()).isZero();
        }
        grants(admin, hr);
        crm(hr, "GET", "/admin/contracts/" + id + "/pdf", null, 403);
    }
    @Test void drawsCountOncePerRoundAndAllowCorrections() throws Exception {
        var founder=user("draw-tester",Role.FOUNDER,null);
        long customer=companyFor(founder,"DrawCustomer","13977772121");
        long service=complete(founder,customer,"OTHER");
        for(String outcome:List.of("未中奖","未中奖","中奖")){
            call(founder,"POST","/mall/records/draw",Map.of("serviceId",service,"roundNo",1,"outcome",outcome),200);
            var result=call(founder,"GET","/mall/records/"+customer,null,200);
            assertThat(result.path("misses").asInt()).isEqualTo(outcome.equals("中奖")?0:1);
            assertThat(result.path("visits").asInt()).isEqualTo(1);
        }
    }

    @Test void fulfillmentValidatesStepsAndExportsRealShipment() throws Exception {
        var founder=user("dispatch-test",Role.FOUNDER,null);
        grants(user("dispatch-admin",Role.ADMIN,null),founder,"SHOP_IMPORT");
        var other=user("dispatch-other",Role.STAFF,founder);
        var day=LocalDate.now(ZONE).minusDays(1);
        String row="mall-export,member77,dispatch77,GENERAL,PAID,100,,"+day+",,Dispatch,18900002277,"+founder.getId()+",120,Tea,"+day+"T09:00:00,";
        assertThat(upload(founder,row,true).path("committed").asBoolean()).isTrue();
        long customer=importedCustomer(founder,"Dispatch");
        long id=crm(founder,"GET","/customers/"+customer+"/orders",null,200).get(0).path("id").asLong();
        giveMembership(customer,founder.getId(),"JOY");
        String path="/mall/records/step";
        var pay=Map.of("orderId",id,"stage","核对","happened",day+"T10:00:00","detail","Recipient","reference","pay077",
            "address","Street 1","phone","13900000001","memo","无","deduction",1500,"discount",500);
        call(other,"POST",path,pay,404);
        call(founder,"POST",path,pay,400);
        jdbc.update("UPDATE crm_orders SET total_cents=2000,cashback_cents=1500 WHERE customer_id=? AND product='MEMBERSHIP'",customer);

        call(founder,"POST",path,pay,200);
        call(founder,"POST",path,pay,400);
        var send=Map.of("orderId",id,"stage","寄件","happened",day+"T12:00:00","detail","顺丰","reference","SF000777");
        call(founder,"POST",path,send,400);
        call(founder,"POST",path,Map.of("orderId",id,"stage","领货","happened",day+"T11:00:00","detail","Warehouse","units",1),200);
        call(founder,"POST",path,send,200);
        assertThat(call(founder,"GET","/mall/records/"+customer,null,200).path("entries").size()).isEqualTo(3);
        call(founder,"POST",path,Map.of("orderId",id,"stage","签收","happened",day+"T13:00:00","detail","公司前台"),200);
        assertThat(call(founder,"GET","/mall/records/"+customer,null,200).path("entries").size()).isEqualTo(4);
        call(other,"GET","/mall/records/export",null,403);
        for(var result:call(founder,"GET","/mall/records/export",null,200)){
            var cells=result.path("cells");
            if(!cells.get(7).asText().equals("dispatch77")) continue;
            assertThat(cells.size()).isEqualTo(20);
            assertThat(result.path("reimport").get(1).asText()).isEqualTo("member77");
            assertThat(result.path("reimport").get(3).asText()).isEqualTo(day.toString());
            assertThat(result.path("missing").size()).isZero();
            assertThat(cells.get(13).asText()).isEqualTo("SF000777");
            assertThat(cells.get(4).asText()).isEqualTo("5.00");
            jdbc.update("UPDATE crm_orders SET refunded_cents=5000,last_refund_on=? WHERE id=?",day,id);
            call(founder,"POST","/mall/records/reversal",Map.of("orderId",id,"cents",600),400);
            call(founder,"POST","/mall/records/reversal",Map.of("orderId",id,"cents",250),200);
            var summary=call(founder,"GET","/mall/records/"+customer,null,200);
            assertThat(summary.path("saved").asLong()).isEqualTo(250);
            assertThat(summary.path("availableCashbackCents").asLong()).isEqualTo(750);
            jdbc.update("UPDATE crm_orders SET refunded_cents=total_cents WHERE id=?",id);
            assertThat(call(founder,"GET","/mall/records/"+customer,null,200).path("saved").asLong()).isZero();
            assertThat(call(founder,"GET","/mall/records/"+customer,null,200).path("availableCashbackCents").asLong()).isEqualTo(1500);
            return;
        }
        throw new AssertionError("missing export");
    }

    @Test void onboardingRollsBackInvalidContractAndRestrictsAccess() throws Exception {
        var admin=user("archive-admin",Role.ADMIN,null);
        var staff=user("archive-staff",Role.STAFF,null);
        var payload=json.writeValueAsBytes(Map.of("username","newhire","role","FOUNDER","displayName","Lin",
            "phone","13900003991","idCard","11010519491231002X","password","entry123"));
        for(int statusCode:new int[]{403,400,201}) {
            mvc.perform(multipart("/api/v1/admin/users/onboard")
                .file(new MockMultipartFile("account","account.json","application/json",payload))
                .file(new MockMultipartFile("file","offer.pdf","application/pdf","%PDF-1.7".getBytes()))
                .param("title","Contract").param("signedOn","2026-01-01").param("startOn","2026-01-02")
                .param("endOn",statusCode==400?"2025-01-01":"2027-01-01")
                .header("Authorization",token(statusCode==403?staff:admin))).andExpect(status().is(statusCode));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm_contracts c JOIN users u ON u.id=c.user_id WHERE u.username='newhire' AND c.signed_on='2026-01-01'",Integer.class)).isOne();
    }
    @Test void shopSyncReplaysWithoutDuplicatePayments() throws Exception {
        var admin=user("sync-admin",Role.ADMIN,null);
        var op=user("sync-owner",Role.FOUNDER,null);
        var day=LocalDate.now(ZONE).minusDays(2);
        var row=new HashMap<String,Object>(Map.of("orderNumber","sync077","memberNumber","syncuser","name","Sync",
            "phone","13900002871","ownerId",op.getId(),"orderedAt",day+"T08:00:00","paidOn",day.toString(),
            "amount","80.00","orderAmount","80.00","productDescription","Tea"));
        String url="/admin/shop-sync";
        crm(op,"POST",url,row,403);
        grants(admin,op,"SHOP_IMPORT");
        for(int i=0;i<2;i++) assertThat(crm(op,"POST",url,row,200).path("committed").asBoolean()).isTrue();
        row.put("refundAmount","20.00");row.put("refundedOn",day.toString());
        assertThat(crm(op,"POST",url,row,200).path("committed").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM crm_cash c JOIN crm_orders o ON c.order_id=o.id WHERE o.external_number='sync077'",Integer.class)).isEqualTo(2);
    }
    @Test void companyPhonesAndPersonalDetailsAreValidatedOnCreateAndEdit() throws Exception {
        var founder=user("detail-validator",Role.FOUNDER,null);
        var c=crm(founder,"POST","/customers",company("陆桥科技"," 01234567 "),201);
        assertThat(c.path("phone").asText()).isEqualTo("01234567");
        var path="/customers/"+c.path("id").asLong();
        crm(founder,"PUT",path,company("陆桥科技","010-87654321"),200);
        for(String invalid:List.of("12345","1380000000","01234567","+86-12345"))
            crm(founder,"POST","/customers",Map.of("kind","PERSON","name","林初","phone",invalid),400);
        for(String email:List.of("bad@","foo..bar@example.com","abc@-foo.cn","foo@bar")) {
            var input=new HashMap<>(company("陆桥科技","010-87654321"));input.put("email",email);
            crm(founder,"PUT",path,input,400);
        }
        assertThat(crm(founder,"GET",path,null,200).at("/customer/phone").asText()).isEqualTo("010-87654321");
        crm(founder,"POST","/customers",Map.of("kind","PERSON","name","林初","idNumber","123"),400);
    }

    @Test void departurePreservesEmploymentAndBlocksReusingOldSessions() throws Exception {
        var admin=user("depart-admin",Role.ADMIN,null);
        var boss=user("depart-boss",Role.FOUNDER,null);
        var employee=user("depart-staff",Role.STAFF,boss);
        var path="/admin/users/"+employee.getId();
        call(boss,"POST",path+"/offboard",null,403);
        call(admin,"POST","/admin/users/"+boss.getId()+"/offboard",null,409);
        var result=call(admin,"POST",path+"/offboard",null,200);
        assertThat(result.path("disabled").asBoolean()).isTrue();
        assertThat(result.path("leftOn").asText()).isEqualTo(LocalDate.now(ZONE).toString());
        call(employee,"GET","/users/me",null,401);
        call(admin,"POST",path+"/offboard",null,409);
        call(admin,"PATCH",path,Map.of("disabled",false),409);
        assertThat(users.findById(employee.getId())).isPresent();
    }
    @Test void personnelFilesKeepVerifiedEmailAndRespectDeparture() throws Exception {
        var admin=user("hr-test-admin",Role.ADMIN,null);
        var hr=user("hr-test-officer",Role.STAFF,null);
        var employee=user("hr-test-employee",Role.STAFF,null);
        grants(admin,hr,"CONTRACTS");
        var path="/admin/staff/"+employee.getId();
        crm(employee,"GET","/admin/staff",null,403);
        crm(hr,"PUT",path,Map.of("jobTitle","运营","email","abc@"),400);
        crm(hr,"PUT",path,Map.of("jobTitle","运营","email"," hr@example.org "),204);
        crm(hr,"PUT",path,Map.of("jobTitle","运营专员"),204);
        var staff=crm(hr,"GET","/admin/staff",null,200);
        assertThat(staff.findValuesAsText("email")).contains("hr@example.org");
        call(admin,"POST","/admin/users/"+employee.getId()+"/offboard",null,200);
        crm(hr,"PUT",path,Map.of("jobTitle","财务"),409);
    }
}
