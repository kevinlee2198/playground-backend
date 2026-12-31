package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.errors.ProbeConfiguration;
import com.wilton.playground.integration.errors.ProbeStep;
import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CerbosException;
import dev.cerbos.sdk.builders.Principal;
import dev.cerbos.sdk.builders.Resource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(OutputCaptureExtension.class)
@Import(ProbeConfiguration.class)
@TestPropertySource(properties = "spring.graphql.schema.additional-files=classpath:errors/probe.graphqls")
abstract class AbstractErrorIntegrationTest extends AbstractIntegrationTest {

    private static final String SIGNED_IN = "error-caller";
    private static final Map<String, String> TEXTS = Map.of(
            "BAD_REQUEST", "Request not accepted",
            "UNAUTHORIZED", "Sign-in required",
            "FORBIDDEN", "Not allowed",
            "NOT_FOUND", "Not found",
            "UNAVAILABLE", "Temporarily unavailable",
            "INTERNAL_ERROR", "Something went wrong");

    @LocalServerPort
    private int serverPort;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    private CerbosBlockingClient cerbos;

    @Autowired
    private ProbeStep probeStep;

    private HttpClient client;

    @BeforeEach
    void openClient() {
        client = HttpClient.newHttpClient();
    }

    @BeforeEach
    void awaitAnAnswerOfTheAuthorisationServiceWithinItsDeadline() {
        Awaitility.await()
                .ignoreExceptionsInstanceOf(CerbosException.class)
                .until(() -> cerbos.check(Principal.newInstance("1", "user"), Resource.newInstance("game", "1"), "read")
                        != null);
    }

    @AfterEach
    void closeClient() {
        client.shutdownNow();
    }

    record Answer(int status, JsonNode body) {}

    protected Answer post(String document) {
        return post(document, Map.of());
    }

    protected Answer post(String document, Map<String, Object> variables) {
        return send(request(document, variables));
    }

    protected Answer postSignedIn(String document) {
        authenticatedTester(SIGNED_IN);
        return postAs(SIGNED_IN, document);
    }

    protected Answer postAs(String userId, String document) {
        return send(request(document, Map.of()).header("Authorization", "Bearer test-token-" + userId));
    }

    private HttpRequest.Builder request(String document, Map<String, Object> variables) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + "/graphql"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/graphql-response+json, application/problem+json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("query", document, "variables", variables))));
    }

    private Answer send(HttpRequest.Builder request) {
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Answer(response.statusCode(), json.readTree(response.body()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    protected void assertUnavailable(Runnable step) {
        probeStep.set(step);

        assertGeneralError(onlyError(post("{ probeStep }").body().path("errors")), "UNAVAILABLE");
    }

    protected static JsonNode onlyError(JsonNode errors) {
        assertThat(errors).hasSize(1);
        return errors.get(0);
    }

    protected static void assertGeneralError(JsonNode error, String classification) {
        assertThat(error.path("message").asString()).isEqualTo(TEXTS.get(classification));
        assertThat(error.path("extensions").propertyNames()).containsExactlyInAnyOrder("classification", "reference");
        assertThat(error.path("extensions").path("classification").asString()).isEqualTo(classification);
        assertThat(error.path("extensions").path("reference").asString()).hasSize(36);
    }

    protected GraphQlSocket connect() {
        return connect(Map.of());
    }

    protected GraphQlSocket connectAs(String userId) {
        return connect(Map.of("Authorization", "Bearer test-token-" + userId));
    }

    private GraphQlSocket connect(Map<String, Object> payload) {
        return GraphQlSocket.connect(client, URI.create("ws://localhost:" + serverPort + "/graphql"), json, payload);
    }
}
