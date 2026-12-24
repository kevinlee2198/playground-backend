package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

class ErrorReferenceIntegrationTest extends AbstractErrorIntegrationTest {

    private static final String REFUSED = "{ me { id } }";
    private static final String REFUSED_TWICE = "{ first: me { id } second: me { id } }";

    @Test
    void twoHttpRequests_carryTwoReferences() {
        assertThat(onlyReference(post(REFUSED).body()))
                .isNotEqualTo(onlyReference(post(REFUSED).body()));
    }

    @Test
    void everyErrorOfOneAnswer_carriesTheSameReference() {
        JsonNode body = post(REFUSED_TWICE).body();

        assertThat(body.path("errors")).hasSize(2);
        assertThat(references(body)).doesNotContain("").hasSize(1);
    }

    @Test
    void twoOperationsOnOneSocket_carryTwoReferences() {
        try (GraphQlSocket socket = connect()) {
            String first = onlyReference(socket.ask(REFUSED).path("payload"));
            socket.next();
            String second = onlyReference(socket.ask(REFUSED).path("payload"));

            assertThat(first).isNotEqualTo(second);
        }
    }

    @Test
    void theLogOfAFailingRequest_carriesTheReferenceTheCallerGot(CapturedOutput output) {
        assertDenialIsLoggedUnder(onlyReference(post(REFUSED).body()), output);

        try (GraphQlSocket socket = connect()) {
            assertDenialIsLoggedUnder(onlyReference(socket.ask(REFUSED).path("payload")), output);
            socket.next();
            assertDenialIsLoggedUnder(onlyReference(socket.ask(REFUSED).path("payload")), output);
        }
    }

    private static void assertDenialIsLoggedUnder(String reference, CapturedOutput output) {
        assertThat(output.getAll().lines())
                .filteredOn(line -> line.contains("GraphQLExceptionAdvice"))
                .last()
                .asString()
                .contains("[rid:" + reference + "]");
    }

    private static String onlyReference(JsonNode body) {
        assertThat(references(body)).hasSize(1).first().asString().hasSize(36);
        return references(body).getFirst();
    }

    private static List<String> references(JsonNode body) {
        return body.path("errors")
                .valueStream()
                .map(error -> error.path("extensions").path("reference").asString(""))
                .distinct()
                .toList();
    }
}
