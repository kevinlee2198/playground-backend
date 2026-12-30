package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class TypedMembersIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String ON_THE_TEAM = "AddLeaguePlayerToTeamResponse";
    private static final String NO_SUCH_MEMBER = "LeaguePlayerNotFoundError";
    private static final String LEFT = "LeaveCommunityResponse";

    private Account founder;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;
    private String league;
    private String season;
    private String reds;
    private String blues;

    @BeforeEach
    void aLeagueWithTwoTeams() {
        founder = account("typ-founder");
        member = account("typ-member");
        stranger = account("typ-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
        league = leagues.createLeague(null, "Hoops", "PUBLIC");
        season = leagues.createSeason(league);
        reds = leagues.createTeam(season, "Reds");
        blues = leagues.createTeam(season, "Blues");
        leagues.addMember(league, member.tester(), member.id());
    }

    @Nested
    class WhoIsOut {

        @BeforeEach
        void theMemberLeadsTheReds() {
            leagues.rosterAndCaptain(reds, leagues.memberId(league, member.id()), member.id());
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void isOnNoTeam_andNoCaptain_fromTheSameMomentOn(boolean theyLeave) {
            if (theyLeave) {
                assertThat(leave(member)).isEqualTo(LEFT);
            } else {
                leagues.removeMember(league, member.id());
            }

            assertThat(peopleOn(season, "Reds")).isZero();
            Map<String, Object> written = jdbcTemplate.queryForMap("""
                    select t.captain_user_id, m.xmin::text as membership, r.xmin::text as place, t.xmin::text as team
                    from league_team t
                    join league_team_roster r on r.team_id = t.id
                    join membership m on m.person_id = r.person_id and m.community_id = ?
                    where t.id = ?
                    """, Long.valueOf(league), Long.valueOf(reds));
            assertThat(written).containsEntry("captain_user_id", null);
            assertThat(written.get("place")).isEqualTo(written.get("membership"));
            assertThat(written.get("team")).isEqualTo(written.get("membership"));
        }

        @Test
        void isInNoGameScheduledAfterwards() {
            leave(member);

            assertThat(athletesIn(leagues.scheduleGame(league, season, reds, blues, "PUBLIC")))
                    .isZero();
        }

        @Test
        void isLeftOut_whenTheTeamIsCopied() {
            leave(member);
            String autumn = leagues.createSeason(league, "Autumn");

            assertThat(copy(autumn, false).get("__typename")).isEqualTo("AppliedCopyResponse");

            assertThat(peopleOn(autumn, "Reds")).isZero();
        }

        @Test
        void isInNoGame_thatIsScheduledAtTheSameTime() throws Exception {
            inQueueOrder(() -> leave(member), () -> {
                leagues.scheduleGame(league, season, reds, blues, "PUBLIC");
                return "";
            });

            assertThat(jdbcTemplate.queryForObject("select count(*) from game_athlete", Integer.class))
                    .isZero();
        }
    }

    @Nested
    class PuttingOnATeamWhileTheyLeave {

        @Test
        void whoIsOutFirst_isNotPutOnATeam() throws Exception {
            String memberId = leagues.memberId(league, member.id());

            assertThat(inQueueOrder(() -> leave(member), () -> putOnTeam(memberId)))
                    .containsExactly(LEFT, NO_SUCH_MEMBER);
            assertThat(peopleOn(season, "Reds")).isZero();
        }

        @Test
        void whoIsPutOnATeamFirst_isOffItAgain() throws Exception {
            String memberId = leagues.memberId(league, member.id());

            assertThat(inQueueOrder(() -> putOnTeam(memberId), () -> leave(member)))
                    .containsExactly(ON_THE_TEAM, LEFT);
            assertThat(peopleOn(season, "Reds")).isZero();
        }
    }

    @Nested
    class ATypedName {

        @Test
        void addedTwiceWithOneRequest_isOneMember() {
            String call = MemberTestFixtures.add("leagueId", league, "Sam", UUID.randomUUID());

            assertThat(addedBy(call)).isEqualTo(addedBy(call));
            assertThat(typedMembersOf(league)).isOne();
        }

        @Test
        void addedTwiceAtOnce_isOneMember() throws Exception {
            String call = MemberTestFixtures.add("leagueId", league, "Sam", UUID.randomUUID());

            List<String> ids = inQueueOrder(() -> addedBy(call), () -> addedBy(call));

            assertThat(ids.getFirst()).isEqualTo(ids.getLast());
            assertThat(typedMembersOf(league)).isOne();
        }

        @Test
        void thePublicLeague_showsItOnTheTeam_toEverybody_butTheMemberToMembersOnly() {
            String sam = leagues.addTypedName(league, "Sam");
            leagues.addPlayerToTeam(reds, sam);

            assertThat(onReds(member.tester()))
                    .singleElement()
                    .hasToString("{person={name=Sam, user=null}, member={id=%s}}".formatted(sam));
            for (GraphQlTester outsider : List.of(stranger.tester(), graphQlTester)) {
                assertThat(onReds(outsider)).singleElement().hasToString("{person={name=Sam, user=null}, member=null}");
            }
        }

        @Test
        void anUnlistedLeagueAndAGroup_showItToTheirMembersOnly() {
            String unlisted = leagues.createLeague(null, "Private", "UNLISTED");
            leagues.addTypedName(unlisted, "Sam");
            String group = groups.createGroup("Pickup");
            groups.addTypedName(group, "Sam");

            for (String community :
                    List.of(MemberTestFixtures.LEAGUE.formatted(unlisted), MemberTestFixtures.GROUP.formatted(group))) {
                String query =
                        "{ community: %s { members { edges { node { person { name } } } } } }".formatted(community);
                assertThat(founder.tester()
                                .document(query)
                                .execute()
                                .path("community.members.edges[*].node.person.name")
                                .entityList(String.class)
                                .get())
                        .contains("Sam");
                stranger.tester().document(query).execute().path("community").valueIsNull();
            }
        }

        @Test
        void takenOut_troublesNobody() {
            MemberTestFixtures.does(founder.tester(), MemberTestFixtures.remove(leagues.addTypedName(league, "Sam")));

            awaitEveryListenerIsDone();
        }

        @Test
        void isPassedBy_whenAllMembersAreTold_andHasNoChat() {
            leagues.addPlayerToTeam(reds, leagues.addTypedName(league, "Sam"));
            groups.addTypedName(groups.createGroup("Pickup"), "Sam");
            awaitEveryListenerIsDone();
            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from chat_room_member where user_id not in (?, ?)",
                            Integer.class,
                            founder.id(),
                            member.id()))
                    .isZero();

            assertThat(athletesIn(leagues.scheduleGame(league, season, reds, blues, "PUBLIC")))
                    .isZero();
            MemberTestFixtures.does(founder.tester(), "archiveLeague(leagueId: %s)".formatted(league));

            awaitEveryListenerIsDone();
        }

        @Test
        void isInTheCopiedTeam_andInItsPreview() {
            String sam = leagues.addTypedName(league, "Sam");
            leagues.addPlayerToTeam(reds, sam);
            String autumn = leagues.createSeason(league, "Autumn");

            assertThat(copy(autumn, true).get("previews")).asString().contains("rosterMemberIds=[" + sam + "]");
            copy(autumn, false);

            assertThat(peopleOn(autumn, "Reds")).isOne();
        }

        @Test
        void renamed_isReadByTheNewName() {
            String sam = leagues.addTypedName(league, "Sam");
            leagues.addPlayerToTeam(reds, sam);

            assertThat(MemberTestFixtures.answer(founder.tester(), MemberTestFixtures.rename(sam, "  ")))
                    .isEqualTo("InputError");
            assertThat(MemberTestFixtures.answer(member.tester(), MemberTestFixtures.rename(sam, "Samuel")))
                    .isEqualTo(REFUSED);
            MemberTestFixtures.does(founder.tester(), MemberTestFixtures.rename(sam, "Samuel"));

            assertThat(onReds(member.tester())).asString().contains("name=Samuel");
            assertThat(MemberTestFixtures.answer(
                            founder.tester(),
                            MemberTestFixtures.rename(leagues.memberId(league, member.id()), "Samuel")))
                    .isEqualTo(REFUSED);
        }

        @Test
        void countsItsGamesInTheLeague_andAnAccountHasNoCount() {
            String sam = leagues.addTypedName(league, "Sam");
            leagues.addTypedName(league, "Kim");
            for (int number = 0; number < 2; number++) {
                putInGame(sam, leagues.scheduleGame(league, season, reds, blues, "PUBLIC"));
            }
            putInGame(sam, gameOfGroup(null));

            Map<String, Object> counts = gameCounts(MemberTestFixtures.LEAGUE.formatted(league));

            assertThat(counts).containsEntry("Sam", 2).containsEntry("Kim", 0);
            assertThat(counts.values()).containsExactlyInAnyOrder(2, 0, null, null);
        }

        @Test
        void countsItsGamesInTheGroup() {
            String group = groups.createGroup("Pickup");
            String sam = groups.addTypedName(group, "Sam");
            putInGame(sam, gameOfGroup(Long.valueOf(group)));
            putInGame(sam, leagues.scheduleGame(league, season, reds, blues, "PUBLIC"));

            assertThat(gameCounts(MemberTestFixtures.GROUP.formatted(group))).containsEntry("Sam", 1);
        }

        private Map<String, Object> gameCounts(String community) {
            Map<String, Object> counts = new HashMap<>();
            for (Map<String, Object> node : founder.tester()
                    .document("{ community: %s { members { edges { node { gameCount person { name } } } } } }"
                            .formatted(community))
                    .execute()
                    .path("community.members.edges[*].node")
                    .entityList(MAP)
                    .get()) {
                counts.put((String) ((Map<?, ?>) node.get("person")).get("name"), node.get("gameCount"));
            }
            return counts;
        }
    }

    @Test
    void somebodyInABlock_isOnTheTeamWithoutNameAndAccount() {
        leagues.addPlayerToTeam(reds, leagues.memberId(league, member.id()));
        block(member, founder);
        block(member, stranger);

        for (Account blocked : List.of(founder, stranger)) {
            assertThat(onReds(blocked.tester()))
                    .singleElement()
                    .extracting("person")
                    .hasToString("{name=null, user=null}");
        }
    }

    @Test
    void theFounder_isPutOnATeam() {
        assertThat(putOnTeam(leagues.memberId(league, founder.id()))).isEqualTo(ON_THE_TEAM);
    }

    @Test
    void aTeam_costsTheSame_forOneAndForMany() {
        leagues.addPlayerToTeam(reds, leagues.addTypedName(league, "Sam"));
        leagues.addPlayerToTeam(reds, leagues.memberId(league, member.id()));
        leagues.addPlayerToTeam(blues, leagues.memberId(league, founder.id()));
        for (int number = 0; number < 6; number++) {
            leagues.addPlayerToTeam(blues, leagues.addTypedName(league, "Name " + number));
        }

        for (Account viewer : List.of(member, stranger)) {
            Statements few = StatementCounter.preparedStatements(
                    () -> assertThat(onTeam(viewer.tester(), reds)).hasSize(2));
            Statements many = StatementCounter.preparedStatements(
                    () -> assertThat(onTeam(viewer.tester(), blues)).hasSize(7));
            assertThat(many.count()).as("%s and %s", few, many).isEqualTo(few.count());
        }
    }

    private List<String> inQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate row =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(league))) {
            return row.runInQueueOrder(first, second);
        }
    }

    private String leave(Account account) {
        return MemberTestFixtures.answer(account.tester(), MemberTestFixtures.leave("leagueId", league));
    }

    private String putOnTeam(String memberId) {
        return MemberTestFixtures.answer(
                founder.tester(),
                "addLeaguePlayerToTeam(input: { teamId: \"%s\", memberId: \"%s\" })".formatted(reds, memberId));
    }

    private String addedBy(String call) {
        Map<?, ?> added = (Map<?, ?>) mutation(founder, call, "... on AddMemberResponse { member { id } }")
                .get("member");
        return (String) added.get("id");
    }

    private Map<String, Object> copy(String targetSeason, boolean dryRun) {
        return mutation(
                founder,
                "copyTeamsFromPreviousSeason(input: { sourceSeasonId: %s, targetSeasonId: %s, dryRun: %s })"
                        .formatted(season, targetSeason, dryRun),
                "... on PlannedCopyResponse { previews { rosterMemberIds } }");
    }

    private List<Map<String, Object>> onReds(GraphQlTester viewer) {
        return onTeam(viewer, reds);
    }

    private List<Map<String, Object>> onTeam(GraphQlTester viewer, String team) {
        return viewer.document("""
                        { league(idOrSlug: "%s") { team(id: "%s") { roster(first: 20) { edges { node {
                          person { name user { id } } member { id }
                        } } } } } }
                        """.formatted(league, team))
                .execute()
                .path("league.team.roster.edges[*].node")
                .entityList(MAP)
                .get();
    }

    private int peopleOn(String ofSeason, String team) {
        return jdbcTemplate.queryForObject(
                "select count(*) from league_team_roster r join league_team t on t.id = r.team_id"
                        + " where t.season_id = ? and t.name = ? and r.removed_at is null",
                Integer.class,
                Long.valueOf(ofSeason),
                team);
    }

    private int athletesIn(String gameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game_athlete where game_id = ?", Integer.class, Long.valueOf(gameId));
    }

    private int typedMembersOf(String community) {
        return jdbcTemplate.queryForObject(
                "select count(*) from membership m join person p on p.id = m.person_id"
                        + " where m.community_id = ? and p.source = 'MEMBER'",
                Integer.class,
                Long.valueOf(community));
    }

    private String gameOfGroup(Long groupIdOrNull) {
        Long gameId = jdbcTemplate.queryForObject(
                "insert into game (sport_type, game_status, start_date, time_zone, group_id)"
                        + " values ('BASKETBALL', 'SCHEDULED', now(), 'UTC', ?) returning id",
                Long.class,
                groupIdOrNull);
        rosters.addSide(gameId, 1, "Pickup");
        return gameId.toString();
    }

    private void putInGame(String memberId, String gameId) {
        jdbcTemplate.update(
                "insert into game_athlete (game_id, side_id, person_id)"
                        + " select ?, ?, person_id from membership where id = ?",
                Long.valueOf(gameId),
                rosters.sidesOf(Long.valueOf(gameId)).getFirst(),
                Long.valueOf(memberId));
    }

    private void awaitEveryListenerIsDone() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(jdbcTemplate.queryForList(
                                "select event_type || ' ' || listener_id || ' ' || status from event_publication",
                                String.class))
                        .isEmpty());
    }
}
