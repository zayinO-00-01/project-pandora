package com.projectpandora.api.security;

import com.projectpandora.api.user.LoginClient;
import com.projectpandora.api.user.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JwtService {

    private final SecretKey key;
    private final long expireHours;

    public JwtService(
            @Value("${pandora.jwt.secret}") String secret,
            @Value("${pandora.jwt.expire-hours}") long expireHours) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireHours = expireHours;
    }

    public String createToken(Long userId, String username, Role role) {
        return createToken(userId,username,role,0);
    }

    public String createToken(Long userId,String username,Role role,int version) {
        return createToken(userId,username,role,version,LoginClient.ANDROID,0);
    }

    public String createToken(Long userId, String username, Role role, int version, LoginClient client, long session) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role.name())
                .claim("ver",version)
                .claim("client",client.name())
                .claim("session",session)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expireHours, ChronoUnit.HOURS)))
                .signWith(key)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }
}
