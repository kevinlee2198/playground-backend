package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

class OpenAccountIntegrationTest extends AbstractErrorIntegrationTest {

    private static final String PERSON = "open-account-person";
    private static final String ADULT = "1990-05-15";
    private static final String MY_ACCOUNT = "{ myAccount { state } }";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aSignedInPerson_hasNoAccountUntilTheyAnswer_andThenHasOne() {
        testerWithoutAccount(PERSON);

        assertThat(stateOfMyAccount()).isEqualTo("NEEDS_BIRTH_DATE");
        assertGeneralError(onlyError(postAs(PERSON, "{ me { id } }").body().path("errors")), "UNAUTHORIZED");
        assertThat(accounts()).isZero();

        assertThat(stateAfterAnswering(ADULT)).isEqualTo("ACTIVE");

        assertThat(stateOfMyAccount()).isEqualTo("ACTIVE");
        String id = postAs(PERSON, "{ me { id } }").body().at("/data/me/id").asString();
        assertThat(jdbc.queryForList("select user_id from person where source is null", String.class))
                .containsExactly(id);
    }

    @Test
    void somebodyUnder18_getsNoAccount_andTheirFirstAnswerCounts() {
        testerWithoutAccount(PERSON);

        assertThat(stateAfterAnswering(aBirthDateOfATenYearOld())).isEqualTo("SIGN_IN_ENDED");
        assertThat(stateAfterAnswering(ADULT)).isEqualTo("SIGN_IN_ENDED");
        assertThat(stateAfterAnswering("3000-01-01")).isEqualTo("SIGN_IN_ENDED");

        assertThat(stateOfMyAccount()).isEqualTo("SIGN_IN_ENDED");
        assertThat(accounts()).isZero();
        assertThat(jdbc.queryForList("select keycloak_sub from sign_in_removal where removed_at is null", String.class))
                .containsExactly(PERSON);
    }

    @Test
    void neitherTheDateNorTheRefusal_isInTheLog(CapturedOutput output) {
        testerWithoutAccount(PERSON);
        String birthDate = aBirthDateOfATenYearOld();
        String before = output.getAll();

        assertThat(stateAfterAnswering(birthDate)).isEqualTo("SIGN_IN_ENDED");

        assertThat(output.getAll().substring(before.length()))
                .doesNotContain(birthDate, PERSON, "Refused", "openAccount", "SIGN_IN_ENDED");
    }

    @Test
    void whoHasAnAccount_keepsItAndItsBirthDate_whateverTheyAnswerLater() {
        testerWithoutAccount(PERSON);
        stateAfterAnswering(ADULT);

        assertThat(stateAfterAnswering(aBirthDateOfATenYearOld())).isEqualTo("ACTIVE");

        assertThat(jdbc.queryForList("select birth_date from playground_user", String.class))
                .containsExactly(ADULT);
        assertThat(jdbc.queryForObject("select count(*) from sign_in_removal", Long.class))
                .isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"3000-01-01", "1850-01-01"})
    void aDateNobodyAliveWasBornOn_canBeCorrected(String birthDate) {
        testerWithoutAccount(PERSON);

        assertThat(answer(birthDate).path("__typename").asString()).isEqualTo("InputError");
        assertThat(stateOfMyAccount()).isEqualTo("NEEDS_BIRTH_DATE");

        assertThat(stateAfterAnswering(ADULT)).isEqualTo("ACTIVE");
    }

    @Test
    void aVisitor_hasNoAccount_andIsAskedToSignIn() {
        JsonNode myAccount = post(MY_ACCOUNT).body();
        assertThat(myAccount.at("/data/myAccount").isNull()).isTrue();
        assertThat(myAccount.has("errors")).isFalse();

        assertGeneralError(onlyError(post(openAccount(ADULT)).body().path("errors")), "UNAUTHORIZED");
    }

    @Test
    void theStateOfAnAccount_isTheSameOverASocket() {
        authenticatedTester(PERSON);

        try (GraphQlSocket socket = connectAs(PERSON)) {
            assertThat(socket.ask(MY_ACCOUNT)
                            .at("/payload/data/myAccount/state")
                            .asString())
                    .isEqualTo("ACTIVE");
        }
    }

    private String stateOfMyAccount() {
        return postAs(PERSON, MY_ACCOUNT).body().at("/data/myAccount/state").asString();
    }

    private String stateAfterAnswering(String birthDate) {
        return answer(birthDate).at("/account/state").asString();
    }

    private JsonNode answer(String birthDate) {
        return postAs(PERSON, openAccount(birthDate)).body().at("/data/openAccount");
    }

    private static String openAccount(String birthDate) {
        return """
                mutation {
                  openAccount(input: { birthDate: "%s" }) {
                    __typename
                    ... on OpenAccountResponse { account { state } }
                  }
                }
                """.formatted(birthDate);
    }

    private static String aBirthDateOfATenYearOld() {
        return LocalDate.now(ZoneOffset.UTC).minusYears(10).toString();
    }

    private Long accounts() {
        return jdbc.queryForObject("select count(*) from playground_user", Long.class);
    }
}
