package com.projectpandora.api.auth;

import com.projectpandora.api.user.LoginClient;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank String username, @NotBlank String password, LoginClient client) {
    public LoginRequest {
        // Android releases before 0.10.63 do not send a client type.
        if (client == null) client = LoginClient.ANDROID;
    }
}
