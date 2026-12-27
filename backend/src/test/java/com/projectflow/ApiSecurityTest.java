package com.projectflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;

/** Real HTTP through the security filter chain and method security. */
class ApiSecurityTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private String owner;
    private String viewer;
    private String workspaceId;
    private String workflowId;

    @BeforeEach
    void setUp() throws Exception {
        owner = register(UUID.randomUUID() + "@example.com");
        String viewerEmail = UUID.randomUUID() + "@example.com";
        viewer = register(viewerEmail);
        workspaceId = id(send("POST", "/api/workspaces", owner, "{\"name\":\"ws\"}", null));
        assertThat(send("PUT", "/api/workspaces/" + workspaceId + "/members", owner,
                "{\"email\":\"%s\",\"role\":\"VIEWER\"}".formatted(viewerEmail), null).statusCode()).isEqualTo(204);
        workflowId = id(send("POST", "/api/workspaces/" + workspaceId + "/workflows", owner,
                "{\"name\":\"wf\"}", null));
    }

    @Test
    void viewerCanReadButEveryMutationIsForbidden() throws Exception {
        String workflow = "/api/workflows/" + workflowId;
        assertThat(send("GET", workflow, viewer, null, null).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/workspaces/" + workspaceId + "/workflows", viewer,
                "{\"name\":\"x\"}", null).statusCode()).isEqualTo(403);
        assertThat(send("POST", workflow + "/tasks", viewer, "{\"title\":\"x\",\"priority\":0}",
                UUID.randomUUID().toString()).statusCode()).isEqualTo(403);
        assertThat(send("POST", workflow + "/status", viewer, "{\"target\":\"ACTIVE\",\"version\":0}", null)
                .statusCode()).isEqualTo(403);
        assertThat(send("GET", "/api/workspaces/" + workspaceId + "/audit", viewer, null, null)
                .statusCode()).isEqualTo(403);
    }

    @Test
    void outsidersAndBadTokensAreRejected() throws Exception {
        String path = "/api/workflows/" + workflowId;
        String outsider = register(UUID.randomUUID() + "@example.com");
        assertThat(send("GET", path, outsider, null, null).statusCode()).isEqualTo(404);
        assertThat(send("GET", path, null, null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", path, owner + "tampered", null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void retriedTaskCreationIsReplayed() throws Exception {
        String path = "/api/workflows/" + workflowId + "/tasks";
        String key = UUID.randomUUID().toString();
        String body = "{\"title\":\"build\",\"priority\":0}";

        var first = send("POST", path, owner, body, key);
        var retry = send("POST", path, owner, body, key);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(retry.statusCode()).isEqualTo(201);
        assertThat(retry.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(id(retry)).isEqualTo(id(first));
        assertThat(send("POST", path, owner, "{\"title\":\"other\",\"priority\":0}", key).statusCode())
                .isEqualTo(422);
        assertThat(send("POST", path, owner, body, null).statusCode()).isEqualTo(400);
    }

    private String register(String email) throws Exception {
        var response = send("POST", "/api/auth/register", null,
                "{\"email\":\"%s\",\"password\":\"correct-horse-battery\",\"displayName\":\"T\"}".formatted(email), null);
        return (String) json.readValue(response.body(), Map.class).get("accessToken");
    }

    private String id(HttpResponse<String> response) {
        return (String) json.readValue(response.body(), Map.class).get("id");
    }

    private HttpResponse<String> send(String method, String path, String token, String body, String key)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) request.header("Idempotency-Key", key);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
