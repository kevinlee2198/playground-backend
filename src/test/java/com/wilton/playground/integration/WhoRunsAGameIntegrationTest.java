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
            scene = sceneOf(gameId, leagues.sideId(gameId, "Away"));
        }

        @Test
        void anAdminWhoDoesNotPlay_runsIt() {
            assertThat(offered(admin, scene)).containsExactlyElementsOf(RUNNING);
            assertThat(invitationsSeenBy(admin, scene)).containsExactly(scene.invitationId());
            assertMayRun(admin, scene);
        }

        @Test
        void aCaptainWhoOwnsIt_andAnEditor_doNot() {
            for (Account person : List.of(owner, editor)) {
                assertThat(offered(person, scene)).isEmpty();
                assertThat(invitationsSeenBy(person, scene)).isEmpty();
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
            String gameId = groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
            change(owner, "addGameEditor(input: { gameId: %s, userId: %d })".formatted(gameId, editor.id()));
            scene = sceneOf(gameId, RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Away")));
        }

        @Test
        void aMemberWhoOwnsIt_runsIt_andNamesEditors() {
            assertThat(offered(owner, scene, withEditors())).containsExactlyElementsOf(withEditors());
            assertThat(invitationsSeenBy(owner, scene)).containsExactly(scene.invitationId());
            change(owner, nameAnEditor(scene));
            assertMayRun(owner, scene);
        }

        @Test
        void anAdmin_runsIt_andTheEditorsAreTheOwners() {
            assertThat(offered(admin, scene, withEditors())).containsExactlyElementsOf(RUNNING);
            assertThat(invitationsSeenBy(admin, scene)).containsExactly(scene.invitationId());
            assertRefused(admin, nameAnEditor(scene));
            assertMayRun(admin, scene);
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

    private record Scene(String gameId, String awayId, String invitationId, Long mediaId) {}

    private Scene sceneOf(String gameId, String awayId) {
        String invitationId = invitationTo(invitee, gameId);
        Long mediaId = jdbcTemplate.queryForObject("""
                INSERT INTO game_media (game_id, user_id, created_by, media_type, media_source, url)
                VALUES (?, ?, ?, 'LINK', 'CUSTOM_URL', 'https://example.com/clip') RETURNING id
                """, Long.class, Long.valueOf(gameId), invitee.id(), invitee.id());
        return new Scene(gameId, awayId, invitationId, mediaId);
    }

    private String invitationTo(Account person, String gameId) {
        return jdbcTemplate
                .queryForObject("""
                INSERT INTO game_invitation (game_id, inviter_id, invitee_id, status, created_by)
                VALUES (?, ?, ?, 'PENDING', ?) RETURNING id
                """, Long.class, Long.valueOf(gameId), admin.id(), person.id(), admin.id())
                .toString();
    }

    private static void assertMayRun(Account person, Scene scene) {
        List<String> calls = new ArrayList<>(callsThatRun(scene));
        calls.add(delete(scene));
        SoftAssertions.assertSoftly(softly -> calls.forEach(call -> softly.assertThat(mutationTypename(person, call))
                .as(call.substring(0, call.indexOf('(')))
                .endsWith("Response")));
    }

    private void assertMayNotRun(Account person, Scene scene) {
        List<String> calls = new ArrayList<>(callsThatRun(scene));
        calls.add(delete(scene));
        SoftAssertions.assertSoftly(softly -> calls.forEach(call -> softly.assertThat(mutationTypename(person, call))
                .as(call.substring(0, call.indexOf('(')))
                .isEqualTo("RefusedError")));
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT status FROM game_invitation WHERE id = ?",
                        String.class,
                        Long.valueOf(scene.invitationId())))
                .isEqualTo("PENDING");
    }

    private static List<String> callsThatRun(Scene scene) {
        return List.of(
                describe(scene),
                RosterMutations.addGuestToTeam(scene.gameId(), scene.awayId(), "Dave"),
                "cancelGameInvitation(input: { invitationId: %s })".formatted(scene.invitationId()),
                "deleteGameMedia(input: { id: %d })".formatted(scene.mediaId()),
                "startGame(input: { id: %s })".formatted(scene.gameId()),
                "endGame(input: { id: %s })".formatted(scene.gameId()));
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

    private static List<Object> invitationsSeenBy(Account person, Scene scene) {
        Map<String, Object> game = field(
                body(
                        person,
                        "{ game(id: %s) { invitations(first: 5) { edges { node { id } } } } }"
                                .formatted(scene.gameId())),
                "game");
        return listOf(map(game.get("invitations")).get("edges")).stream()
                .map(edge -> map(edge.get("node")).get("id"))
                .toList();
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }
}
