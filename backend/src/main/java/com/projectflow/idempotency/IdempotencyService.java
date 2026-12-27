package com.projectflow.idempotency;

import com.projectflow.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The key row and the business write share one transaction: either both commit or neither does.
 * A concurrent duplicate blocks on the primary key until the first request finishes.
 */
@Service
public class IdempotencyService {
    public record Result<T>(int status, T body, boolean replayed) {}
    private record Stored(String hash, int status, String body) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;

    public IdempotencyService(JdbcClient jdbc, JsonMapper json, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
    }

    public <T> Result<T> execute(UUID userId, String key, String operation, Object request,
                                 Class<T> type, int status, Supplier<T> work) {
        if (key.length() < 8 || key.length() > 128) {
            throw ApiException.badRequest("Idempotency-Key must be 8 to 128 characters");
        }
        String hash = sha256(operation + "\n" + json.writeValueAsString(request));
        return tx.execute(state -> {
            jdbc.sql("DELETE FROM idempotency_keys WHERE user_id = :u AND idem_key = :k AND expires_at < now()")
                    .param("u", userId).param("k", key).update();
            int claimed = jdbc.sql("""
                            INSERT INTO idempotency_keys (user_id, idem_key, request_hash, expires_at)
                            VALUES (:u, :k, :h, now() + interval '24 hours')
                            ON CONFLICT DO NOTHING""")
                    .param("u", userId).param("k", key).param("h", hash).update();
            if (claimed == 0) return replay(userId, key, hash, type);

            T body = work.get();
            jdbc.sql("""
                            UPDATE idempotency_keys SET response_status = :s, response_body = CAST(:b AS jsonb)
                            WHERE user_id = :u AND idem_key = :k""")
                    .param("s", status).param("b", json.writeValueAsString(body))
                    .param("u", userId).param("k", key).update();
            return new Result<>(status, body, false);
        });
    }

    private <T> Result<T> replay(UUID userId, String key, String hash, Class<T> type) {
        Stored stored = jdbc.sql("""
                        SELECT request_hash, response_status, response_body::text AS body
                        FROM idempotency_keys WHERE user_id = :u AND idem_key = :k""")
                .param("u", userId).param("k", key)
                .query((rs, n) -> new Stored(rs.getString("request_hash"), rs.getInt("response_status"),
                        rs.getString("body")))
                .single();
        if (!stored.hash().equals(hash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "Idempotency-Key was already used for a different request");
        }
        return new Result<>(stored.status(), json.readValue(stored.body(), type), true);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    public void purgeExpired() {
        jdbc.sql("DELETE FROM idempotency_keys WHERE expires_at < now()").update();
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
