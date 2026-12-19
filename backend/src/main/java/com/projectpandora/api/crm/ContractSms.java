package com.projectpandora.api.crm;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ContractSms {
    @Value("${pandora.sms.endpoint:}") private String endpoint;
    @Value("${pandora.sms.token:}") private String token;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    public boolean send(String key,String phone,LocalDate date,int days) {
        if(!endpoint.startsWith("https://") || token.isBlank()) return false;
        try {
            var body=new ObjectMapper().writeValueAsString(Map.of("phone",phone,"endOn",date.toString(),"days",days,
                "text","您的劳动合同将于"+date+"到期，距到期还有"+days+"天。如需办理续签，请联系人事部。"));
            var request=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(5))
                .header("Content-Type","application/json").header("Authorization","Bearer "+token)
                .header("Idempotency-Key",key).POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode()/100==2;
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch(java.io.IOException | IllegalArgumentException e) {
            return false;
        }
        return false;
    }
}
