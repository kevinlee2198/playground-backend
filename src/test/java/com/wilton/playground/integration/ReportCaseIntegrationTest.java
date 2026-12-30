package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class ReportCaseIntegrationTest extends AbstractReportIntegrationTest {

    private static final long GONE = 999_999_999L;

    private static final String CASE = """
            id kind
            waiting { urgent count since }
            reports { number createdDate reason note reporter { id username displayName } }
            copies { number createdDate lines { part text writtenAt author { id } } file { isVideo } }
            actions { id decision createdDate decidedBy { id username } }
            responsible { id username firstName lastName displayName }
            """;

    private Account staff;

    @BeforeEach
    void startWithStaff() {
        staff = staff("report-staff");
    }

    private Account staff(String sub) {
        HttpGraphQlTester tester = authenticatedTesterWithRoles(sub, Map.of(CLIENT_ID, List.of("staff")));
        return new Account(tester, getCurrentUserId(tester));
    }

    private String reportPerson(Account by, Account person, String reason) {
        String call = "report(input: { requestId: \"%s\", subject: { userId: %d }, reason: %s, note: \"About them\" })"
                .formatted(UUID.randomUUID(), person.id(), reason);
        assertReported(by, call);
        return jdbcTemplate.queryForObject("select id from report_case where user_id = ?", String.class, person.id());
    }

    private static String waitingCases(String fields) {
        return "{ waitingReportCases { %s } }".formatted(fields);
    }

    private static String reportCase(Object id, String fields) {
        return "{ reportCase(id: %s) { %s } }".formatted(id, fields);
    }

    private static String decisions(String arguments, String fields) {
        return "{ reportDecisions(%s) { edges { cursor node { %s } } pageInfo { hasNextPage } } }"
                .formatted(arguments, fields);
    }

    private static String dismiss(Object caseId, int lastReportNumber) {
        return "decideReport(input: { caseId: %s, lastReportNumber: %d, decision: DISMISS })"
                .formatted(caseId, lastReportNumber);
    }

    private List<Map<String, Object>> waiting() {
        return listOf(read(staff, waitingCases(CASE)).get("waitingReportCases"));
    }

    private Map<String, Object> theCase(String id) {
        return map(read(staff, reportCase(id, CASE)).get("reportCase"));
    }

    private static Map<String, Object> read(Account account, String document) {
        Map<String, Object> answer = answer(account.tester(), document);
        assertThat(answer).doesNotContainKey("errors");
        return map(answer.get("data"));
    }

    private static Map<String, Object> answer(GraphQlTester tester, String document) {
        Map<String, Object> answer = new HashMap<>(
                tester.document(document).execute().returnResponse().toMap());
        answer.computeIfPresent(
                "errors",
                (_, errors) -> listOf(errors).stream()
                        .map(error -> {
                            Map<String, Object> rest = new HashMap<>(error);
                            Map<String, Object> extensions = new HashMap<>(map(error.get("extensions")));
                            extensions.remove("reference");
                            rest.put("extensions", extensions);
                            rest.remove("locations");
                            return rest;
                        })
                        .toList());
        return answer;
    }

    private static List<Object> each(Object list, String field) {
        return listOf(list).stream().map(entry -> entry.get(field)).toList();
    }

    private List<Map<String, Object>> notices() {
        awaitEventPublicationsDrained();
        return jdbcTemplate.queryForList("select user_id, token_map ->> 'actionTaken' as taken from notification"
                + " where template = 'REPORT_DECIDED' order by user_id");
    }

    @Nested
    class WhoMaySee {

        @Test
        void onlyTheStaff_andForAnybodyElseItIsAsIfNothingWereThere() {
            String caseId = reportPerson(reporter, author, "DANGER");

            Map<GraphQlTester, String> everybodyElse =
                    Map.of(reporter.tester(), "NOT_FOUND", author.tester(), "NOT_FOUND", graphQlTester, "UNAUTHORIZED");

            everybodyElse.forEach((nobody, classification) -> {
                assertThat(answer(nobody, reportCase(caseId, "id"))).isEqualTo(answer(nobody, reportCase(GONE, "id")));
                for (String document :
                        List.of(reportCase(caseId, "id"), waitingCases("id"), decisions("first: 5", "id"))) {
                    Map<String, Object> answer = answer(nobody, document);
                    assertThat(each(answer.get("errors"), "extensions"))
                            .containsExactly(Map.of("classification", classification));
                    assertThat(answer.toString()).doesNotContain("id=");
                }
            });
            assertThat(answer(reporter.tester(), reportCase(caseId, "id")))
                    .isEqualTo(answer(staff.tester(), reportCase(GONE, "id")));
            assertThat(theCase(caseId)).containsEntry("id", caseId);
        }

        @Test
        void aDecisionByAnybodyElse_isRefusedLikeOneOnNothing() {
            String caseId = reportPerson(reporter, author, "OTHER");

            assertThat(refusalWithoutReference(reporter, dismiss(caseId, 1)))
                    .isEqualTo(refusalWithoutReference(reporter, dismiss(GONE, 1)))
                    .isEqualTo(refusalWithoutReference(staff, dismiss(GONE, 1)))
                    .containsEntry("__typename", "RefusedError");
            assertThat(waiting()).hasSize(1);
        }

        @Test
        void theRoleOfAnotherApp_doesNotCount() {
            HttpGraphQlTester other =
                    authenticatedTesterWithRoles("report-other-app", Map.of("another-client", List.of("staff")));

            assertThat(answer(other, "{ me { decidesReports } }"))
                    .isEqualTo(answer(reporter.tester(), "{ me { decidesReports } }"))
                    .containsEntry("data", Map.of("me", Map.of("decidesReports", false)));
            assertThat(read(staff, "{ me { decidesReports } }"))
                    .isEqualTo(Map.of("me", Map.of("decidesReports", true)));
        }

        @Test
        void staffInABlockWithThePeople_stillSeeWhoTheyAre() {
            String caseId = reportPerson(reporter, author, "OTHER");
            block(author, staff);
            block(staff, reporter);

            assertThat(theCase(caseId))
                    .hasEntrySatisfying(
                            "responsible",
                            person -> assertThat(map(person))
                                    .containsEntry("id", author.id().toString())
                                    .containsEntry("username", usernameOf(author)))
                    .hasEntrySatisfying(
                            "reports",
                            reports -> assertThat(each(reports, "reporter"))
                                    .singleElement()
                                    .satisfies(person ->
                                            assertThat(map(person)).containsEntry("username", usernameOf(reporter))));
        }

        private String usernameOf(Account account) {
            return jdbcTemplate.queryForObject(
                    "select username from playground_user where id = ?", String.class, account.id());
        }
    }

    @Nested
    class TheWaitingCases {

        @Test
        void areTheUrgentOnesFirst_thenTheOldest() {
            String oldest = reportPerson(reporter, author, "OTHER");
            String second = reportPerson(author, reporter, "OTHER");
            String danger = reportPerson(reporter, account("report-danger"), "DANGER");
            String picture = reportPerson(reporter, account("report-picture"), "INTIMATE_IMAGE");
            reportPerson(account("report-later"), author, "OTHER");

            assertThat(waiting()).extracting(found -> found.get("id")).containsExactly(danger, picture, oldest, second);
            assertThat(waiting().get(2))
                    .hasEntrySatisfying(
                            "waiting",
                            waiting -> assertThat(map(waiting))
                                    .containsEntry("urgent", false)
                                    .containsEntry("count", 2)
                                    .containsEntry(
                                            "since",
                                            listOf(theCase(oldest).get("reports"))
                                                    .getFirst()
                                                    .get("createdDate")));
        }

        @Test
        void countOnlyWhatNobodyDecided() {
            String caseId = reportPerson(reporter, author, "DANGER");
            assertThat(mutationTypename(staff, dismiss(caseId, 1))).isEqualTo("DecideReportResponse");
            assertThat(waiting()).isEmpty();
            assertThat(theCase(caseId)).containsEntry("waiting", null);

            reportPerson(reporter, author, "OTHER");

            assertThat(waiting()).singleElement().satisfies(found -> {
                assertThat(map(found.get("waiting")))
                        .containsEntry("urgent", false)
                        .containsEntry("count", 1);
                assertThat(each(found.get("reports"), "number")).containsExactly(1, 2);
            });
        }

        @Test
        void costTheSameHoweverManyThereAre() {
            reportPerson(reporter, author, "OTHER");
            waiting();
            long one = StatementCounter.preparedStatements(() -> waiting()).count();
            for (String sub : List.of("report-a", "report-b", "report-c")) {
                reportPerson(reporter, account(sub), "OTHER");
            }

            assertThat(StatementCounter.preparedStatements(() -> waiting()).count())
                    .isEqualTo(one);
            assertThat(waiting()).hasSize(4);
        }
    }

    @Nested
    class TheCopies {

        @Test
        void areGivenOnceWhileTheySayTheSame() {
            reportPerson(reporter, author, "OTHER");
            String caseId = reportPerson(staff, author, "OTHER");
            jdbcTemplate.update("update playground_user set biography = 'New words' where id = ?", author.id());
            reportPerson(reporter, author, "OTHER");

            assertThat(listOf(theCase(caseId).get("copies")))
                    .satisfiesExactly(
                            first -> assertThat(first).containsEntry("number", 1),
                            changed -> assertThat(changed)
                                    .containsEntry("number", 3)
                                    .hasEntrySatisfying(
                                            "lines",
                                            lines -> assertThat(listOf(lines))
                                                    .extracting(line -> line.get("part"), line -> line.get("text"))
                                                    .contains(tuple("BIOGRAPHY", "New words"))));
        }

        @Test
        void showTheFile_alsoAfterItsMessageWasDeleted() {
            Upload picture = sendPicture(author, createChat("Friday", reporter), "Look");
            assertReported(reporter, report("chatMessageId: " + picture.id()));
            deleteAsAuthor("deleteChatMessage", picture.id());
            String caseId = jdbcTemplate.queryForObject("select id from report_case", String.class);

            Object copies = map(read(
                                    staff,
                                    reportCase(caseId, "copies { lines { author { id } } file { isVideo url } }"))
                            .get("reportCase"))
                    .get("copies");

            assertThat(listOf(copies)).singleElement().satisfies(copy -> {
                assertThat(map(copy.get("file"))).containsEntry("isVideo", false);
                assertThat((String) map(copy.get("file")).get("url")).contains(picture.key());
                assertThat(map(listOf(copy.get("lines")).getFirst().get("author")))
                        .containsEntry("id", author.id().toString());
            });
        }
    }

    @Nested
    class Dismissing {

        @Test
        void coversWhatWasShown_andALaterReportKeepsWaiting() {
            String caseId = reportPerson(reporter, author, "OTHER");
            Account later = account("report-later");
            reportPerson(later, author, "OTHER");

            Map<String, Object> decided = mutation(
                    staff, dismiss(caseId, 1), "... on DecideReportResponse { reportCase { %s } }".formatted(CASE));

            assertThat(map(decided.get("reportCase")))
                    .hasEntrySatisfying(
                            "waiting", waiting -> assertThat(map(waiting)).containsEntry("count", 1))
                    .hasEntrySatisfying(
                            "actions",
                            actions -> assertThat(listOf(actions))
                                    .singleElement()
                                    .satisfies(action -> {
                                        assertThat(action).containsEntry("decision", "DISMISS");
                                        assertThat(map(action.get("decidedBy")))
                                                .containsEntry("id", staff.id().toString());
                                    }));
            assertThat(waiting()).extracting(found -> found.get("id")).containsExactly(caseId);
            assertThat(notices()).extracting(notice -> notice.get("user_id")).containsExactly(reporter.id());
        }

        @Test
        void tellsEachReporterOnce() {
            reportPerson(reporter, author, "OTHER");
            reportPerson(reporter, author, "DANGER");
            Account second = account("report-second");
            String caseId = reportPerson(second, author, "OTHER");

            assertThat(mutationTypename(staff, dismiss(caseId, 3))).isEqualTo("DecideReportResponse");
            assertThat(mutationTypename(staff("report-colleague"), dismiss(caseId, 3)))
                    .isEqualTo("DecideReportResponse");

            assertThat(notices())
                    .extracting(notice -> notice.get("user_id"), notice -> notice.get("taken"))
                    .containsExactlyInAnyOrder(tuple(reporter.id(), "false"), tuple(second.id(), "false"));
            assertThat(
                            read(
                                    reporter,
                                    "{ notifications(first: 5) { edges { node { ... on ReportDecidedNotification { actionTaken } } } } }"))
                    .isEqualTo(Map.of(
                            "notifications", Map.of("edges", List.of(Map.of("node", Map.of("actionTaken", false))))));
            assertThat(listOf(theCase(caseId).get("actions"))).hasSize(2);
        }
    }

    @Nested
    class TheDecisions {

        private static final String DECISION = "id decision createdDate decidedBy { id username } reportCase { id kind"
                + " waiting { count } responsible { id username } }";

        private Map<String, Object> page(String arguments) {
            return map(read(staff, decisions(arguments, DECISION)).get("reportDecisions"));
        }

        private String dismissed(Account person) {
            String caseId = reportPerson(reporter, person, "OTHER");
            assertThat(mutationTypename(staff, dismiss(caseId, 1))).isEqualTo("DecideReportResponse");
            return caseId;
        }

        private static List<Object> casesOn(Map<String, Object> page) {
            return listOf(page.get("edges")).stream()
                    .map(edge -> map(map(edge.get("node")).get("reportCase")).get("id"))
                    .toList();
        }

        @Test
        void areListedNewestFirst_pageByPage() {
            String first = dismissed(author);
            String second = dismissed(account("report-a"));
            String third = dismissed(account("report-b"));

            Map<String, Object> newest = page("first: 2");
            assertThat(casesOn(newest)).containsExactly(third, second);
            assertThat(map(newest.get("pageInfo"))).containsEntry("hasNextPage", true);

            Object cursor = listOf(newest.get("edges")).getLast().get("cursor");
            Map<String, Object> older = page("first: 2, after: \"%s\"".formatted(cursor));
            assertThat(casesOn(older)).containsExactly(first);
            assertThat(map(older.get("pageInfo"))).containsEntry("hasNextPage", false);
        }

        @Test
        void costTheSameHoweverManyThereAre() {
            dismissed(author);
            page("first: 10");
            long one =
                    StatementCounter.preparedStatements(() -> page("first: 10")).count();
            for (String sub : List.of("report-a", "report-b", "report-c")) {
                dismissed(account(sub));
            }

            assertThat(StatementCounter.preparedStatements(() -> page("first: 10"))
                            .count())
                    .isEqualTo(one);
        }
    }
}
