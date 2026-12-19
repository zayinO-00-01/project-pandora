package com.projectpandora.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.common.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

@Component
public class JsonAuthEntryPoint implements AuthenticationEntryPoint {

    static final String REPLACED = "SESSION_REPLACED";
    private final ObjectMapper objectMapper;

    public JsonAuthEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException)
            throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        boolean replaced = Boolean.TRUE.equals(request.getAttribute(REPLACED));
        objectMapper.writeValue(
                response.getOutputStream(),
                ApiError.of(401, replaced ? REPLACED : "Unauthorized",
                        replaced ? "您的账号已在其他设备登录，请重新登录。" : "未登录", request.getRequestURI()));
    }
}
