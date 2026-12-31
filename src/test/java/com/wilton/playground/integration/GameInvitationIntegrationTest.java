package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.ATHLETES_REMOVED;
import static com.wilton.playground.integration.RosterMutations.ATHLETE_ADDED;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static com.wilton.playground.integration.RosterMutations.withdrawInvitations;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameInvitationIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final long UNKNOWN_USER_ID = 999_999_999L;
    private static final String THREES = "{ basketball: { format: THREE_ON_THREE } }";
    private static final Duration IN_A_WEEK = Duration.ofDays(7);
    private static final String INVITED = "SendGameInvitationsResponse";
    private static final String WITHDRAWN = "WithdrawGameInvitationsResponse";

    private Account owner;
    private Account ann;
    private Account ben;

    @BeforeEach
    void setUpPeople() {
        owner = account("inv-owner");
        ann = account("inv-ann");
        ben = account("inv-ben");
    }

    @Nested
    class Inviting {

        @Test
        void aBatchWithEveryKindOfPerson_invitesSomeAndNamesTheOthers() {
            Account newcomer = account("inv-newcomer");
            Account blocked = account("inv-blocked");
            Account player = account("inv-player");
            Account editor = account("inv-editor");
            String gameId = privateGame();
            invite(gameId, ann, player);
            answers(player, sayIn(gameId));
            block(blocked, owner);
            assertThat(mutationTypename(
                            owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id())))
                    .isEqualTo("AddGameEditorResponse");
            long before = gameRevision(owner.tester(), gameId);

            List<Object> notInvited = notInvited(
                    gameId,
                    blocked.id(),
                    newcomer.id(),
                    UNKNOWN_USER_ID,
                    ann.id(),
                    player.id(),
                    owner.id(),
                    newcomer.id(),
                    editor.id(),
                    UNKNOWN_USER_ID);

            assertThat(notInvited)
                    .containsExactlyElementsOf(
                            asIds(blocked.id(), UNKNOWN_USER_ID, player.id(), owner.id(), editor.id()));
            assertThat(answersOf(gameId)).isEqualTo(answeredBy(newcomer, null, ann, null, player, "IN"));
            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before + 1);
            assertThat(toldOfAnInvitation()).containsExactlyInAnyOrder(ann.id(), player.id(), newcomer.id());
        }

        @Test
        void aBlockedPersonWhoWasInvitedBefore_isAnsweredLikeAnyoneElseWhoWas() {
            String gameId = privateGame();
            invite(gameId, ann);
            block(ann, owner);

            assertThat(notInvited(gameId, ann.id())).isEmpty();
        }

        @Test
        void isAPlaceWithoutAnAnswer_thatSaysWhoAsked_toTheInvitedPersonOnly() {
            String gameId = privateGame();
            invite(gameId, ann, ben);

            assertThat(ownPlace(ann, gameId))
                    .containsEntry("answer", null)
                    .containsEntry("invitedBy", Map.of("user", Map.of("id", asId(owner))));
            Map<String, Object> asOwner = game(owner, gameId, """
                    answers { count { in notAnswered } asked { invitedBy { user { id } } person { user { id } } } }
                    """);
            Map<String, Object> answers = map(asOwner.get("answers"));
            assertThat(map(answers.get("count"))).containsEntry("in", 0).containsEntry("notAnswered", 2);
            assertThat(listOf(answers.get("asked")))
                    .extracting(place -> map(place.get("person")))
                    .containsExactly(personOf(ann), personOf(ben));
            assertThat(listOf(answers.get("asked")))
                    .allSatisfy(place -> assertThat(place).containsEntry("invitedBy", null));
            assertThat(map(game(ann, gameId, "answers { asked { id } }").get("answers")))
                    .containsEntry("asked", null);
        }

        @Test
        void somebodyInABlockWithWhoAsked_seesNoName() {
            String gameId = privateGame();
            invite(gameId, ann);
            block(owner, ann);

            Map<String, Object> inviter = map(ownPlace(ann, gameId).get("invitedBy"));

            assertThat(inviter).containsEntry("user", null);
        }

        @Test
        void somebodyWhoSaidTheyCannot_changesNothing_andTellsNobody() {
            String gameId = privateGame();
            invite(gameId, ann);
            answers(ann, sayCannot(gameId));
            long before = gameRevision(owner.tester(), gameId);

            assertThat(notInvited(gameId, ann.id())).containsExactlyElementsOf(asIds(ann.id()));

            assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, "OUT"));
            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before);
            assertThat(toldOfAnInvitation()).containsExactly(ann.id());
        }

        @Test
        void toAGameThatIsOver_isRefused() {
            String gameId = createTennisSinglesGameAndGetId(owner.tester());
            invite(gameId, ben);
            assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("StartGameResponse");
            invite(gameId, account("inv-late"));
            assertThat(mutationTypename(owner, "endGame(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("EndGameResponse");

            assertRefused(owner, sendInvitations(gameId, ann.id()));
            assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, ben)));
            assertThat(mutationTypename(owner, "finalizeGameResults(input: { id: %s })".formatted(gameId)))
                    .isEqualTo("FinalizeGameResultsResponse");
            assertRefused(owner, sendInvitations(gameId, ann.id()));
        }

        @Test
        void isToldWithTheGameAndWhoAsked_whileTheyMaySeeTheGame() {
            String gameId = privateGame();
            invite(gameId, ann);
            awaitNotificationCount(ann.tester(), 1);

            assertThat(onlyNotice(ann))
                    .isEqualTo(Map.of(
                            "__typename",
                            "GameInvitationReceivedNotification",
                            "isRead",
                            false,
                            "inviter",
                            Map.of("id", asId(owner)),
                            "game",
                            Map.of("id", gameId)));

            withdraws(owner, gameId, ann);
            assertThat(onlyNotice(ann)).containsEntry("game", null);
        }
    }

    @Nested
    class Answering {

        @Test
        void withIn_putsThemIn_andWhoAskedHearsNothing() {
            String gameId = privateGame();
            invite(gameId, ann);

            answers(ann, sayIn(gameId));

            assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, "IN"));
            assertThat(toldThatSomebodyCannotCome()).isEmpty();
        }

        @Test
        void withCannot_isKept_andWhoAskedHearsIt() {
            String gameId = privateGame();
            invite(gameId, ann);

            answers(ann, sayCannot(gameId));

            assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, "OUT"));
            assertThat(toldThatSomebodyCannotCome()).containsExactly(owner.id());
        }

        @Test
        void byTakingThemselvesOffBeforeTheStart_isTheSameAsSayingTheyCannot() {
            String gameId = privateGame();
            invite(gameId, ann);

            assertThat(mutationTypename(ann, removeAthletes(gameId, placeOf(gameId, ann))))
                    .isEqualTo(ATHLETES_REMOVED);

            assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, "OUT"));
            assertThat(toldThatSomebodyCannotCome()).containsExactly(owner.id());
        }
    }

    @Nested
    class TakingAnInvitationBack {

        @Test
        void closesThePrivateGame_tellsNobody_andTheyCanBeInvitedAgain() {
            String gameId = privateGame();
            invite(gameId, ann, ben);
            answers(ben, sayCannot(gameId));

            withdraws(owner, gameId, ann, ben);

            assertThat(answersOf(gameId)).isEmpty();
            assertClosed(ann, gameId);
            assertClosed(ben, gameId);
            assertRefused(ann, sayIn(gameId));
            assertThat(toldOfAnInvitation()).containsExactlyInAnyOrder(ann.id(), ben.id());
            assertThat(allNoticesOf(ann)).isEqualTo(1);

            invite(gameId, ann);
            assertThat(reads(ann, gameId)).isTrue();
            assertThat(toldOfAnInvitation()).containsExactlyInAnyOrder(ann.id(), ann.id(), ben.id());
        }

        @Test
        void ofSomebodyWhoIsInOrWaits_isRefused_andNobodyLosesTheirPlace() {
            String gameId = comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, 1);
            Account cat = account("inv-cat");
            invite(gameId, ann, ben, cat);
            answers(ann, sayIn(gameId));
            answers(ben, sayIn(gameId));
            Map<Long, String> before = answeredBy(ann, "IN", ben, "WAITING", cat, null);
            assertThat(answersOf(gameId)).isEqualTo(before);

            assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, ann)));
            assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, ben)));
            assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, cat), placeOf(gameId, ann)));

            assertThat(answersOf(gameId)).isEqualTo(before);
        }

        @Test
        void again_isASuccess_andChangesNothing() {
            String gameId = privateGame();
            invite(gameId, ann);
            Object placeId = placeOf(gameId, ann);
            withdraws(owner, gameId, ann);
            long before = gameRevision(owner.tester(), gameId);

            assertThat(mutationTypename(owner, withdrawInvitations(gameId, placeId)))
                    .isEqualTo(WITHDRAWN);

            assertThat(gameRevision(owner.tester(), gameId)).isEqualTo(before);
        }

        @Test
        void leavesAPlaceInAnotherGameAlone() {
            String gameId = privateGame();
            String another = privateGame();
            invite(another, ann);

            assertThat(mutationTypename(owner, withdrawInvitations(gameId, placeOf(another, ann))))
                    .isEqualTo(WITHDRAWN);

            assertThat(answersOf(another)).isEqualTo(answeredBy(ann, null));
        }

        @Test
        void isOnlyForWhoRunsTheGame() {
            String gameId = comingGame(owner, THREES, "PUBLIC", IN_A_WEEK, null);
            invite(gameId, ann);

            assertRefused(ann, withdrawInvitations(gameId, placeOf(gameId, ann)));
            assertRefused(ben, withdrawInvitations(gameId, placeOf(gameId, ann)));
            assertRefused(ann, sendInvitations(gameId, ben.id()));

            assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, null));
        }
    }

    @Nested
    class InAGroupsGame {

        private GroupTestFixtures groups;
        private String groupId;
        private String gameId;
        private Account member;

        @BeforeEach
        void setUpGame() {
            groups = new GroupTestFixtures(owner.tester());
            groupId = groups.createGroup("Inviting Group");
            member = account("inv-member");
            groups.addMember(groupId, member.tester(), member.id());
            gameId = groups.firstGame(groups.createGameSeries(groupId));
        }

        @Test
        void anAdministratorInvites_andAMemberDoesNot() {
            assertThat(mayInvite(member, gameId)).isFalse();
            assertRefused(member, sendInvitations(gameId, ann.id()));

            groups.changeRole(groupId, member.id(), "ADMIN");
            assertThat(mayInvite(member, gameId)).isTrue();
            assertThat(mutationTypename(member, sendInvitations(gameId, ann.id())))
                    .isEqualTo(INVITED);
            assertThat(reads(ann, gameId)).isTrue();

            withdraws(member, gameId, ann);
            assertClosed(ann, gameId);
        }

        @Test
        void aMembersCannot_staysTheirAnswer_butTheirInvitationCanBeTakenBack() {
            invite(gameId, member);
            withdraws(owner, gameId, member);
            assertThat(reads(member, gameId)).isTrue();
            assertThat(notAnsweredBy(member)).contains(gameId);

            answers(member, sayCannot(gameId));

            assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, member)));
            assertThat(answersOf(gameId)).containsEntry(member.id(), "OUT");
        }

        @Test
        void aMemberTakenOff_stillOpensIt_andSomebodyInvitedDoesNot() {
            invite(gameId, member, ann);

            takesOff(gameId, member);
            takesOff(gameId, ann);

            assertThat(reads(member, gameId)).isTrue();
            assertClosed(ann, gameId);
        }
    }

    @Test
    void aLeaguesGame_takesNoInvitations_andNoneBack() {
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
        String leagueId = leagues.createLeague(leagues.createOrganization("Inviting Org"), "Inviting League", "PUBLIC");
        String seasonId = leagues.createSeason(leagueId);
        String home = leagues.createTeam(seasonId, "Home");
        leagues.addMember(leagueId, ann.tester(), ann.id());
        leagues.addPlayerToTeam(home, leagues.memberId(leagueId, ann.id()));
        String gameId = leagues.scheduleGame(seasonId, home, leagues.createTeam(seasonId, "Away"), "PUBLIC");

        assertThat(mayInvite(owner, gameId)).isFalse();
        assertRefused(owner, sendInvitations(gameId, ben.id()));
        assertRefused(owner, withdrawInvitations(gameId, placeOf(gameId, ann)));

        assertThat(answersOf(gameId)).isEqualTo(answeredBy(ann, null));
        assertThat(toldOfAnInvitation()).isEmpty();
    }

    @Nested
    class WhoOpensAPrivateGame {

        private String gameId;

        @BeforeEach
        void setUpGame() {
            gameId = privateGame();
            invite(gameId, ann);
        }

        @Test
        void whoWasInvited_whateverTheyAnswer_andNobodyElse() {
            assertThat(reads(ann, gameId)).isTrue();

            answers(ann, sayIn(gameId));
            assertThat(reads(ann, gameId)).isTrue();

            answers(ann, sayCannot(gameId));
            assertThat(reads(ann, gameId)).isTrue();
            answers(ann, sayIn(gameId));

            assertClosed(ben, gameId);
            assertRefused(ben, sayIn(gameId));
        }

        @Test
        void whoWasInvitedAndPlayed_butNotAfterTheyTookThemselvesOffAStartedGame() {
            answers(ann, sayIn(gameId));
            starts(gameId);
            assertThat(reads(ann, gameId)).isTrue();

            assertThat(mutationTypename(ann, removeAthletes(gameId, placeOf(gameId, ann))))
                    .isEqualTo(ATHLETES_REMOVED);

            assertThat(answersOf(gameId)).isEmpty();
            assertClosed(ann, gameId);
        }

        @Test
        void notWhoWasTakenOffByAnOrganizer() {
            answers(ann, sayIn(gameId));

            takesOff(gameId, ann);

            assertClosed(ann, gameId);
        }

        @Test
        void whoWasInvited_joinsAStartedGame() {
            String singles = comingGame(owner, TENNIS_SINGLES, "PRIVATE", IN_A_WEEK, null);
            invite(singles, ann);
            starts(singles);

            assertThat(mutationTypename(ann, addToSingles(singles, ann.id()))).isEqualTo(ATHLETE_ADDED);
            assertRefused(ben, addToSingles(singles, ben.id()));
            assertThat(answersOf(singles)).isEqualTo(answeredBy(ann, "IN"));
        }
    }

    @Nested
    class Lists {

        @Test
        void notAnsweredByMe_hasAnInvitationUntilItIsAnswered_andWhileTheGameIsAhead() {
            String answered = privateGame();
            String open = privateGame();
            String past = privateGame();
            Stream.of(answered, open, past).forEach(gameId -> invite(gameId, ann));
            answers(ann, sayCannot(answered));
            moveStart(past, Instant.now().minusSeconds(60));

            assertThat(notAnsweredBy(ann)).containsExactly(open);
            assertThat(notAnsweredBy(owner)).isEmpty();
            assertThat(notAnsweredBy(ben)).isEmpty();
        }

        @Test
        void notAnsweredByMe_hasTheGamesOfTheViewersGroups_untilTheyAnswer() {
            GroupTestFixtures groups = new GroupTestFixtures(owner.tester());
            String groupId = groups.createGroup("Silent Group");
            groups.addMember(groupId, ann.tester(), ann.id());
            String gameId = groups.firstGame(groups.createSeriesOfOneGame(groupId));

            assertThat(notAnsweredBy(ann)).containsExactly(gameId);
            assertThat(notAnsweredBy(ben)).isEmpty();

            answers(ann, sayIn(gameId));
            assertThat(notAnsweredBy(ann)).isEmpty();
        }

        @Test
        void myGames_hasAnInvitation_untilTheySayTheyCannot() {
            String gameId = privateGame();
            invite(gameId, ann);

            assertThat(listed(ann, "myGames")).containsExactly(gameId);
            assertThat(listed(owner, "myGames")).containsExactly(gameId);

            answers(ann, sayCannot(gameId));
            assertThat(listed(ann, "myGames")).isEmpty();
        }

        @Test
        void inABlockWithTheOwner_anOpenInvitationIsInNoList_andAGameTheyAreInStays() {
            String open = privateGame();
            String answered = privateGame();
            Stream.of(open, answered).forEach(gameId -> invite(gameId, ann));
            answers(ann, sayIn(answered));

            block(ann, owner);

            assertThat(notAnsweredBy(ann)).isEmpty();
            assertThat(listed(ann, "myGames")).containsExactly(answered);
        }
    }

    private String privateGame() {
        return comingGame(owner, THREES, "PRIVATE", IN_A_WEEK, null);
    }

    private void invite(String gameId, Account... people) {
        assertThat(notInvited(gameId, Arrays.stream(people).map(Account::id).toArray(Long[]::new)))
                .isEmpty();
    }

    private List<Object> notInvited(String gameId, Long... userIds) {
        Map<String, Object> sent =
                mutation(owner, sendInvitations(gameId, userIds), "... on %s { notInvited }".formatted(INVITED));
        assertThat(sent).containsEntry("__typename", INVITED);
        return List.copyOf((List<?>) sent.get("notInvited"));
    }

    private static String sendInvitations(String gameId, Long... userIds) {
        return "sendGameInvitations(input: { gameId: %s, userIds: [%s] })"
                .formatted(gameId, String.join(", ", asIds(userIds)));
    }

    private void withdraws(Account organizer, String gameId, Account... people) {
        Object[] placeIds =
                Arrays.stream(people).map(person -> placeOf(gameId, person)).toArray();
        assertThat(mutationTypename(organizer, withdrawInvitations(gameId, placeIds)))
                .isEqualTo(WITHDRAWN);
    }

    private void takesOff(String gameId, Account person) {
        assertThat(mutationTypename(owner, removeAthletes(gameId, placeOf(gameId, person))))
                .isEqualTo(ATHLETES_REMOVED);
    }

    private static void answers(Account person, String call) {
        assertThat(mutationTypename(person, call)).isEqualTo(ANSWERED);
    }

    private static Map<Long, String> answeredBy(Object... accountsAndAnswers) {
        Map<Long, String> answers = new HashMap<>();
        for (int i = 0; i < accountsAndAnswers.length; i += 2) {
            answers.put(((Account) accountsAndAnswers[i]).id(), (String) accountsAndAnswers[i + 1]);
        }
        return answers;
    }

    private Long placeOf(String gameId, Account person) {
        return rosters.placeOf(gameId, person.id());
    }

    private void starts(String gameId) {
        moveStart(gameId, Instant.now().minusSeconds(60));
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
    }

    private void moveStart(String gameId, Instant start) {
        jdbcTemplate.update("UPDATE game SET start_date = ? WHERE id = ?", Timestamp.from(start), Long.valueOf(gameId));
    }

    private static Map<String, Object> game(Account viewer, String gameId, String selection) {
        return field(body(viewer, RosterQueries.ofGame(gameId, selection)), "game");
    }

    private static Map<String, Object> ownPlace(Account viewer, String gameId) {
        return map(game(viewer, gameId, "viewerAthlete { answer invitedBy { user { id } } }")
                .get("viewerAthlete"));
    }

    private static boolean mayInvite(Account viewer, String gameId) {
        return (boolean) game(viewer, gameId, "can(action: INVITE)").get("can");
    }

    private static boolean reads(Account viewer, String gameId) {
        Map<String, Object> data =
                map(body(viewer, RosterQueries.ofGame(gameId, "")).get("data"));
        return data != null && data.get("game") != null;
    }

    private void assertClosed(Account viewer, String gameId) {
        assertThat(refusal(body(viewer, RosterQueries.ofGame(gameId, "")), "game"))
                .as("the answer for a game that never existed")
                .isEqualTo(refusal(body(viewer, RosterQueries.ofGame("999999999", "")), "game"));
        assertThat(listed(viewer, "myGames")).doesNotContain(gameId);
        assertThat(notAnsweredBy(viewer)).doesNotContain(gameId);
    }

    private static List<String> notAnsweredBy(Account viewer) {
        return listed(viewer, "notAnsweredByMe");
    }

    private static List<String> listed(Account viewer, String filter) {
        return viewer.tester()
                .document("query { games(input: { %s: true }, first: 50) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static Map<String, Object> onlyNotice(Account viewer) {
        List<Map<String, Object>> edges =
                listOf(field(body(viewer, """
                        { notifications(first: 10) { edges { node {
                          __typename isRead
                          ... on GameInvitationReceivedNotification { inviter { id } game { id } }
                        } } } }
                        """), "notifications").get("edges"));
        assertThat(edges).hasSize(1);
        return map(edges.getFirst().get("node"));
    }

    private List<Long> toldOfAnInvitation() {
        return toldWith("GAME_INVITATION_RECEIVED");
    }

    private List<Long> toldThatSomebodyCannotCome() {
        return toldWith("ATHLETE_CANNOT_COME");
    }

    private int allNoticesOf(Account person) {
        return Objects.requireNonNull(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM notification WHERE user_id = ?", Integer.class, person.id()));
    }

    private static Map<String, Object> personOf(Account account) {
        return Map.of("user", Map.of("id", asId(account)));
    }

    private static String asId(Account account) {
        return account.id().toString();
    }

    private static List<String> asIds(Long... userIds) {
        return Stream.of(userIds).map(String::valueOf).toList();
    }
}
