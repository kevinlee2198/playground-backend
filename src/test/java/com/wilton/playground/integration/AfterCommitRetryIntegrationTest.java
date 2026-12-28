package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.job.AfterCommitRetryJob;
import com.wilton.playground.common.service.AfterCommitRetrier;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.service.dto.event.NewFollowerEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.core.EventPublicationRepository;
import org.springframework.modulith.events.core.PublicationTargetIdentifier;
import org.springframework.modulith.events.core.TargetEventPublication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@ExtendWith(OutputCaptureExtension.class)
class AfterCommitRetryIntegrationTest extends AbstractIntegrationTest {

    private static final int ATTEMPTS = 12;
    private static final String NEW_FOLLOWER_LISTENER =
            "com.wilton.playground.notification.service.impl.UserEventNotificationListener"
                    + ".onNewFollower(com.wilton.playground.user.service.dto.event.NewFollowerEvent)";

    @Autowired
    private AfterCommitRetrier afterCommitRetrier;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    private EventPublicationRepository eventPublicationRepository;

    @Autowired
    private FollowRepository followRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private AfterCommitRetryJob job;
    private UploadTestFixtures fixtures;

    @BeforeEach
    void setUp() {
        job = new AfterCommitRetryJob(afterCommitRetrier);
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
    }

    @Test
    void storageFailsOnce_theJobRemovesTheFile_andThePublicationIsDone() {
        doThrow(SdkClientException.create("down"))
                .doReturn(DeleteObjectResponse.builder().build())
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));
        String key = removeProfilePicture("acr-once");
        assertThat(publications()).containsExactly(Map.of("status", "FAILED", "completion_attempts", 1));

        runJobADayLater();
        runJobADayLater();

        verifyRemovals(key, 2);
        assertThat(publications()).isEmpty();
    }

    @Test
    void storageNeverAnswers_theJobStopsTrying_andSaysSoOnce(CapturedOutput output) {
        doThrow(SdkClientException.create("down")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));
        String key = removeProfilePicture("acr-never");

        for (int run = 0; run < ATTEMPTS + 2; run++) {
            runJobADayLater();
        }

        verifyRemovals(key, ATTEMPTS);
        assertThat(publications()).containsExactly(Map.of("status", "FAILED", "completion_attempts", ATTEMPTS));
        assertThat(output.getAll().lines().filter(line -> line.contains("after_commit_work_given_up")))
                .singleElement()
                .asString()
                .contains("ERROR", "StoredFileRemovalListener");
        assertThat(output.getAll().contains(key))
                .as("the file's key is in the log")
                .isFalse();
    }

    @Test
    void aFreshFailure_isNotTriedAgainAtOnce() {
        doThrow(SdkClientException.create("down")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));
        String key = removeProfilePicture("acr-fresh");

        job.execute(null);
        awaitEventPublicationsDrained();

        verifyRemovals(key, 1);
    }

    @Test
    void theServerStoppedAfterTheNotificationWasWritten_theJobDoesNotWriteItAgain() {
        Long recipientId = getCurrentUserId(authenticatedTester("acr-recipient"));
        Long followerId = getCurrentUserId(authenticatedTester("acr-follower"));
        NewFollowerEvent event = new NewFollowerEvent(recipientId, followerId);
        new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
            followRepository.insertIgnoreDuplicate(followerId, recipientId);
            applicationEventPublisher.publishEvent(event);
        });
        awaitEventPublicationsDrained();
        assertThat(notificationsOf(recipientId)).isOne();
        serverStoppedBeforeTheListenerRan(event);
        assertThat(publications()).containsExactly(Map.of("status", "PUBLISHED", "completion_attempts", 1));

        runJobADayLater();
        runJobADayLater();

        assertThat(publications()).isEmpty();
        assertThat(notificationsOf(recipientId)).isOne();
    }

    @Test
    void theFollowerWasBlockedBeforeTheJobRan_noNotificationIsWritten() {
        HttpGraphQlTester recipient = authenticatedTester("acr-blocker");
        Long recipientId = getCurrentUserId(recipient);
        Long followerId = getCurrentUserId(authenticatedTester("acr-blocked"));
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> followRepository.insertIgnoreDuplicate(followerId, recipientId));
        serverStoppedBeforeTheListenerRan(new NewFollowerEvent(recipientId, followerId));
        recipient
                .document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(followerId))
                .execute()
                .path("blockUser.__typename")
                .entity(String.class)
                .isEqualTo("BlockUserResponse");

        runJobADayLater();

        assertThat(publications()).isEmpty();
        assertThat(notificationsOf(recipientId)).isZero();
    }

    private void serverStoppedBeforeTheListenerRan(NewFollowerEvent event) {
        eventPublicationRepository.create(
                TargetEventPublication.of(event, PublicationTargetIdentifier.of(NEW_FOLLOWER_LISTENER), Instant.now()));
    }

    private String removeProfilePicture(String sub) {
        HttpGraphQlTester user = authenticatedTester(sub);
        String resourceId = fixtures.requestUpload(user, "userProfilePicture: { placeholder: false }", "image/png");
        assertThat(fixtures.typename(user, "confirmUpload", "resourceId: " + resourceId))
                .isEqualTo("ConfirmUploadResponse");
        String key = fixtures.key(resourceId);
        assertThat(fixtures.typename(user, "deleteResource", "resourceId: " + resourceId))
                .isEqualTo("DeleteResourceResponse");
        awaitEventPublicationsDrained();
        return key;
    }

    private void runJobADayLater() {
        long seconds = Duration.ofDays(1).toSeconds();
        jdbcTemplate.update(
                "update event_publication set publication_date = publication_date - make_interval(secs => ?),"
                        + " last_resubmission_date = last_resubmission_date - make_interval(secs => ?)",
                seconds,
                seconds);
        job.execute(null);
        awaitEventPublicationsDrained();
    }

    private void verifyRemovals(String key, int count) {
        verify(s3Client, times(count))
                .deleteObject(argThat((DeleteObjectRequest request) -> key.equals(request.key())));
    }

    private List<Map<String, Object>> publications() {
        return jdbcTemplate.queryForList("select status, completion_attempts from event_publication");
    }

    private long notificationsOf(Long userId) {
        return jdbcTemplate.queryForObject("select count(*) from notification where user_id = ?", Long.class, userId);
    }
}
