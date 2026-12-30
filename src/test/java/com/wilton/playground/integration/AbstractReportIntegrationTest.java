package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameVisibility;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

abstract class AbstractReportIntegrationTest extends AbstractGameRecordingIntegrationTest {

    record Upload(String id, String resourceId, String key) {}

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    UploadTestFixtures fixtures;
    Account author;
    Account reporter;

    @BeforeEach
    void startWithTwoPeople() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
        author = account("report-author");
        reporter = account("report-reporter");
    }

    Account staff(String sub) {
        HttpGraphQlTester tester = authenticatedTesterWithRoles(sub, Map.of(CLIENT_ID, List.of("staff")));
        return new Account(tester, getCurrentUserId(tester));
    }

    static String dismiss(Object caseId, int lastReportNumber) {
        return "decideReport(input: { caseId: %s, lastReportNumber: %d, decision: DISMISS })"
                .formatted(caseId, lastReportNumber);
    }

    static String report(String subject) {
        return report(subject, "");
    }

    static String report(String subject, String more) {
        return report(UUID.randomUUID(), subject, more);
    }

    static String report(UUID requestId, String subject, String more) {
        return "report(input: { requestId: \"%s\", subject: { %s }, reason: OTHER %s })"
                .formatted(requestId, subject, more);
    }

    static String withToken(String token) {
        return ", shareToken: \"%s\"".formatted(token);
    }

    void assertReported(Account account, String call) {
        assertThat(mutationTypename(account, call)).isEqualTo("ReportResponse");
    }

    void deleteAsAuthor(String mutation, String id) {
        assertThat(mutationTypename(author, "%s(input: { id: %s })".formatted(mutation, id)))
                .isEqualTo(StringUtils.capitalize(mutation) + "Response");
    }

    int reports() {
        return jdbcTemplate.queryForObject("select count(*) from report", Integer.class);
    }

    int cases() {
        return jdbcTemplate.queryForObject("select count(*) from report_case", Integer.class);
    }

    List<Map<String, Object>> lines() {
        return jdbcTemplate.queryForList(
                "select part, text, author_id, written_at from report_line order by report_id, position");
    }

    String onlyFileKey() {
        return jdbcTemplate.queryForObject("select file_key from report", String.class);
    }

    boolean isStored(Upload upload) {
        awaitEventPublicationsDrained();
        return fixtures.storedKeys().contains(upload.key());
    }

    String loggedGame() {
        return logTennisSingles(author, me(), guest("Casey"), false, GameVisibility.PUBLIC);
    }

    String createChat(String name, Account... others) {
        for (Account other : others) {
            makeMutualFollows(author.tester(), author.id(), other.tester(), other.id());
        }
        Map<String, Object> created = mutation(
                author,
                "createGroupChat(input: { requestId: \"%s\", name: \"%s\", userIds: [%s] })"
                        .formatted(
                                UUID.randomUUID(),
                                name,
                                Arrays.stream(others)
                                        .map(other -> other.id().toString())
                                        .collect(Collectors.joining(", "))),
                "... on CreateGroupChatResponse { chatRoom { id } }");
        return (String) map(created.get("chatRoom")).get("id");
    }

    String sendText(Account sender, String chatId, String text) {
        return send(
                sender,
                "textMessage: { requestId: \"%s\", chatRoomId: %s, content: \"%s\" }"
                        .formatted(UUID.randomUUID(), chatId, text));
    }

    Upload sendPicture(Account sender, String chatId, String caption) {
        String resourceId =
                fixtures.requestUpload(sender.tester(), "chatMedia: { chatRoomId: %s }".formatted(chatId), "image/png");
        String messageId = send(
                sender,
                "mediaMessage: { requestId: \"%s\", chatRoomId: %s, resourceId: %s, caption: \"%s\" }"
                        .formatted(UUID.randomUUID(), chatId, resourceId, caption));
        return new Upload(messageId, resourceId, fixtures.key(resourceId));
    }

    private static String send(Account sender, String message) {
        Map<String, Object> sent = mutation(
                sender,
                "sendChatMessage(input: { %s })".formatted(message),
                "... on SendChatMessageResponse { chatMessage { ... on TextChatMessage { id } ... on MediaChatMessage { id } } }");
        return (String) map(sent.get("chatMessage")).get("id");
    }

    Upload addPicture(Account account, String gameId) {
        String resourceId =
                fixtures.requestUpload(account.tester(), "gameMedia: { gameId: %s }".formatted(gameId), "image/png");
        Map<String, Object> confirmed = fixtures.confirmedGameMedia(account.tester(), resourceId);
        return new Upload((String) map(confirmed.get("gameMedia")).get("id"), resourceId, fixtures.key(resourceId));
    }

    Upload setProfilePicture(Account account) {
        String resourceId =
                fixtures.requestUpload(account.tester(), "userProfilePicture: { placeholder: false }", "image/png");
        assertThat(fixtures.confirmedPicture(account.tester(), resourceId))
                .containsEntry("__typename", "ConfirmUploadResponse");
        return new Upload(account.id().toString(), resourceId, fixtures.key(resourceId));
    }
}
