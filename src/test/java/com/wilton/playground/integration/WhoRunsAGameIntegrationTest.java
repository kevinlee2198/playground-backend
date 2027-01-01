package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WhoRunsAGameIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final List<String> RUNNING =
            List.of("UPDATE", "START", "INVITE", "ADD_PARTICIPANTS", "MODERATE_MEDIA", "DELETE");
    private static final List<String> WITH_THE_TEAMS = List.of(
            "START", "MANAGE_SIDES", "ADD_TEAM", "UPDATE", "INVITE", "ADD_PARTICIPANTS", "DELETE", "MANAGE_EDITORS");
    private static final int MANY_GAMES = 6;
    private static final String MANAGING_EDITORS = "MANAGE_EDITORS";
    private static final String CHOOSING_WHO_SEES_IT = "SET_VISIBILITY";

    private Account admin;
    private Account owner;
    private Account editor;
    private Account invitee;
    private Account newcomer;

    @BeforeEach
    void setUpPeople() {
        admin = account("runs-admin");
        owner = account("runs-owner");
        editor = account("runs-editor");
        invitee = account("runs-invitee");
        newcomer = account("runs-newcomer");
    }

    @Nested
    class InALeague {

        private LeagueTestFixtures leagues;
        private String leagueId;
        private Scene scene;

        @BeforeEach
        void aCaptainOwnsAGameOfTheLeague() {
            leagues = new LeagueTestFixtures(admin.tester());
            leagueId = leagues.createLeague(leagues.createOrganization("Runs Org"), "Runs League", "PUBLIC");
            String seasonId = leagues.createSeason(leagueId);
            String homeId = leagues.createTeam(seasonId, "Home");
            leagues.addMember(leagueId, owner.tester(), owner.id());
            leagues.rosterAndCaptain(homeId, leagues.memberId(leagueId, owner.id()), owner.id());
            String gameId = leagues.scheduleGame(seasonId, homeId, leagues.createTeam(seasonId, "Away"), "PUBLIC");
            GameRolesByHand.makeOwner(jdbcTemplate, gameId, owner.id());
            GameRolesByHand.makeEditor(jdbcTemplate, gameId, editor.id());
            scene = sceneOf(gameId, leagues.sideId(gameId, "Away"), RosterTestFixtures.NO_PLACE);
        }

        @Test
        void anAdminWhoDoesNotPlay_runsIt() {
            assertThat(offered(admin, scene))
                    .containsExactly("UPDATE", "START", "ADD_PARTICIPANTS", "MODERATE_MEDIA", "DELETE");
            assertMayRun(admin, scene);
        }

        @Test
        void aCaptainWhoOwnsIt_andAnEditor_doNot() {
            for (Account person : List.of(owner, editor)) {
                assertThat(offered(person, scene)).isEmpty();
                assertMayNotRun(person, scene);
            }
        }

        @Test
        void nobodyNamesEditors() {
            for (Account person : List.of(admin, owner, editor)) {
                assertRefused(person, nameAnEditor(scene));
            }
        }

        @Test
        void onceTheLeagueIsUnlisted_nobodyChoosesWhoSeesIt_andTheRestStays() {
            assertThat(offered(admin, scene, List.of(CHOOSING_WHO_SEES_IT))).containsExactly(CHOOSING_WHO_SEES_IT);

            setLeague("UNLISTED");

            assertThat(offered(admin, scene, List.of(CHOOSING_WHO_SEES_IT, "UPDATE")))
                    .containsExactly("UPDATE");
            assertRefused(admin, chooseWhoSeesIt(scene, "PRIVATE"));
            change(admin, describe(scene));

            setLeague("PUBLIC");

            change(admin, chooseWhoSeesIt(scene, "PRIVATE"));
        }

        private void setLeague(String visibility) {
            change(admin, "updateLeague(input: { leagueId: %s, visibility: %s })".formatted(leagueId, visibility));
        }
    }

    @Nested
    class InAGroup {

        private GroupTestFixtures groups;
        private String groupId;
        private Scene scene;

        @BeforeEach
        void aMemberOwnsAGameOfTheGroup() {
            groups = new GroupTestFixtures(admin.tester());
            groupId = groups.createGroup("Runs Group");
            for (Account member : List.of(owner, editor)) {
                groups.addMember(groupId, member.tester(), member.id());
            }
            String gameId = plannedInTheGroup();
            change(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id()));
            change(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invitee.id()));
            scene = sceneOf(
                    gameId,
                    RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Away")),
                    rosters.placeOf(gameId, invitee.id()));
        }

        @Test
        void aMemberWhoOwnsIt_runsIt_andNamesEditors() {
            assertThat(offered(owner, scene, withEditors())).containsExactlyElementsOf(withEditors());
            assertThat(invitationsSeenBy(owner, scene)).containsExactly(scene.invitedPlace());
            change(owner, nameAnEditor(scene));
            assertMayRun(owner, scene);
        }

        @Test
        void anAdmin_runsIt_andNamesEditors() {
            assertThat(offered(admin, scene, withEditors())).containsExactlyElementsOf(withEditors());
            assertThat(invitationsSeenBy(admin, scene)).containsExactly(scene.invitedPlace());
            change(admin, nameAnEditor(scene));
            assertMayRun(admin, scene);
        }

        @Test
        void anAdminWhoLeft_runsNothing() {
            Account formerAdmin = groupMember("runs-former-admin");
            groups.changeRole(groupId, formerAdmin.id(), "ADMIN");
            change(formerAdmin, describe(scene));

            change(formerAdmin, MemberTestFixtures.leave("groupId", groupId));

            assertMayNotRun(formerAdmin, scene);
            assertRefused(formerAdmin, nameAnEditor(scene));
        }

        @Test
        void aMemberWhoPlays_makesTheTeams_startsIt_entersTheScore_andEndsIt() {
            Account player = groupMember("runs-player");
            Account teammate = groupMember("runs-teammate");
            String gameId = plannedInTheGroup();
            for (Account each : List.of(player, teammate)) {
                change(each, RosterMutations.sayIn(gameId));
            }
            Long place = rosters.placeOf(gameId, teammate.id());

            change(player, RosterMutations.addSide(gameId, "Dark", player.id()));
            change(player, RosterMutations.addSide(gameId, "Light"));
            Sides teams = sidesOf(gameId);
            change(player, RosterMutations.moveAthlete(place, teams.first()));
            change(player, RosterMutations.moveAthlete(place, teams.second()));
            assertThat(rosters.membersOfTeam(teams.first())).containsExactly(player.id());
            assertThat(rosters.membersOfTeam(teams.second())).containsExactly(teammate.id());

            change(player, start(gameId));
            change(player, saveGameScore(teams, "{ points: 21 }", "{ points: 15 }"));
            change(player, end(gameId));
        }

        @Test
        void aMemberWhoPlays_movesThemselvesOntoAFullTeam_andWhoIsNoMemberDoesNot() {
            Account player = groupMember("runs-player");
            List<Account> partners = List.of(groupMember("runs-first"), groupMember("runs-second"));
            String gameId = new GroupTestFixtures(owner.tester()).planGame(groupId, "{ tennis: { format: DOUBLES } }");
            change(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, invitee.id()));
            for (Account each : List.of(player, invitee, partners.getFirst(), partners.getLast())) {
                change(each, RosterMutations.sayIn(gameId));
            }
            change(player, RosterMutations.addSide(gameId, "Light", player.id(), invitee.id()));
            change(
                    player,
                    RosterMutations.addSide(
                            gameId,
                            "Dark",
                            partners.getFirst().id(),
                            partners.getLast().id()));
            Long full = sidesOf(gameId).second();
            rosters.letTheStartPass(gameId);

            assertThat(movesOffered(player, gameId)).containsExactly(true, List.of(false, false));
            assertThat(movesOffered(invitee, gameId)).containsExactly(false, List.of(false, false));
            assertRefused(invitee, RosterMutations.moveAthlete(rosters.placeOf(gameId, invitee.id()), full));
            change(player, RosterMutations.moveAthlete(rosters.placeOf(gameId, player.id()), full));

            assertThat(rosters.membersOfTeam(full))
                    .containsExactlyInAnyOrder(
                            player.id(),
                            partners.getFirst().id(),
                            partners.getLast().id());
        }

        private static List<Object> movesOffered(Account person, String gameId) {
            Map<String, Object> game = field(
                    body(
                            person,
                            "{ game(id: %s) { can(action: MANAGE_SIDES) sides { can(action: JOIN) } } }"
                                    .formatted(gameId)),
                    "game");
            return List.of(
                    game.get("can"),
                    listOf(game.get("sides")).stream()
                            .map(side -> side.get("can"))
                            .toList());
        }

        @Test
        void aMemberWhoPlays_isOfferedToStartItAndToMakeTheTeams_andNoMore() {
            Account player = groupMember("runs-player");
            change(player, RosterMutations.sayIn(scene.gameId()));

            assertThat(offered(player, scene, WITH_THE_TEAMS)).containsExactly("START", "MANAGE_SIDES", "ADD_TEAM");
        }

        @Test
        void aMemberWhoPlays_putsNobodyIn_takesNobodyOff_andRunsNothingElse() {
            Account player = groupMember("runs-player");
            Account teammate = groupMember("runs-teammate");
            String gameId = scene.gameId();
            for (Account each : List.of(player, teammate)) {
                change(each, RosterMutations.sayIn(gameId));
            }
            for (String guest : List.of("Dave", "Ed")) {
                change(player, RosterMutations.addGuestToSingles(gameId, guest));
            }

            for (String call : List.of(
                    RosterMutations.addGuestToSingles(gameId, "Third"),
                    RosterMutations.addToTeam(gameId, scene.awayId(), newcomer.id()),
                    RosterMutations.addSide(gameId, "New", newcomer.id()),
                    RosterMutations.addSide(gameId, "New", teammate.id(), invitee.id()),
                    RosterMutations.moveAthlete(scene.invitedPlace(), scene.awayId()),
                    RosterMutations.removeAthletes(gameId, rosters.placeOf(gameId, teammate.id())),
                    RosterMutations.removeSide(scene.awayId()),
                    describe(scene),
                    nameAnEditor(scene),
                    delete(scene))) {
                assertRefused(player, call);
            }
            assertThat(rosters.sidesOf(Long.valueOf(gameId))).containsExactly(Long.valueOf(scene.awayId()));
        }

        @Test
        void whoDoesNotPlay_neitherStartsIt_norMakesTheTeams() {
            Account absent = groupMember("runs-absent");
            Account teammate = groupMember("runs-teammate");
            change(absent, RosterMutations.sayCannot(scene.gameId()));
            change(teammate, RosterMutations.sayIn(scene.gameId()));
            change(invitee, RosterMutations.sayIn(scene.gameId()));
            Long place = rosters.placeOf(scene.gameId(), teammate.id());

            for (Account person : List.of(absent, invitee)) {
                assertThat(offered(person, scene, WITH_THE_TEAMS)).isEmpty();
                assertRefused(person, start(scene.gameId()));
                assertRefused(person, RosterMutations.addSide(scene.gameId(), "New"));
                assertRefused(person, RosterMutations.moveAthlete(place, scene.awayId()));
            }
        }

        @Test
        void inAList_whatAMemberWhoPlaysMayDo_costsNoMoreThanAnyOtherAction() {
            Account player = groupMember("runs-player");
            change(player, RosterMutations.sayIn(scene.gameId()));
            for (int games = 1; games < MANY_GAMES; games++) {
                change(player, RosterMutations.sayIn(plannedInTheGroup()));
            }

            assertThat(statementsToList(MANY_GAMES, player, WITH_THE_TEAMS))
                    .isEqualTo(statementsToList(MANY_GAMES, player, List.of("UPDATE")));
        }

        private long statementsToList(int games, Account reader, List<String> actions) {
            String selection = actions.stream()
                    .map(action -> "%1$s: can(action: %1$s)".formatted(action))
                    .collect(Collectors.joining(" ", "answers { cannot { id } } ", ""));
            return StatementCounter.preparedStatements(() -> reader.tester()
                            .document("{ group(id: %s) { games(first: 10) { edges { node { id %s } } } } }"
                                    .formatted(groupId, selection))
                            .execute()
                            .path("group.games.edges")
                            .entityList(Object.class)
                            .hasSize(games))
                    .count();
        }

        private Account groupMember(String sub) {
            Account member = account(sub);
            groups.addMember(groupId, member.tester(), member.id());
            return member;
        }

        private String plannedInTheGroup() {
            return new GroupTestFixtures(owner.tester()).planGame(groupId, BASKETBALL);
        }

        @Test
        void anEditor_neitherDeletesIt_norNamesEditors() {
            assertThat(offered(editor, scene, withEditors()))
                    .containsExactly("UPDATE", "START", "INVITE", "ADD_PARTICIPANTS", "MODERATE_MEDIA");
            assertRefused(editor, delete(scene));
            assertRefused(editor, nameAnEditor(scene));
            change(editor, describe(scene));
        }

        @Test
        void whoLeftTheGroup_runsNothing_thoughTheyStillOwnOrEditIt() {
            for (Account member : List.of(owner, editor)) {
                change(member, MemberTestFixtures.leave("groupId", groupId));

                assertThat(offered(member, scene, withEditors())).isEmpty();
                assertThat(invitationsSeenBy(member, scene)).isEmpty();
                assertMayNotRun(member, scene);
                assertRefused(member, nameAnEditor(scene));
            }
        }

        @Test
        void onlyAnAdmin_choosesWhoSeesIt() {
            for (Account member : List.of(owner, editor)) {
                assertThat(offered(member, scene, List.of(CHOOSING_WHO_SEES_IT)))
                        .isEmpty();
                assertRefused(member, chooseWhoSeesIt(scene, "PUBLIC"));
            }
            assertThat(offered(admin, scene, List.of(CHOOSING_WHO_SEES_IT))).containsExactly(CHOOSING_WHO_SEES_IT);
            change(admin, chooseWhoSeesIt(scene, "PUBLIC"));
        }

        private static List<String> withEditors() {
            List<String> actions = new ArrayList<>(RUNNING);
            actions.add(MANAGING_EDITORS);
            return actions;
        }
    }

    private record Scene(String gameId, String awayId, Long invitedPlace, Long mediaId) {}

    private Scene sceneOf(String gameId, String awayId, Long invitedPlace) {
        Long mediaId = jdbcTemplate.queryForObject("""
                INSERT INTO game_media (game_id, user_id, created_by, media_type, media_source, url)
                VALUES (?, ?, ?, 'LINK', 'CUSTOM_URL', 'https://example.com/clip') RETURNING id
                """, Long.class, Long.valueOf(gameId), invitee.id(), invitee.id());
        return new Scene(gameId, awayId, invitedPlace, mediaId);
    }

    private static void assertMayRun(Account person, Scene scene) {
        SoftAssertions.assertSoftly(softly -> callsThatRun(scene)
                .forEach(call -> softly.assertThat(mutationTypename(person, call))
                        .as(call.substring(0, call.indexOf('(')))
                        .endsWith("Response")));
    }

    private void assertMayNotRun(Account person, Scene scene) {
        SoftAssertions.assertSoftly(softly -> callsThatRun(scene)
                .forEach(call -> softly.assertThat(mutationTypename(person, call))
                        .as(call.substring(0, call.indexOf('(')))
                        .isEqualTo("RefusedError")));
        assertThat(rosters.placeOf(scene.gameId(), invitee.id())).isEqualTo(scene.invitedPlace());
    }

    private static List<String> callsThatRun(Scene scene) {
        List<String> calls = new ArrayList<>(
                List.of(describe(scene), RosterMutations.addGuestToTeam(scene.gameId(), scene.awayId(), "Dave")));
        if (!scene.invitedPlace().equals(RosterTestFixtures.NO_PLACE)) {
            calls.add(RosterMutations.withdrawInvitations(scene.gameId(), scene.invitedPlace()));
        }
        calls.addAll(List.of(
                "deleteGameMedia(input: { id: %d })".formatted(scene.mediaId()),
                start(scene.gameId()),
                end(scene.gameId()),
                delete(scene)));
        return calls;
    }

    private static String start(String gameId) {
        return "startGame(input: { id: %s })".formatted(gameId);
    }

    private static String end(String gameId) {
        return "endGame(input: { id: %s })".formatted(gameId);
    }

    private static String describe(Scene scene) {
        return "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(scene.gameId());
    }

    private static String chooseWhoSeesIt(Scene scene, String visibility) {
        return "updateGame(input: { id: %s, visibility: %s })".formatted(scene.gameId(), visibility);
    }

    private static String delete(Scene scene) {
        return "deleteGame(input: { id: %s })".formatted(scene.gameId());
    }

    private String nameAnEditor(Scene scene) {
        return "addGameEditor(input: { gameId: %s, userId: %d })".formatted(scene.gameId(), newcomer.id());
    }

    private static List<String> offered(Account person, Scene scene) {
        return offered(person, scene, RUNNING);
    }

    private static List<String> offered(Account person, Scene scene, List<String> actions) {
        String questions = actions.stream()
                .map(action -> "%1$s: can(action: %1$s)".formatted(action))
                .collect(Collectors.joining(" "));
        Map<String, Object> game =
                field(body(person, "{ game(id: %s) { %s } }".formatted(scene.gameId(), questions)), "game");
        return actions.stream().filter(action -> (boolean) game.get(action)).toList();
    }

    private static List<Long> invitationsSeenBy(Account person, Scene scene) {
        Map<String, Object> game =
                field(body(person, "{ game(id: %s) { answers { asked { id } } } }".formatted(scene.gameId())), "game");
        Object asked = map(game.get("answers")).get("asked");
        return asked == null
                ? List.of()
                : listOf(asked).stream()
                        .map(athlete -> Long.valueOf((String) athlete.get("id")))
                        .toList();
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
