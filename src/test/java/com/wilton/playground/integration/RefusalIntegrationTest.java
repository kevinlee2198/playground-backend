package com.wilton.playground.integration;

import static com.wilton.playground.integration.errors.ProbeConfiguration.MARKER;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.user.repository.PlaygroundUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

class RefusalIntegrationTest extends AbstractErrorIntegrationTest {

    @Autowired
    private PlaygroundUserRepository userRepository;

    @AfterEach
    void noTextOfAnExceptionIsInTheLog(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain(MARKER);
    }

    @Test
    void aRefusalAfterAWrite_leavesNothingBehind() {
        JsonNode body = postSignedIn(probeAction("REFUSED_AFTER_A_WRITE")).body();

        assertRefused(body);
        assertThat(userRepository.findByKeycloakSub(MARKER)).isEmpty();
    }

    @Test
    void aRefusalInATransactionalMutation_leavesNothingBehind() {
        JsonNode body = postSignedIn("""
                mutation {
                  probeAction: probeTransactionalAction { __typename ... on RefusedError { message reference } }
                }
                """).body();

        assertRefused(body);
        assertThat(userRepository.findByKeycloakSub(MARKER)).isEmpty();
    }

    @Test
    void withoutASession_theAnswerIsStillSignInRequired(CapturedOutput output) {
        JsonNode body = post(probeAction("REFUSED")).body();

        assertGeneralError(onlyError(body.path("errors")), "UNAUTHORIZED");
        assertThat(output.getAll()).doesNotContain("Refused Mutation.");
    }

    @ParameterizedTest
    @CsvSource({
        "REFUSED, RefusedError, ProbeRefusedException",
        "NOT_FOUND, RefusedError, ResourceNotFoundException",
        "ACCESS_DENIED, RefusedError, AccessDeniedException",
        "INPUT, InputError, ProbeInputException",
        "RATE_LIMITED, RateLimitedError, RateLimitedException"
    })
    void eachMappedFailure_isItsMember(String failure, String member, String exception, CapturedOutput output) {
        JsonNode body = postSignedIn("""
                mutation {
                  probeAction(failure: %s) {
                    __typename
                    ... on RefusedError { reference }
                    ... on InputError { reference }
                    ... on RateLimitedError { reference }
                  }
                }
                """.formatted(failure)).body();

        assertThat(body.has("errors")).as(body.toString()).isFalse();
        JsonNode answer = body.path("data").path("probeAction");
        assertThat(answer.path("__typename").asString()).isEqualTo(member);
        assertThat(answer.path("reference").asString()).hasSize(36);
        assertThat(body.toString()).doesNotContain(MARKER);
        assertThat(output.getAll())
                .containsOnlyOnce("Refused Mutation.probeAction: " + exception + " at ProbeController.fail, reference "
                        + answer.path("reference").asString());
    }

    @Test
    void aRefusedResolveUrl_isLoggedAsAQuery(CapturedOutput output) {
        JsonNode body = postSignedIn("""
                {
                  resolveUrl(input: { gameId: 999999999, url: "https://example.com/%s" }) {
                    __typename
                    ... on RefusedError { reference }
                  }
                }
                """.formatted(MARKER)).body();

        assertThat(body.has("errors")).as(body.toString()).isFalse();
        JsonNode answer = body.path("data").path("resolveUrl");
        assertThat(answer.path("__typename").asString()).isEqualTo("RefusedError");
        assertThat(output.getAll())
                .containsOnlyOnce("Refused Query.resolveUrl: ResourceNotFoundException at GameMediaServiceImpl.")
                .containsOnlyOnce("reference " + answer.path("reference").asString())
                .doesNotContain("Refused Mutation.");
    }

    @Test
    void resolveUrlWithoutASession_isStillSignInRequired(CapturedOutput output) {
        JsonNode body = post("""
                { resolveUrl(input: { gameId: 999999999, url: "https://example.com" }) { __typename } }
                """).body();

        assertGeneralError(onlyError(body.path("errors")), "UNAUTHORIZED");
        assertThat(output.getAll()).doesNotContain("Refused Query.");
    }

    @ParameterizedTest
    @CsvSource({"BROKEN_CONSTRAINT, BAD_REQUEST", "ILLEGAL_ARGUMENT, BAD_REQUEST", "ILLEGAL_STATE, INTERNAL_ERROR"})
    void anythingElse_staysAnError(String failure, String classification, CapturedOutput output) {
        JsonNode body = postSignedIn(probeAction(failure)).body();

        assertGeneralError(onlyError(body.path("errors")), classification);
        assertThat(body.toString()).doesNotContain(MARKER);
        assertThat(output.getAll()).doesNotContain("Refused Mutation.");
    }

    private static String probeAction(String failure) {
        return "mutation { probeAction(failure: %s) { __typename ... on RefusedError { message reference } } }"
                .formatted(failure);
    }

    private static void assertRefused(JsonNode body) {
        assertThat(body.has("errors")).as(body.toString()).isFalse();
        JsonNode answer = body.path("data").path("probeAction");
        assertThat(answer.path("__typename").asString()).isEqualTo("RefusedError");
        assertThat(answer.path("message").asString()).isEqualTo("This can't be done now");
        assertThat(answer.path("reference").asString()).hasSize(36);
        assertThat(body.toString()).doesNotContain(MARKER);
    }
}
