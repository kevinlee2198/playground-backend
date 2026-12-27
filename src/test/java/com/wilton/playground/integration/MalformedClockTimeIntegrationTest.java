package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;

class MalformedClockTimeIntegrationTest extends AbstractErrorIntegrationTest {

    private static final String WRITTEN_IN_THE_QUERY = """
            mutation {
              createGame(input: { tennis: {
                requestId: "%s", localStart: "%s", timeZone: "UTC", metadata: { format: SINGLES }
              } }) { __typename }
            }
            """;
    private static final String IN_A_VARIABLE = """
            mutation($localStart: LocalDateTime!) {
              createGame(input: { tennis: {
                requestId: "%s", localStart: $localStart, timeZone: "UTC", metadata: { format: SINGLES }
              } }) { __typename }
            }
            """;

    @ParameterizedTest
    @ValueSource(strings = {"soon", "2026-07-04T19:00:00Z", "+999999999-12-31T23:59:59"})
    void aMalformedClockTime_isABadRequest_andNotLogged(String typed, CapturedOutput output) {
        Answer written = post(WRITTEN_IN_THE_QUERY.formatted(UUID.randomUUID(), typed));
        Answer variable = post(IN_A_VARIABLE.formatted(UUID.randomUUID()), Map.of("localStart", typed));

        assertBadRequest(written, typed);
        assertBadRequest(variable, typed);
        assertThat(output.getAll()).doesNotContain(typed, " ERROR ", "Failure at ");
    }

    @Test
    void aClockTime_isAccepted() {
        String typename = postSignedIn(WRITTEN_IN_THE_QUERY.formatted(UUID.randomUUID(), "2026-07-04T19:00"))
                .body()
                .at("/data/createGame/__typename")
                .asString();

        assertThat(typename).isEqualTo("CreateGameResponse");
    }

    private static void assertBadRequest(Answer answer, String typed) {
        assertGeneralError(onlyError(answer.body().path("errors")), "BAD_REQUEST");
        assertThat(answer.body().toString()).doesNotContain(typed);
    }
}
