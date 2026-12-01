package com.projectpandora.api;
import com.fasterxml.jackson.databind.*;
import com.projectpandora.api.business.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.MediaType;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class BusinessRecordTests {
 @Autowired org.springframework.test.web.servlet.MockMvc mvc; @Autowired ObjectMapper json; @Autowired EntityManager em;
 String token(String user)throws Exception{return TaskPolicyTestSupport.token(mvc,json,user);}
 JsonNode create(String user,String kind,String request)throws Exception {
  var body=json.writeValueAsString(Map.of("requestId",request,"kind",kind,"title","保存业务记录","detail","客户资料","activityDate","2026-12-01"));
  return json.readTree(mvc.perform(post("/api/v1/business").header("Authorization",token(user)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
 }
 @Test void recordsPersistAndStaffCannotReadOrConfirmManagerData()throws Exception {
  var manager=create("team_lead","service","manager-service");var own=create("staff","activity","staff-activity");em.flush();em.clear();
  var staff=json.readTree(mvc.perform(get("/api/v1/business").header("Authorization",token("staff"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  assertThat(staff.findValues("id").stream().map(JsonNode::asLong).toList()).contains(own.get("id").asLong()).doesNotContain(manager.get("id").asLong());
  var supervisor=json.readTree(mvc.perform(get("/api/v1/business").header("Authorization",token("team_lead"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  assertThat(supervisor.findValues("id").stream().map(JsonNode::asLong).toList()).contains(own.get("id").asLong());
  mvc.perform(post("/api/v1/business/"+manager.get("id")+"/confirm").header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content("{\"baseRevision\":0}")).andExpect(status().isForbidden());
 }
 @Test void confirmationIsStoredAndStaleWriteRejected()throws Exception {
  var record=create("staff","service","confirm");long id=record.get("id").asLong();
  mvc.perform(post("/api/v1/business/"+id+"/confirm").header("Authorization",token("team_lead")).contentType(MediaType.APPLICATION_JSON).content("{\"baseRevision\":0}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("confirmed")).andExpect(jsonPath("$.confirmedBy").isNumber());
  em.flush();em.clear();
  mvc.perform(post("/api/v1/business/"+id+"/confirm").header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content("{\"baseRevision\":0}")).andExpect(status().isConflict());
  mvc.perform(get("/api/v1/business").header("Authorization",token("staff"))).andExpect(jsonPath("$[0].status").value("confirmed"));
 }
 @Test void retriesDoNotDuplicateActivitiesAndInvalidRequestsFail()throws Exception {
  var first=create("staff","activity","retry");
  var body=json.writeValueAsString(Map.of("requestId","retry","kind","activity","title","保存业务记录","detail","客户资料","activityDate","2026-12-01"));
  mvc.perform(post("/api/v1/business").header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first.get("id").asLong()));
  mvc.perform(post("/api/v1/business").header("Authorization",token("staff")).contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"bad\",\"kind\":\"activity\",\"title\":\"No date\"}")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/v1/business")).andExpect(status().isUnauthorized());
 }
}
