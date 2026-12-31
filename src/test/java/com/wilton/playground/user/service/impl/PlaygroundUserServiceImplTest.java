package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.SignInRemoval;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.SignInRemovalRepository;
import com.wilton.playground.user.service.AccountState;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.CannotCreateTransactionException;

class PlaygroundUserServiceImplTest {

    private static final Logger SERVICE_LOGGER = (Logger) LoggerFactory.getLogger(PlaygroundUserServiceImpl.class);
    private static final Long USER_ID = 7L;
    private static final Instant LAST_CHANGE = Instant.parse("2026-01-01T12:00:00Z");

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PersonRepository personRepository;

    @Mock
    private SignInRemovalRepository signInRemovalRepository;

    @Mock
    private EntityManager entityManager;

    @Mock
    private AdvisoryLock advisoryLock;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private PlaygroundUserServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new PlaygroundUserServiceImpl(
                playgroundUserRepository,
                personRepository,
                signInRemovalRepository,
                entityManager,
                advisoryLock,
                eventPublisher,
                Clock.fixed(LAST_CHANGE, ZoneOffset.UTC));
    }

    @Nested
    class OpenAccount {

        private static final LocalDate EIGHTEEN_TODAY = LocalDate.of(2008, 1, 1);

        private final Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("sub")
                .claim("preferred_username", "new-person")
                .build();

        @Test
        void onThe18thBirthday_createsThePersonWithTheirBirthDate_andPublishesOneEvent() {
            PlaygroundUser saved = new PlaygroundUser();
            saved.setId(USER_ID);
            when(playgroundUserRepository.save(any())).thenReturn(saved);

            assertThat(service.openAccount(jwt, EIGHTEEN_TODAY)).isEqualTo(AccountState.ACTIVE);
            ArgumentCaptor<PlaygroundUser> account = ArgumentCaptor.captor();
            verify(playgroundUserRepository).save(account.capture());
            assertThat(account.getValue().getBirthDate()).isEqualTo(EIGHTEEN_TODAY);
            ArgumentCaptor<Person> person = ArgumentCaptor.captor();
            verify(personRepository).save(person.capture());
            assertThat(person.getValue().getUserId()).isEqualTo(USER_ID);
            verify(eventPublisher).publishEvent(new UserCreatedApplicationEvent(USER_ID));
            verify(signInRemovalRepository, never()).save(any());
        }

        @Test
        void aDayBeforeThe18thBirthday_removesTheSignIn_andCreatesNobody() {
            assertThat(service.openAccount(jwt, EIGHTEEN_TODAY.plusDays(1))).isEqualTo(AccountState.SIGN_IN_ENDED);

            ArgumentCaptor<SignInRemoval> removal = ArgumentCaptor.captor();
            verify(signInRemovalRepository).save(removal.capture());
            assertThat(removal.getValue().getKeycloakSub()).isEqualTo("sub");
            verify(playgroundUserRepository, never()).save(any());
            verifyNoInteractions(personRepository, eventPublisher);
        }

        @Test
        void createdByAnotherRequest_isActive_andPublishesNothing() {
            when(playgroundUserRepository.findByKeycloakSub("sub")).thenReturn(Optional.of(new PlaygroundUser()));

            assertThat(service.openAccount(jwt, EIGHTEEN_TODAY)).isEqualTo(AccountState.ACTIVE);
            verifyNoInteractions(personRepository);
            verify(playgroundUserRepository, never()).save(any());
            verify(playgroundUserRepository, never()).releaseUsernameHeldByAnother(any(), any(), any(), any());
            verifyNoInteractions(eventPublisher);
        }
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class SyncWithToken {

        private final PlaygroundUser user = new PlaygroundUser();
        private final Map<String, Object> claims = new HashMap<>();
        private Instant issuedAt = LAST_CHANGE.plusSeconds(1);

        @BeforeEach
        void setUp() {
            SERVICE_LOGGER.setLevel(Level.DEBUG);
            user.setId(USER_ID);
            user.setUsername("old-username");
            user.setDisplayName("Chosen");
            user.setEmail("old@example.com");
            user.setFirstName("OldFirst");
            user.setLastName("OldLast");
            user.setLastModifiedDate(LAST_CHANGE);

            claims.put("preferred_username", "old-username");
            claims.put("email", "old@example.com");
            claims.put("email_verified", true);
            claims.put("given_name", "OldFirst");
            claims.put("family_name", "OldLast");
        }

        @AfterEach
        void restoreTheLogLevel() {
            SERVICE_LOGGER.setLevel(null);
        }

        @Test
        void nothingDiffers_touchesNoDatabase() {
            PlaygroundUser synced = sync();

            assertProfile(synced, "old-username", "old@example.com", "OldFirst", "OldLast");
            verifyNoInteractions(playgroundUserRepository);
        }

        @Test
        void allFourDiffer_storesThem_andLeavesTheDisplayName() {
            claims.put("preferred_username", "new-username");
            claims.put("email", "new@example.com");
            claims.put("given_name", "NewFirst");
            claims.put("family_name", "NewLast");

            PlaygroundUser synced = sync();

            verify(playgroundUserRepository)
                    .updateTokenFields(USER_ID, "new-username", "new@example.com", "NewFirst", "NewLast");
            assertProfile(synced, "new-username", "new@example.com", "NewFirst", "NewLast");
            assertThat(synced.getDisplayName()).isEqualTo("Chosen");
        }

        @Test
        void onlyTheNamesDiffer_takesNoUsernameFromAnybody() {
            claims.put("given_name", "NewFirst");

            sync();

            verify(playgroundUserRepository, never()).releaseUsernameHeldByAnother(any(), any(), any(), any());
        }

        @Test
        void unverifiedEmail_keepsTheStoredOne_andStoresTheRest() {
            claims.put("email", "new@example.com");
            claims.put("email_verified", false);
            claims.put("given_name", "NewFirst");

            PlaygroundUser synced = sync();

            verify(playgroundUserRepository)
                    .updateTokenFields(USER_ID, "old-username", "old@example.com", "NewFirst", "OldLast");
            assertProfile(synced, "old-username", "old@example.com", "NewFirst", "OldLast");
        }

        @Test
        void emailWithoutAVerifiedClaim_changesNothing() {
            claims.put("email", "new@example.com");
            claims.remove("email_verified");

            assertProfile(sync(), "old-username", "old@example.com", "OldFirst", "OldLast");
            verifyNoInteractions(playgroundUserRepository);
        }

        @Test
        void tokenIssuedBeforeTheLastChange_changesNothing() {
            issuedAt = LAST_CHANGE.minusSeconds(1);
            claims.put("preferred_username", "older-username");
            claims.put("email", "older@example.com");

            assertProfile(sync(), "old-username", "old@example.com", "OldFirst", "OldLast");
            verifyNoInteractions(playgroundUserRepository);
        }

        @Test
        void missingClaims_changeNothing() {
            claims.clear();
            claims.put("email_verified", true);

            assertProfile(sync(), "old-username", "old@example.com", "OldFirst", "OldLast");
            verifyNoInteractions(playgroundUserRepository);
        }

        @Test
        void usernameHeldByAnotherRow_keepsTheStoredOne_andStoresTheRest(CapturedOutput output) {
            claims.put("preferred_username", "taken-username");
            claims.put("given_name", "NewFirst");
            when(playgroundUserRepository.existsByUsernameAndIdNot("taken-username", USER_ID))
                    .thenReturn(true);

            PlaygroundUser synced = sync();

            verify(playgroundUserRepository)
                    .updateTokenFields(USER_ID, "old-username", "old@example.com", "NewFirst", "OldLast");
            assertProfile(synced, "old-username", "old@example.com", "NewFirst", "OldLast");
            assertThat(output.getAll())
                    .contains("The username of the token belongs to another user")
                    .doesNotContain("taken-username", "old-username", "@example.com", "NewFirst", "OldFirst");
        }

        @ParameterizedTest
        @MethodSource("writeFailures")
        void failedWrite_answersTheStoredProfile_andLogsNoValue(RuntimeException failure, CapturedOutput output) {
            claims.put("preferred_username", "new-username");
            claims.put("email", "new@example.com");
            claims.put("given_name", "NewFirst");
            doThrow(failure).when(playgroundUserRepository).updateTokenFields(any(), any(), any(), any(), any());

            assertProfile(sync(), "old-username", "old@example.com", "OldFirst", "OldLast");
            assertThat(output.getAll())
                    .contains(failure.getClass().getSimpleName())
                    .doesNotContain("new-username", "old-username", "@example.com", "NewFirst", "OldFirst");
        }

        private static Stream<RuntimeException> writeFailures() {
            return Stream.of(
                    new DataIntegrityViolationException("Key (username)=(new-username) already exists"),
                    new CannotCreateTransactionException("no connection"));
        }

        private PlaygroundUser sync() {
            Jwt jwt = Jwt.withTokenValue("token")
                    .header("alg", "none")
                    .subject("sub")
                    .issuedAt(issuedAt)
                    .claims(all -> all.putAll(claims))
                    .build();
            return service.syncWithToken(user, jwt);
        }

        private static void assertProfile(
                PlaygroundUser user, String username, String email, String firstName, String lastName) {
            assertThat(user)
                    .extracting(
                            PlaygroundUser::getUsername,
                            PlaygroundUser::getEmail,
                            PlaygroundUser::getFirstName,
                            PlaygroundUser::getLastName)
                    .containsExactly(username, email, firstName, lastName);
        }
    }
}
