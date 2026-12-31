package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.league.casual.service.SeriesRegulars;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class OnAfterAllIntegrationTest extends AbstractSeriesIntegrationTest {

    @Autowired
    private SeriesRegulars seriesRegulars;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private GameWriteGate gameWriteGate;

    @Autowired
    private GameCommands gameCommands;

    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpMembers() {
        ann = member("ann");
        ben = member("ben");
        cat = member("cat");
    }

    @Test
    void theNoteIsShownOnACancelledGame_andGoneOnceItIsOnAfterAll() {
        String gameId = lastGame("places: 4");
        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("SCHEDULED", null));

        does(admin, cancel(gameId, "The field is under water"));
        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("CANCELLED", "The field is under water"));

        does(admin, resume(gameId));
        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("SCHEDULED", null));

        does(admin, cancel(gameId, "  "));
        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("CANCELLED", null));
    }

    @Test
    void cancelledAndOnAfterAll_areToldToWhoIsInWaitsOrHasNotAnswered_butNotToWhoCannotOrDidIt() {
        Account dan = member("dan");
        Account eve = account("on-after-all-eve");
        String gameId = lastGame("places: 1");
        says(ann, sayIn(gameId));
        says(ben, sayIn(gameId));
        says(dan, sayCannot(gameId));
        invite(eve, gameId);
        assertThat(waitingIn(gameId)).containsExactly(ben.id());

        does(admin, cancel(gameId, null));
        assertThat(toldWith("GAME_CANCELLED")).containsExactlyElementsOf(ids(ann, ben, cat, eve));
        does(admin, resume(gameId));

        assertThat(toldWith("GAME_RESUMED")).containsExactlyElementsOf(ids(ann, ben, cat, eve));
        assertThat(answersOf(gameId))
                .containsOnly(
                        entry(ann.id(), "IN"),
                        entry(ben.id(), "WAITING"),
                        entry(dan.id(), "OUT"),
                        entry(eve.id(), null));
        assertThat(ann.tester()
                        .document("query { notifications(first: 1) { edges { node {"
                                + " ... on GameResumedNotification { game { id } } } } } }")
                        .execute()
                        .path("notifications.edges[0].node.game.id")
                        .entity(String.class)
                        .get())
                .isEqualTo(gameId);
    }

    @Test
    void whoMayNotSeeTheGameAnyMore_isNotToldOfIt() {
        String gameId = lastGame("places: 4");
        says(ann, sayIn(gameId));
        does(ann, leaveTheGroup());
        invite(cat, gameId);
        groups.removeMember(groupId, cat.id());

        does(admin, cancel(gameId, null));

        assertThat(toldWith("GAME_CANCELLED")).containsExactly(ben.id());
    }

    @Test
    void twoAdministratorsCancelAtOnce_theirPlayersAreToldOnce() throws Exception {
        Account other = member("other");
        groups.changeRole(groupId, other.id(), "ADMIN");
        String gameId = lastGame("places: 4");
        says(ann, sayIn(gameId));

        List<String> answers = whileTheGameIsBusy(
                gameId,
                () -> mutationTypename(admin, cancel(gameId, "Rain")),
                () -> mutationTypename(other, cancel(gameId, "Snow")));

        assertThat(answers).containsExactly("CancelGameResponse", "RefusedError");
        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("CANCELLED", "Rain"));
        assertThat(toldWith("GAME_CANCELLED")).containsExactlyElementsOf(ids(ann, ben, cat, other));
    }

    @Test
    void somebodyAnswersWhileTheGameIsCancelled_isInOnlyIfTheyWereFirst() throws Exception {
        String cancelledFirst = lastGame("places: 4");
        String answeredFirst = lastGame("places: 4");

        assertThat(whileTheGameIsBusy(
                        cancelledFirst,
                        () -> mutationTypename(admin, cancel(cancelledFirst, null)),
                        () -> mutationTypename(ann, sayIn(cancelledFirst))))
                .containsExactly("CancelGameResponse", "RefusedError");
        assertThat(whileTheGameIsBusy(
                        answeredFirst,
                        () -> mutationTypename(ann, sayIn(answeredFirst)),
                        () -> mutationTypename(admin, cancel(answeredFirst, null))))
                .containsExactly("AnswerGameResponse", "CancelGameResponse");

        assertThat(answersOf(cancelledFirst)).isEmpty();
        assertThat(answersOf(answeredFirst)).isEqualTo(Map.of(ann.id(), "IN"));
    }

    @Test
    void somebodyLeftTheGroupWhileTheGameWasCancelled_soWhoWaitedIsInOnceItIsOnAfterAll() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);

        does(ann, leaveTheGroup());
        does(admin, resume(gameId));

        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
        assertThat(toldWith("GAME_RESUMED")).containsExactlyElementsOf(ids(ben, cat));
    }

    @Test
    void somebodyLeavesTheGroupWhileTheGameIsOnAfterAll_isNotInItEitherWay() throws Exception {
        String leftFirst = cancelledWithOneInAndBenWaiting(ann);
        String resumedFirst = cancelledWithOneInAndBenWaiting(cat);

        assertThat(whileTheGroupIsBusy(
                        () -> mutationTypename(ann, leaveTheGroup()), () -> mutationTypename(admin, resume(leftFirst))))
                .containsExactly("LeaveCommunityResponse", "ResumeGameResponse");
        assertThat(whileTheGroupIsBusy(
                        () -> mutationTypename(admin, resume(resumedFirst)),
                        () -> mutationTypename(cat, leaveTheGroup())))
                .containsExactly("ResumeGameResponse", "LeaveCommunityResponse");

        assertThat(answersOf(leftFirst)).isEqualTo(Map.of(ben.id(), "IN"));
        assertThat(answersOf(resumedFirst)).isEqualTo(Map.of(ben.id(), "IN"));
    }

    @Test
    void theWeeklyGameGotMorePlacesWhileOneWasCancelled_soWhoWaitedIsInOnceItIsOnAfterAll() {
        String seriesId = weekly("places: 1");
        String gameId = groups.comingGames(seriesId).getLast();
        says(ann, sayIn(gameId));
        says(ben, sayIn(gameId));
        does(admin, cancel(gameId, null));
        does(admin, "updateGameSeries(input: { seriesId: %s, places: 4 })".formatted(seriesId));
        assertThat(waitingIn(gameId)).containsExactly(ben.id());

        does(admin, resume(gameId));

        assertThat(answersOf(gameId)).isEqualTo(Map.of(ann.id(), "IN", ben.id(), "IN"));
    }

    @Test
    void whoClosedTheirAccountMeanwhile_isNotInItAgain() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);

        seriesRegulars.closeAccount(ann.id());
        does(admin, resume(gameId));

        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
    }

    @Test
    void onAfterAll_isOnlyForACancelledGameWhoseStartIsAhead() {
        String coming = lastGame("places: 4");
        String passed = lastGame("places: 4");
        does(admin, cancel(passed, null));
        assertThat(isOfferedOnAfterAll(passed)).isTrue();
        rosters.letTheStartPass(passed);

        assertThat(isOfferedOnAfterAll(coming)).isFalse();
        assertThat(isOfferedOnAfterAll(passed)).isFalse();
        assertRefused(admin, resume(coming));
        assertRefused(admin, resume(passed));

        assertThat(statusAndNote(passed)).isEqualTo(statusAndNote("CANCELLED", null));
        assertThat(toldWith("GAME_RESUMED")).isEmpty();
    }

    @Test
    void aGameRainedOutYesterday_isOnAgainNextWeek_andEverybodyIsAskedAgain() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);
        startIs(gameId, LocalDate.now(NEW_YORK).minusDays(1).atTime(19, 0));
        LocalDateTime nextWeek = LocalDate.now(NEW_YORK).plusDays(7).atTime(19, 0);

        resumeAndMove(gameId, nextWeek);

        assertThat(field(body(ben, "query { game(id: %s) { gameStatus localStart } }".formatted(gameId)), "game"))
                .isEqualTo(Map.of("gameStatus", "SCHEDULED", "localStart", nextWeek.toString()));
        assertThat(answersOf(gameId).values()).hasSize(2).containsOnlyNulls();
        assertThat(toldWith("GAME_RESCHEDULED")).containsExactlyElementsOf(ids(ann, ben, cat));
        assertThat(toldWith("GAME_RESUMED")).isEmpty();
    }

    @Test
    void aGameThatIsOnAgainLaterThatDay_keepsTheAnswers_andWhoWaitedGetsAPlaceThatCameFree() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);
        does(ann, leaveTheGroup());
        LocalDateTime later = localStart(gameId).plusHours(2);

        resumeAndMove(gameId, later);

        assertThat(localStart(gameId)).isEqualTo(later);
        assertThat(answersOf(gameId)).isEqualTo(Map.of(ben.id(), "IN"));
        assertThat(toldWith("GAME_RESCHEDULED")).containsExactlyElementsOf(ids(ben, cat));
    }

    @Test
    void onAgainAtTheTimeItHad_isToldAsOnAfterAll() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);

        resumeAndMove(gameId, localStart(gameId));

        assertThat(toldWith("GAME_RESUMED")).containsExactlyElementsOf(ids(ann, ben, cat));
        assertThat(toldWith("GAME_RESCHEDULED")).isEmpty();
    }

    @Test
    void aGameWithAResult_orANewStartThatHasPassed_isNotOnAgain() {
        String gameId = cancelledWithOneInAndBenWaiting(ann);
        LocalDateTime yesterday = LocalDate.now(NEW_YORK).minusDays(1).atTime(19, 0);
        assertThatThrownBy(() -> resumeAndMove(gameId, yesterday)).isInstanceOf(InputNotAcceptedException.class);
        startIs(gameId, yesterday);
        assertThatThrownBy(() -> resumeAndMove(gameId, yesterday)).isInstanceOf(InputNotAcceptedException.class);

        jdbcTemplate.update(
                "INSERT INTO game_result (id, reported_by_id, reported_at) VALUES (?, ?, now())",
                Long.valueOf(gameId),
                admin.id());
        assertThatThrownBy(() -> resumeAndMove(gameId, yesterday.plusDays(8))).isInstanceOf(WrongStateException.class);

        assertThat(statusAndNote(gameId)).isEqualTo(statusAndNote("CANCELLED", null));
    }

    @Test
    void aPlayerOfAPickupGameWhoWasInvitedAndAnswered_isToldOnce() {
        String gameId = comingGame(admin, TENNIS_SINGLES, "PRIVATE", Duration.ofDays(3), 4);
        does(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, ann.id()));
        says(ann, sayIn(gameId));

        does(admin, cancel(gameId, null));

        assertThat(toldWith("GAME_CANCELLED")).containsExactly(ann.id());
    }

    private void resumeAndMove(String gameId, LocalDateTime localStart) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> gameCommands.resumeAndMove(
                        gameWriteGate.lockForWrite(Long.valueOf(gameId)).orElseThrow(), admin.id(), localStart));
    }

    private void startIs(String gameId, LocalDateTime localStart) {
        jdbcTemplate.update(
                "UPDATE game SET start_date = ?, end_date = ? WHERE id = ?",
                localStart.atZone(NEW_YORK).toOffsetDateTime(),
                localStart.plusHours(1).atZone(NEW_YORK).toOffsetDateTime(),
                Long.valueOf(gameId));
    }

    private LocalDateTime localStart(String gameId) {
        return LocalDateTime.parse((String)
                field(body(ben, "query { game(id: %s) { localStart } }".formatted(gameId)), "game")
                        .get("localStart"));
    }

    private List<String> whileTheGameIsBusy(String gameId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate =
                new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private String lastGame(String fields) {
        return groups.comingGames(weekly(fields)).getLast();
    }

    private String cancelledWithOneInAndBenWaiting(Account player) {
        String gameId = lastGame("places: 1");
        says(player, sayIn(gameId));
        says(ben, sayIn(gameId));
        does(admin, cancel(gameId, null));
        return gameId;
    }

    private static String cancel(String gameId, String note) {
        return note == null
                ? "cancelGame(input: { gameId: %s })".formatted(gameId)
                : "cancelGame(input: { gameId: %s, note: \"%s\" })".formatted(gameId, note);
    }

    private static String resume(String gameId) {
        return "resumeGame(input: { gameId: %s })".formatted(gameId);
    }

    private String leaveTheGroup() {
        return MemberTestFixtures.leave("groupId", groupId);
    }

    private static List<Long> ids(Account... accounts) {
        return Arrays.stream(accounts).map(Account::id).sorted().toList();
    }

    private boolean isOfferedOnAfterAll(String gameId) {
        return (boolean) field(body(admin, "query { game(id: %s) { can(action: RESUME) } }".formatted(gameId)), "game")
                .get("can");
    }

    private Map<String, Object> statusAndNote(String gameId) {
        return field(body(ben, "query { game(id: %s) { gameStatus cancelNote } }".formatted(gameId)), "game");
    }

    private static Map<String, Object> statusAndNote(String status, String note) {
        Map<String, Object> expected = new HashMap<>();
        expected.put("gameStatus", status);
        expected.put("cancelNote", note);
        return expected;
    }
}
