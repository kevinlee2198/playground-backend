package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.SignInRemoval;
import com.wilton.playground.user.repository.SignInRemovalRepository;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SignInRemoverTest extends AbstractDataJpaTest {

    private static final String SUBJECT = "0b6f1c1e-5d0a-4a52-9a57-6a3f0f1d2c3b";
    private static final String OTHER_SUBJECT = "7e2d9a40-31c8-4f0b-8d11-52b4c6e8a901";
    private static final String HOST = "sign-in.test";
    private static final String ISSUER = "https://" + HOST + "/realms/play";
    private static final String TOKEN_ADDRESS = ISSUER + "/protocol/openid-connect/token";
    private static final String USERS_ADDRESS = "https://" + HOST + "/admin/realms/play/users/";
    private static final String SECRET = "a secret&for=tests";
    private static final String TOKEN = "token-for-tests";
    private static final String SPRINGS_CLIENT = "org.springframework.web.client";
    private static final Instant NOW = Instant.parse("2026-05-01T18:00:00Z");

    @Autowired
    private SignInRemovalRepository removals;

    private final ObservationRegistry observations = ObservationRegistry.create();
    private MockRestServiceServer signInServer;
    private RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().observationRegistry(observations);
        signInServer =
                MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        client = SignInAccounts.client(builder);
    }

    @AfterEach
    void removeRows() {
        removals.deleteAll();
    }

    @Test
    void aRow_leadsToOneDeleteCall_withATokenOfTheServersOwnClient() {
        removals.save(new SignInRemoval(SUBJECT));
        signInServer
                .expect(once(), requestTo(TOKEN_ADDRESS))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(
                        HttpHeaders.AUTHORIZATION,
                        "Basic " + HttpHeaders.encodeBasicAuth("playground-server", "a+secret%26for%3Dtests", null)))
                .andExpect(content().formDataContains(Map.of("grant_type", "client_credentials")))
                .andRespond(aToken());
        expectOneDelete(withStatus(HttpStatus.NO_CONTENT));

        runAt(NOW);
        runAt(NOW.plus(Duration.ofMinutes(5)));

        signInServer.verify();
        assertThat(removedAt()).isEqualTo(NOW);
    }

    @Test
    void anAccountTheSignInServerDoesNotFind_isDone() {
        removals.save(new SignInRemoval(SUBJECT));
        expectToken(aToken());
        expectOneDelete(withStatus(HttpStatus.NOT_FOUND));

        runAt(NOW);

        assertThat(removedAt()).isEqualTo(NOW);
    }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void aFailure_keepsTheRow_andTheNextRunTriesAgain(Failure failure) {
        removals.save(new SignInRemoval(SUBJECT));
        failure.happenAt(this);

        runAt(NOW);

        assertThat(removedAt()).isNull();

        signInServer.reset();
        expectToken(aToken());
        expectOneDelete(withStatus(HttpStatus.NO_CONTENT));
        Instant nextRun = NOW.plus(Duration.ofMinutes(5));
        runAt(nextRun);

        assertThat(removedAt()).isEqualTo(nextRun);
    }

    @Test
    void aFailureWithOneAccount_doesNotStopTheOthers() {
        removals.saveAll(List.of(new SignInRemoval(SUBJECT), new SignInRemoval(OTHER_SUBJECT)));
        expectToken(aToken());
        signInServer.expect(once(), method(HttpMethod.DELETE)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        signInServer.expect(once(), method(HttpMethod.DELETE)).andRespond(withStatus(HttpStatus.NO_CONTENT));

        runAt(NOW);

        assertThat(removals.findAll()).extracting(SignInRemoval::getRemovedAt).containsExactlyInAnyOrder(null, NOW);
    }

    @Test
    void aDoneRow_staysForAnHour_andThenGoes() {
        removals.save(new SignInRemoval(SUBJECT));
        expectToken(aToken());
        expectOneDelete(withStatus(HttpStatus.NO_CONTENT));
        runAt(NOW);

        runAt(NOW.plus(Duration.ofHours(1)).minusSeconds(1));
        assertThat(removals.existsById(SUBJECT)).isTrue();

        runAt(NOW.plus(Duration.ofHours(1)));
        assertThat(removals.existsById(SUBJECT)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void aFailure_isLoggedOnceForARun_withoutTheSubjectTheAddressTheSecretOrTheToken(
            Failure failure, CapturedOutput output) {
        removals.saveAll(List.of(new SignInRemoval(SUBJECT), new SignInRemoval(OTHER_SUBJECT)));
        failure.happenAt(this);

        LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
        logging.setLogLevel(SPRINGS_CLIENT, LogLevel.DEBUG);
        try {
            runAt(NOW);
        } finally {
            logging.setLogLevel(SPRINGS_CLIENT, null);
        }

        assertThat(output.getAll())
                .contains("Writing [")
                .containsOnlyOnce("2 account(s) could not be removed at the sign-in server")
                .contains(failure.logged)
                .doesNotContain(SUBJECT, OTHER_SUBJECT, HOST, SECRET, TOKEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void withoutASecret_theStartWarnsOnce_andNobodyIsAsked(String noSecret, CapturedOutput output) {
        removals.save(new SignInRemoval(SUBJECT));
        SignInAccounts accounts = new SignInAccounts(client, ISSUER, noSecret);

        runAt(NOW, accounts);
        runAt(NOW.plus(Duration.ofMinutes(5)), accounts);

        assertThat(removedAt()).isNull();
        assertThat(output.getAll().lines().filter(line -> line.contains(" WARN ")))
                .singleElement()
                .asString()
                .contains("playground.sign-in-server.client-secret");
    }

    @Test
    void aMeasurementAndATrace_doNotHoldTheSubject() {
        List<String> values = new CopyOnWriteArrayList<>();
        observations.observationConfig().observationHandler(new ObservationHandler<>() {
            @Override
            public void onStop(Observation.Context context) {
                context.getAllKeyValues().stream().map(KeyValue::getValue).forEach(values::add);
            }

            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }
        });
        removals.save(new SignInRemoval(SUBJECT));
        expectToken(aToken());
        expectOneDelete(withStatus(HttpStatus.NO_CONTENT));

        runAt(NOW);

        assertThat(values).contains("DELETE").noneMatch(value -> value.contains(SUBJECT));
    }

    private void runAt(Instant now) {
        runAt(now, new SignInAccounts(client, ISSUER, SECRET));
    }

    private void runAt(Instant now, SignInAccounts accounts) {
        new SignInRemover(removals, accounts, Clock.fixed(now, ZoneOffset.UTC)).removeAll();
    }

    private Instant removedAt() {
        return removals.findById(SUBJECT).orElseThrow().getRemovedAt();
    }

    private void expectToken(ResponseCreator answer) {
        signInServer.expect(manyTimes(), requestTo(TOKEN_ADDRESS)).andRespond(answer);
    }

    private void expectOneDelete(ResponseCreator answer) {
        signInServer
                .expect(once(), requestTo(USERS_ADDRESS + SUBJECT))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(answer);
    }

    private static ResponseCreator aToken() {
        return withSuccess(
                "{ \"access_token\": \"" + TOKEN + "\", \"expires_in\": 60, \"token_type\": \"Bearer\" }",
                MediaType.APPLICATION_JSON);
    }

    private enum Failure {
        DELETE_REDIRECTED(
                false, withStatus(HttpStatus.FOUND).location(URI.create(USERS_ADDRESS + SUBJECT)), "(status 302)"),
        DELETE_ANSWERED_WITH_A_PAGE(false, withSuccess(SUBJECT, MediaType.TEXT_HTML), "(status 200)"),
        DELETE_REFUSED(false, withStatus(HttpStatus.FORBIDDEN).body(SUBJECT), "(status 403)"),
        DELETE_BROKEN(false, withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body(SUBJECT), "(status 500)"),
        DELETE_NOT_ANSWERED(false, withException(new IOException(USERS_ADDRESS + SUBJECT)), "IOException"),
        TOKEN_REFUSED(true, withStatus(HttpStatus.UNAUTHORIZED).body(SECRET), "(status 401)"),
        NO_SUCH_REALM(true, withStatus(HttpStatus.NOT_FOUND), "(status 404)"),
        NO_CONNECTION(true, withException(new IOException(TOKEN_ADDRESS)), "IOException"),
        TOKEN_NOT_JSON(true, withSuccess("{ \"access_token\": " + TOKEN, MediaType.APPLICATION_JSON), "Exception");

        private final boolean atTheToken;
        private final ResponseCreator answer;
        private final String logged;

        Failure(boolean atTheToken, ResponseCreator answer, String logged) {
            this.atTheToken = atTheToken;
            this.answer = answer;
            this.logged = logged;
        }

        void happenAt(SignInRemoverTest test) {
            test.expectToken(atTheToken ? answer : aToken());
            if (!atTheToken) {
                test.signInServer.expect(manyTimes(), method(HttpMethod.DELETE)).andRespond(answer);
            }
        }
    }
}
