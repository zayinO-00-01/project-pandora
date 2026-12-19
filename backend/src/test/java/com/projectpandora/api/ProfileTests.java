package com.projectpandora.api;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class ProfileTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json;
    String login(String password) throws Exception {
        var response=mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("username","staff","password",password))))
            .andExpect(status().isOk()).andReturn();
        return "Bearer "+json.readTree(response.getResponse().getContentAsString()).get("token").asText();
    }
    String loginClient(String client) throws Exception {
        var result = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username","staff","password","demo1234","client",client))))
            .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }
    @Test void newestLoginWinsOnlyOnSameClient() throws Exception {
        String oldPhone = login("demo1234"), oldWeb = loginClient("WEB");
        mvc.perform(get("/api/v1/profile").header("Authorization",oldPhone)).andExpect(status().isOk());
        String phone = loginClient("ANDROID");
        mvc.perform(get("/api/v1/profile").header("Authorization",oldPhone)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("SESSION_REPLACED"));
        mvc.perform(get("/api/v1/profile").header("Authorization",oldWeb)).andExpect(status().isOk());
        String web = loginClient("WEB");
        mvc.perform(get("/api/v1/profile").header("Authorization",oldWeb)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("SESSION_REPLACED"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"staff\",\"password\":\"wrong\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/profile").header("Authorization",phone)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/profile").header("Authorization",web)).andExpect(status().isOk());
    }
    @Test void disabledAccountCannotReuseEitherLoginAfterReactivation() throws Exception {
        String phone=login("demo1234"), web=loginClient("WEB");
        var admin = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"admin\",\"password\":\"demo1234\",\"client\":\"WEB\"}")).andExpect(status().isOk()).andReturn();
        String auth = "Bearer " + json.readTree(admin.getResponse().getContentAsString()).get("token").asText();
        var profile = mvc.perform(get("/api/v1/profile").header("Authorization",phone)).andExpect(status().isOk()).andReturn();
        long id=json.readTree(profile.getResponse().getContentAsString()).get("id").asLong();
        for(boolean disabled : new boolean[]{true,false}) {
            mvc.perform(patch("/api/v1/admin/users/"+id).header("Authorization",auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"disabled\":"+disabled+"}")).andExpect(status().isOk());
            for(String token : new String[]{phone,web})
                mvc.perform(get("/api/v1/profile").header("Authorization",token)).andExpect(status().isUnauthorized());
        }
    }
    @Test void passwordRequiresCurrentSecretAndRevokesExistingSessions() throws Exception {
        String web=loginClient("WEB");
        String token=login("demo1234");
        mvc.perform(put("/api/v1/profile/password").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"wrong\",\"newPassword\":\"new-password-123\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/profile/password").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"demo1234\",\"newPassword\":\"new-password-123\"}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/profile").header("Authorization",token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/profile").header("Authorization",web)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/profile").header("Authorization",login("new-password-123"))).andExpect(status().isOk()).andExpect(jsonPath("$.username").value("staff"));
    }
    @Test void avatarValidatesImageContentAndSupportsRemoval() throws Exception {
        String token=login("demo1234");
        for(String bad:new String[]{"data:image/svg+xml;base64,PHN2Zz4=","data:image/png;base64,aGVsbG8="})
            mvc.perform(put("/api/v1/profile/avatar").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("avatarData",bad)))).andExpect(status().isBadRequest());
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",bytes);
        String data="data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
        mvc.perform(put("/api/v1/profile/avatar").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("avatarData",data)))).andExpect(status().isOk()).andExpect(jsonPath("$.avatarData").value(data));
        mvc.perform(put("/api/v1/profile/avatar").header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content("{\"avatarData\":\"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.avatarData").isEmpty());
    }
}
