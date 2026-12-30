package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.DONE;
import static com.wilton.playground.integration.ArchiveRaceSupport.outcome;
import static com.wilton.playground.integration.ArchiveRaceSupport.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameMediaService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.report.domain.ReportKind;
import com.wilton.playground.report.domain.ReportReason;
import com.wilton.playground.report.service.ReportService;
import com.wilton.playground.report.service.dto.ReportRequest;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;

class ReportRaceIntegrationTest extends AbstractReportIntegrationTest {

    @Autowired
    private ReportService reportService;

    @Autowired
    private GameService gameService;

    @Autowired
    private GameMediaService gameMediaService;

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private ResourceService resourceService;

    @Autowired
    private AdvisoryLock advisoryLock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private PlaygroundPrincipal authorPrincipal;
    private PlaygroundPrincipal reporterPrincipal;

    @BeforeEach
    void setUp() {
        authorPrincipal = principalOf(author, "report-author");
        reporterPrincipal = principalOf(reporter, "report-reporter");
    }

    private static PlaygroundPrincipal principalOf(Account account, String sub) {
        return principal(new Caller(account.tester(), account.id(), sub));
    }

    private enum Deletion {
        PICTURE,
        GAME_OF_THE_PICTURE,
        MESSAGE,
        PROFILE_PICTURE
    }

    private record Race(Upload upload, GameRowLockGate gate, Callable<String> report, Callable<String> delete) {}

    private Race race(Deletion deletion) {
        return switch (deletion) {
            case PICTURE -> {
                String game = loggedGame();
                Upload picture = addPicture(author, game);
                yield new Race(
                        picture,
                        holdingRow("game_media", picture.id()),
                        reporting(ReportKind.GAME_MEDIA, picture.id(), tokenOf(author, game)),
                        () -> outcome(
                                () -> gameMediaService.deleteGameMedia(Long.valueOf(picture.id()), authorPrincipal)));
            }
            case GAME_OF_THE_PICTURE -> {
                String game = loggedGame();
                Upload picture = addPicture(author, game);
                yield new Race(
                        picture,
                        holdingRow("game_media", picture.id()),
                        reporting(ReportKind.GAME_MEDIA, picture.id(), tokenOf(author, game)),
                        () -> outcome(() -> gameService.deleteGame(Long.valueOf(game), authorPrincipal)));
            }
            case MESSAGE -> {
                Upload picture = sendPicture(author, createChat("Friday", reporter), "Look");
                yield new Race(
                        picture,
                        holdingRow("chat_message", picture.id()),
                        reporting(ReportKind.CHAT_MESSAGE, picture.id(), null),
                        () -> outcome(
                                () -> chatMessageService.deleteMessage(Long.valueOf(picture.id()), authorPrincipal)));
            }
            case PROFILE_PICTURE -> {
                Upload picture = setProfilePicture(author);
                yield new Race(
                        picture,
                        GameRowLockGate.forOwnerSlot(
                                transactionManager,
                                advisoryLock,
                                jdbcTemplate,
                                UploadPurpose.USER_PROFILE_PICTURE,
                                author.id()),
                        reporting(ReportKind.PERSON, picture.id(), null),
                        () -> outcome(() ->
                                resourceService.deleteResource(Long.valueOf(picture.resourceId()), authorPrincipal)));
            }
        };
    }

    private GameRowLockGate holdingRow(String table, String id) {
        return GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                table,
                () -> jdbcTemplate.queryForObject(
                        "select id from " + table + " where id = ? for update", Long.class, Long.valueOf(id)));
    }

    private Callable<String> reporting(ReportKind kind, String id, String token) {
        return reporting(UUID.randomUUID(), kind, id, token, reporterPrincipal);
    }

    private Callable<String> reporting(
            UUID requestId, ReportKind kind, String id, String token, PlaygroundPrincipal principal) {
        ReportRequest request = new ReportRequest(requestId, kind, Long.valueOf(id), token, ReportReason.OTHER, null);
        return () -> outcome(() -> reportService.report(request, principal, BlockedUserContext.empty()));
    }

    @ParameterizedTest
    @EnumSource
    void aReportJustBeforeTheDelete_hasItsFile(Deletion deletion) throws Exception {
        Race race = race(deletion);

        try (GameRowLockGate gate = race.gate()) {
            assertThat(gate.runInQueueOrder(race.report(), race.delete())).containsExactly(DONE, DONE);
        }

        assertThat(onlyFileKey()).isEqualTo(race.upload().key());
        assertThat(isStored(race.upload())).isTrue();
    }

    @ParameterizedTest
    @EnumSource
    void aReportJustAfterTheDelete_hasNoFile_andNoneIsKept(Deletion deletion) throws Exception {
        Race race = race(deletion);

        try (GameRowLockGate gate = race.gate()) {
            assertThat(gate.runInQueueOrder(race.delete(), race.report()))
                    .containsExactly(DONE, deletion == Deletion.PROFILE_PICTURE ? DONE : "ResourceNotFoundException");
        }

        assertThat(jdbcTemplate.queryForList("select file_key from report where file_key is not null"))
                .isEmpty();
        assertThat(isStored(race.upload())).isFalse();
    }

    @Test
    void theSameRequestTwiceAtOnce_isOneReport() throws Exception {
        String game = loggedGame();
        Callable<String> report =
                reporting(UUID.randomUUID(), ReportKind.GAME, game, tokenOf(author, game), reporterPrincipal);

        try (GameRowLockGate gate = holdingRow("game", game)) {
            assertThat(gate.runInQueueOrder(report, report)).containsExactly(DONE, DONE);
        }

        assertThat(reports()).isEqualTo(1);
    }

    @Test
    void twoDecisionsAtOnce_tellTheReporterOnce() throws Exception {
        assertReported(reporter, report("userId: " + author.id()));
        String caseId = jdbcTemplate.queryForObject("select id from report_case", String.class);
        HttpGraphQlTester staff = authenticatedTesterWithRoles("report-staff", Map.of(CLIENT_ID, List.of("staff")));
        Account decider = new Account(staff, getCurrentUserId(staff));
        Callable<String> decision = () -> mutationTypename(
                decider,
                "decideReport(input: { caseId: %s, lastReportNumber: 1, decision: DISMISS })".formatted(caseId));

        try (GameRowLockGate gate = holdingRow("report_case", caseId)) {
            assertThat(gate.runInQueueOrder(decision, decision))
                    .containsExactly("DecideReportResponse", "DecideReportResponse");
        }

        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from notification where template = 'REPORT_DECIDED'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void twoPeopleReportingTheSameThingAtOnce_areTwoReportsOfOneCase() throws Exception {
        String game = loggedGame();
        String token = tokenOf(author, game);
        PlaygroundPrincipal second = principalOf(account("report-second"), "report-second");

        try (GameRowLockGate gate = holdingRow("game", game)) {
            assertThat(gate.runInQueueOrder(
                            reporting(UUID.randomUUID(), ReportKind.GAME, game, token, reporterPrincipal),
                            reporting(UUID.randomUUID(), ReportKind.GAME, game, token, second)))
                    .containsExactly(DONE, DONE);
        }

        assertThat(cases()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForList("select number from report order by number", Integer.class))
                .containsExactly(1, 2);
    }
}
