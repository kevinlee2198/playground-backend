package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatementCounter.preparedStatements;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class ShirtNumbersIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CHANGED = "ChangeTeamPlayerNumberResponse";

    private Account admin;
    private Account captain;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String reds;
    private String blues;
    private String captainOnReds;

    @BeforeEach
    void aTeamWithACaptain() {
        admin = account("shirt-admin");
        captain = account("shirt-captain");
        member = account("shirt-member");
        stranger = account("shirt-stranger");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        reds = leagues.createTeam(seasonId, "Reds");
        blues = leagues.createTeam(seasonId, "Blues");
        leagues.addMember(leagueId, captain.tester(), captain.id());
        leagues.addMember(leagueId, member.tester(), member.id());
        captainOnReds = leagues.addPlayerToTeam(reds, memberIdOf(captain));
        leagues.makeCaptain(captainOnReds);
    }

    @Nested
    class Setting {

        @Test
        void oneOrTwoZeros_areTwoNumbers_andTwoPlayersMayShareOne() {
            addName("Sam", "\"0\"");
            addName("Kim", "\"00\"");
            addName("Lee", "\"00\"");

            assertThat(numbersOn(reds, admin.tester())).containsExactly(null, "0", "00", "00");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1234", "7a", "", " 7", "-1", "\u0667"})
        void anythingButOneToThreeDigits_mustBeFixed(String number) {
            assertThat(answer(captain, change(captainOnReds, "\"" + number + "\"")))
                    .isEqualTo("InputError");
            assertThat(answer(captain, add("name: \"Sam\"", "\"" + number + "\"")))
                    .isEqualTo("InputError");
            assertThat(numbersOn(reds, admin.tester())).containsOnlyNulls().hasSize(1);
        }

        @Test
        void theCaptainOfTheTeam_andOrganizers_changeIt_andNullEmptiesIt() {
            assertThat(answer(captain, change(captainOnReds, "\"7\""))).isEqualTo(CHANGED);
            assertThat(numbersOn(reds, admin.tester())).containsExactly("7");
            assertThat(answer(admin, change(captainOnReds, "null"))).isEqualTo(CHANGED);
            assertThat(numbersOn(reds, admin.tester())).containsOnlyNulls();

            assertThat(mayChange(captain, captainOnReds)).isTrue();
            assertThat(mayChange(admin, captainOnReds)).isTrue();
        }

        @Test
        void nobodyElseDoes_notEvenTheirOwn() {
            String memberOnReds = leagues.addPlayerToTeam(reds, memberIdOf(member));

            assertThat(mayChange(member, memberOnReds)).isFalse();
            assertThat(answer(member, change(memberOnReds, "\"7\""))).isEqualTo(REFUSED);
            assertThat(answer(stranger, change(memberOnReds, "\"7\""))).isEqualTo(REFUSED);
        }

        @Test
        void notAfterTheSeason() {
            MemberTestFixtures.does(
                    admin.tester(), "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));

            assertThat(mayChange(admin, captainOnReds)).isFalse();
            assertThat(answer(admin, change(captainOnReds, "\"7\""))).isEqualTo(REFUSED);
        }

        @Test
        void staysAsItIs_whenThePlayerIsAddedAgain() {
            change(admin, captainOnReds, "\"7\"");

            assertThat(answer(admin, add("memberId: " + memberIdOf(captain), "\"9\"")))
                    .isEqualTo("AddTeamPlayerResponse");

            assertThat(numbersOn(reds, admin.tester())).containsExactly("7");
        }

        @Test
        void staysBehind_whenThePlayerIsMovedToAnotherTeam() {
            change(admin, captainOnReds, "\"7\"");

            MemberTestFixtures.does(
                    admin.tester(), "moveTeamPlayer(teamPlayerId: %s, teamId: %s)".formatted(captainOnReds, blues));

            assertThat(numbersOn(blues, admin.tester())).containsOnlyNulls().hasSize(1);
        }

        @Test
        void goesAlongIntoTheNextSeason() {
            change(admin, captainOnReds, "\"00\"");
            String autumn = leagues.createSeason(leagueId, "Autumn");

            MemberTestFixtures.does(
                    admin.tester(), "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(seasonId, autumn));

            assertThat(jdbcTemplate.queryForList(
                            "select p.number from league_team_player p join league_team t on t.id = p.team_id"
                                    + " where t.season_id = ?",
                            String.class,
                            Long.valueOf(autumn)))
                    .containsExactly("00");
        }
    }

    @Test
    void besideANameThatIsNotShown_onlyMembersGetTheNumber() {
        addName("Sam", "\"8\"");
        change(admin, captainOnReds, "\"7\"");
        assertThat(numbersOn(reds, stranger.tester())).containsExactly("7", "8");
        assertThat(numbersOn(reds, graphQlTester)).containsExactly("7", "8");

        block(stranger, captain);
        block(member, captain);

        assertThat(numbersOn(reds, stranger.tester())).containsExactly(null, "8");
        assertThat(numbersOn(reds, member.tester())).containsExactly("7", "8");
    }

    @Nested
    class InAGame {

        @Test
        void isThatOfTheSidesTeam_asItIsNow() {
            change(admin, captainOnReds, "\"7\"");
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            String game = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly("7");
            assertThat(numbersIn(game, "Blues", admin.tester())).containsOnlyNulls();

            change(admin, captainOnReds, "\"9\"");
            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly("9");
        }

        @Test
        void staysAfterTheirTimeOnTheTeam_andIsTheLatest_ifTheyCameBack() {
            change(admin, captainOnReds, "\"7\"");
            String game = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            rosters.letTheStartPass(game);
            leagues.removeTeamPlayer(captainOnReds);
            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly("7");

            String again = leagues.addPlayerToTeam(reds, memberIdOf(captain));
            assertThat(numbersIn(game, "Reds", admin.tester())).containsOnlyNulls();
            change(admin, again, "\"17\"");
            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly("17");
        }

        @Test
        void aNameThatNowHasAnAccount_isFoundByTheAccount() {
            addName("Sam", "\"8\"");
            String game = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            jdbcTemplate.update("update person set user_id = ? where name = 'Sam'", member.id());
            MemberTestFixtures.does(
                    admin.tester(), RosterMutations.addToTeam(game, leagues.sideId(game, "Reds"), member.id()));

            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly(null, "8");
        }

        @Test
        void aStandIn_hasNone() {
            change(admin, captainOnReds, "\"7\"");
            String game = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            MemberTestFixtures.does(
                    admin.tester(), RosterMutations.addToTeam(game, leagues.sideId(game, "Reds"), member.id()));
            leagues.addPlayerToTeam(blues, memberIdOf(member));

            assertThat(numbersIn(game, "Reds", admin.tester())).containsExactly("7", null);
        }

        @Test
        void besideANameThatIsNotShown_onlyMembersGetIt() {
            change(admin, captainOnReds, "\"7\"");
            String game = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            assertThat(numbersIn(game, "Reds", stranger.tester())).containsExactly("7");

            block(stranger, captain);
            block(member, captain);

            assertThat(numbersIn(game, "Reds", stranger.tester())).containsOnlyNulls();
            assertThat(numbersIn(game, "Reds", member.tester())).containsExactly("7");
        }

        @Test
        void costsTheSame_howeverManyPlay() {
            change(admin, captainOnReds, "\"7\"");
            leagues.addPlayerToTeam(blues, memberIdOf(member));
            String small = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            for (int i = 1; i <= 11; i++) {
                insertPlayer(reds, String.valueOf(i));
                insertPlayer(blues, null);
            }
            String large = leagues.scheduleGame(seasonId, reds, blues, "PUBLIC");
            assertThat(numbersIn(large, "Reds", member.tester())).hasSize(12).doesNotContainNull();

            numbersIn(small, "Reds", stranger.tester());
            long few = preparedStatements(() -> numbersIn(small, "Reds", stranger.tester()))
                    .count();
            Statements many = preparedStatements(() -> numbersIn(large, "Reds", stranger.tester()));
            assertThat(many.count()).as("%s", many).isEqualTo(few);
        }
    }

    private void insertPlayer(String teamId, String number) {
        Long userId = nativeId();
        rosters.saveAccount(userId, "shirt-sub-" + userId, "shirt" + userId, "Shirt", "Player");
        jdbcTemplate.update(
                "insert into league_team_player (team_id, person_id, number, joined_at)"
                        + " select ?, id, ?, now() from person where user_id = ?",
                Long.valueOf(teamId),
                number,
                userId);
    }

    private void addName(String name, String number) {
        assertThat(answer(admin, add("name: \"%s\"".formatted(name), number))).isEqualTo("AddTeamPlayerResponse");
    }

    private String add(String player, String number) {
        return "addTeamPlayer(teamId: %s, player: { %s }, number: %s, requestId: \"%s\")"
                .formatted(reds, player, number, UUID.randomUUID());
    }

    private static void change(Account by, String teamPlayerId, String number) {
        assertThat(answer(by, change(teamPlayerId, number))).isEqualTo(CHANGED);
    }

    private static String change(String teamPlayerId, String number) {
        return "changeTeamPlayerNumber(teamPlayerId: %s, number: %s)".formatted(teamPlayerId, number);
    }

    private static String answer(Account caller, String call) {
        return (String) mutation(caller, call, "").get("__typename");
    }

    private boolean mayChange(Account viewer, String teamPlayerId) {
        return viewer.tester()
                .document("{ league(idOrSlug: %s) { team(id: %s) { players { id can(action: UPDATE) } } } }"
                        .formatted(leagueId, reds))
                .execute()
                .path("league.team.players[?(@.id == '%s')].can".formatted(teamPlayerId))
                .entityList(Boolean.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    private List<String> numbersOn(String teamId, GraphQlTester viewer) {
        return viewer
                .document("{ league(idOrSlug: %s) { team(id: %s) { players { number person { name } } } } }"
                        .formatted(leagueId, teamId))
                .execute()
                .path("league.team.players")
                .entityList(MAP)
                .get()
                .stream()
                .map(player -> (String) player.get("number"))
                .toList();
    }

    private static List<String> numbersIn(String gameId, String side, GraphQlTester viewer) {
        return viewer
                .document(RosterQueries.ofGame(gameId, "sides { name athletes { number person { name } } }"))
                .execute()
                .path("game.sides[?(@.name == '%s')].athletes[*]".formatted(side))
                .entityList(MAP)
                .get()
                .stream()
                .map(athlete -> (String) athlete.get("number"))
                .toList();
    }

    private String memberIdOf(Account account) {
        return leagues.memberId(leagueId, account.id());
    }
}
