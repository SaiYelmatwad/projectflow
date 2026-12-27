package com.projectflow.auth;

import com.projectflow.common.ApiException;
import com.projectflow.config.AppProperties;
import com.projectflow.config.SecurityConfig;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    public record Tokens(String accessToken, String refreshToken) {}
    private record Account(UUID id, String hash, boolean enabled) {}
    private record Rotated(UUID userId, UUID familyId) {}

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final AppProperties props;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(JdbcClient jdbc, PasswordEncoder passwords, JwtEncoder jwt, AppProperties props) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.jwt = jwt;
        this.props = props;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Tokens register(String email, String password, String displayName) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw ApiException.badRequest("Password is too long");
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO users (id, email, password_hash, display_name) VALUES (:id, :email, :hash, :name)")
                .param("id", id).param("email", email.trim().toLowerCase())
                .param("hash", passwords.encode(password)).param("name", displayName)
                .update();
        return issue(id, UUID.randomUUID());
    }

    @Transactional
    public Tokens login(String email, String password) {
        Account account = jdbc.sql("SELECT id, password_hash, enabled FROM users WHERE lower(email) = lower(:email)")
                .param("email", email.trim())
                .query((rs, n) -> new Account(rs.getObject("id", UUID.class), rs.getString("password_hash"),
                        rs.getBoolean("enabled")))
                .optional().orElse(null);
        // Always run one hash comparison so timing does not reveal which emails exist.
        boolean matches = password.getBytes(StandardCharsets.UTF_8).length <= 72
                && passwords.matches(password, account == null ? dummyHash : account.hash());
        if (account == null || !matches || !account.enabled()) {
            throw ApiException.unauthorized("Invalid credentials");
        }
        return issue(account.id(), UUID.randomUUID());
    }

    /** noRollbackFor: revoking a reused family must commit even though the request fails. */
    @Transactional(noRollbackFor = ApiException.class)
    public Tokens refresh(String token) {
        String hash = sha256(token);
        Rotated rotated = jdbc.sql("""
                        UPDATE refresh_tokens t SET revoked_at = now()
                        FROM users u
                        WHERE t.token_hash = :hash AND t.revoked_at IS NULL AND t.expires_at > now()
                          AND u.id = t.user_id AND u.enabled
                        RETURNING t.user_id, t.family_id""")
                .param("hash", hash)
                .query((rs, n) -> new Rotated(rs.getObject("user_id", UUID.class),
                        rs.getObject("family_id", UUID.class)))
                .optional().orElse(null);
        if (rotated == null) {
            revokeFamily(hash);
            throw ApiException.unauthorized("Invalid refresh token");
        }
        return issue(rotated.userId(), rotated.familyId());
    }

    @Transactional
    public void logout(String token) {
        revokeFamily(sha256(token));
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    public void purgeExpired() {
        jdbc.sql("DELETE FROM refresh_tokens WHERE expires_at < now()").update();
    }

    private void revokeFamily(String hash) {
        jdbc.sql("""
                UPDATE refresh_tokens SET revoked_at = now()
                WHERE revoked_at IS NULL
                  AND family_id = (SELECT family_id FROM refresh_tokens WHERE token_hash = :hash)""")
                .param("hash", hash).update();
    }

    private Tokens issue(UUID userId, UUID familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("""
                        INSERT INTO refresh_tokens (user_id, family_id, token_hash, expires_at)
                        VALUES (:user, :family, :hash, now() + make_interval(secs => :secs))""")
                .param("user", userId).param("family", familyId).param("hash", sha256(refresh))
                .param("secs", props.jwt().refreshTtl().toSeconds())
                .update();
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(SecurityConfig.ISSUER).subject(userId.toString())
                .issuedAt(now).expiresAt(now.plus(props.jwt().accessTtl()))
                .build();
        String access = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Tokens(access, refresh);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
