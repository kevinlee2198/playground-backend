package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class ThatsMeIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String CLAIMED = "ClaimMemberResponse";
    private static final String RELEASED = "ReleaseMemberResponse";
    private static final String REFUSED = "RefusedError";

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private Account me;
    private Account somebodyElse;

    @BeforeEach
    void setUpPeople() {
        admin = account("thats-me-admin");
        me = account("thats-me");
        somebodyElse = account("thats-me-somebody-else");
    }

    @Nested
    class InALeague {

        private LeagueTestFixtures leagues;
        private String organizationId;
        private String leagueId;
        private String seasonId;
        private String homeTeamId;
        private String awayTeamId;
        private Account captain;
        private String sam;
        private String samsPlace;

        @BeforeEach
        void samIsTypedOntoHome() {
            leagues = new LeagueTestFixtures(admin.tester());
            organizationId = leagues.createOrganization("That's Me Org");
            leagueId = leagues.createLeague(organizationId, "That's Me League", "PUBLIC");
            seasonId = leagues.createSeason(leagueId);
            homeTeamId = leagues.createTeam(seasonId, "Home");
            awayTeamId = leagues.createTeam(seasonId, "Away");
            captain = account("thats-me-captain");
            for (Account account : List.of(me, somebodyElse, captain)) {
                leagues.addMember(leagueId, account.tester(), account.id());
            }
            leagues.rosterAndCaptain(homeTeamId, memberId(captain), captain.id());
            sam = leagues.addTypedName(leagueId, "Sam");
            samsPlace = leagues.addPlayerToTeam(homeTeamId, sam);
        }

        @Test
        void playedGamesNumbersAndLists_follow_andReturn() {
            Sides played = playedWithNumbers();
            List<Map<String, Object>> rows = savedStats();

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(rosters.membersOfTeam(played.first())).containsExactlyInAnyOrder(captain.id(), me.id());
            assertThat(gameIds(me, "myGames: true")).containsExactly(played.gameId());
            assertThat(gameIds(somebodyElse, "userId: " + me.id())).containsExactly(played.gameId());
            assertThat(gamesWithNumbersOf(me)).containsExactly(played.gameId());
            assertThat(savedStats()).isEqualTo(rows);

            assertThat(release(me, sam)).isEqualTo(RELEASED);

            assertThat(rosters.membersOfTeam(played.first())).containsExactly(captain.id());
            assertThat(rosters.guestNamesOnTeam(played.first())).containsExactly("Sam");
            assertThat(gameIds(me, "myGames: true")).isEmpty();
            assertThat(gamesWithNumbersOf(me)).isEmpty();
            assertThat(savedStats()).isEqualTo(rows);
        }

        @Test
        void theTeamAndItsComingGames_areMine_andSamIsGoneFromTheLists() {
            Sides coming = game();
            jdbcTemplate.update("update league_team_player set number = '07' where id = ?", Long.valueOf(samsPlace));

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me 07");
            assertThat(rosters.membersOfTeam(coming.first())).containsExactlyInAnyOrder(captain.id(), me.id());
            assertThat(rosters.placesOn(coming.first())).hasSize(2);
            assertThat(listedMemberIds(admin)).doesNotContain(sam).contains(memberId(me));
        }

        @Test
        void givenBack_samIsOnTheTeamAndInItsComingGamesAgain_andIStayWhereIAm() {
            Sides coming = game();
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(release(captain, sam)).isEqualTo(RELEASED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me", "Sam");
            assertThat(rosters.membersOfTeam(coming.first())).containsExactlyInAnyOrder(captain.id(), me.id());
            assertThat(rosters.guestNamesOnTeam(coming.first())).containsExactly("Sam");
            assertThat(listedMemberIds(admin)).contains(sam, memberId(me));
            assertThat(claim(somebodyElse, sam)).isEqualTo(CLAIMED);
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void bothInACancelledEvening_haveOnePlace(boolean past) {
            Sides evening = game();
            rosters.putOnTeam(me.id(), evening.second());
            does(admin, "cancelGame(input: { gameId: %s })".formatted(evening.gameId()));
            if (past) {
                rosters.letTheStartPass(evening.gameId());
            }

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(placesInGame(evening)).containsExactlyInAnyOrder("captain", "me");
            assertThat(rosters.sideOrNull(me.id(), Long.valueOf(evening.gameId())))
                    .isEqualTo(evening.second());
        }

        @Test
        void onTheTeamAlready_oneOfTheTwoPlacesIsLeft() {
            Sides coming = game();
            leagues.addPlayerToTeam(homeTeamId, memberId(me));

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");
            assertThat(placesInGame(coming)).containsExactlyInAnyOrder("captain", "me");
        }

        @Test
        void onTheTeamAlready_myOwnShirtNumberIsShownInItsGames() {
            leagues.addPlayerToTeam(homeTeamId, memberId(me));
            jdbcTemplate.update("update league_team_player set number = '7' where id = ?", Long.valueOf(placeOf(me)));
            leagues.removeTeamPlayer(samsPlace);
            samsPlace = leagues.addPlayerToTeam(homeTeamId, sam);
            jdbcTemplate.update("update league_team_player set number = '12' where id = ?", Long.valueOf(samsPlace));
            Sides coming = game();

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me 7");
            assertThat(admin.tester()
                            .document("{ game(id: %s) { sides { athletes { number } } } }".formatted(coming.gameId()))
                            .execute()
                            .path("game.sides[0].athletes[*].number")
                            .entityList(String.class)
                            .get())
                    .containsExactly(null, "7");
        }

        @Test
        void onAnotherTeamOfTheSeason_iGetThePlayedGamesOnly() {
            Sides played = playedWithNumbers();
            String thirdTeamId = leagues.createTeam(seasonId, "Third");
            Sides coming = sidesOf(leagues.scheduleGame(seasonId, homeTeamId, thirdTeamId, "PUBLIC"));
            leagues.addPlayerToTeam(awayTeamId, memberId(me));

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(rosters.membersOfTeam(played.first())).containsExactlyInAnyOrder(captain.id(), me.id());
            assertThat(placesInGame(coming)).containsExactly("captain");
            assertThat(onTeam(homeTeamId)).containsExactly("captain");
            assertThat(onTeam(awayTeamId)).containsExactly("me");
        }

        @Test
        void asAStandInForTheSameTeam_iKeepMyPlaceInThatGame() {
            leagues.addPlayerToTeam(awayTeamId, memberId(me));
            String thirdTeamId = leagues.createTeam(seasonId, "Third");
            Sides coming = sidesOf(leagues.scheduleGame(seasonId, homeTeamId, thirdTeamId, "PUBLIC"));
            rosters.putOnTeam(me.id(), coming.first());

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(placesInGame(coming)).containsExactlyInAnyOrder("captain", "me");
        }

        @Test
        void bothInOneGameThatWasPlayed_isRefused_andChangesNothing() {
            String samuel = leagues.addTypedName(leagueId, "Samuel");
            leagues.addPlayerToTeam(awayTeamId, samuel);
            Sides played = playedWithNumbers();
            assertThat(claim(me, samuel)).isEqualTo(CLAIMED);
            List<Map<String, Object>> before = rosters.savedSidesAthletesAndScores();

            assertThat(can(me, sam, "CLAIM")).isFalse();
            assertThat(can(somebodyElse, sam, "CLAIM")).isTrue();
            assertThat(claim(me, sam)).isEqualTo(REFUSED);

            assertThat(rosters.savedSidesAthletesAndScores()).isEqualTo(before);
            assertThat(rosters.guestNamesOnTeam(played.first())).containsExactly("Sam");
            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "Sam");
        }

        @Test
        void twoAtOnce_theFirstHasTheName() throws Exception {
            List<String> answers = inQueue(leagueId, () -> claim(me, sam), () -> claim(somebodyElse, sam));

            assertThat(answers).containsExactly(CLAIMED, REFUSED);
            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void iTakeTheName_whileItIsGivenBack(boolean iAmFirst) throws Exception {
            Callable<String> take = () -> claim(me, sam);
            Callable<String> giveBack = () -> release(admin, sam);

            List<String> answers = iAmFirst ? inQueue(leagueId, take, giveBack) : inQueue(leagueId, giveBack, take);

            assertThat(answers)
                    .containsExactlyElementsOf(iAmFirst ? List.of(CLAIMED, RELEASED) : List.of(RELEASED, CLAIMED));
            assertThat(onTeam(homeTeamId))
                    .containsExactlyInAnyOrderElementsOf(
                            iAmFirst ? List.of("captain", "me", "Sam") : List.of("captain", "me"));
        }

        @ParameterizedTest
        @CsvSource({"true, true", "true, false", "false, true", "false, false"})
        void iTakeTheName_whileAnOrganizerRemovesOneOfUs(boolean itIsSam, boolean iAmFirst) throws Exception {
            String removal = MemberTestFixtures.remove(itIsSam ? sam : memberId(me));
            Callable<String> take = () -> claim(me, sam);
            Callable<String> remove = () -> mutationTypename(admin, removal);

            List<String> answers = iAmFirst ? inQueue(leagueId, take, remove) : inQueue(leagueId, remove, take);

            assertThat(answers)
                    .containsExactlyElementsOf(
                            iAmFirst
                                    ? List.of(CLAIMED, itIsSam ? REFUSED : "RemoveMemberResponse")
                                    : List.of("RemoveMemberResponse", REFUSED));
            assertThat(onTeam(homeTeamId))
                    .containsExactlyInAnyOrderElementsOf(
                            itIsSam == iAmFirst
                                    ? iAmFirst ? List.of("captain", "me") : List.of("captain", "Sam")
                                    : List.of("captain"));
        }

        @Test
        void takingItTwice_andGivingItBackTwice_changesNothingMore() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");

            assertThat(release(admin, sam)).isEqualTo(RELEASED);
            assertThat(release(admin, sam)).isEqualTo(RELEASED);
            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me", "Sam");
        }

        @Test
        void givingItBack_isForMe_theCaptainOfItsTeam_andAnOrganizer() {
            leagues.rosterAndCaptain(awayTeamId, memberId(somebodyElse), somebodyElse.id());
            assertThat(release(somebodyElse, sam)).isEqualTo(REFUSED);
            for (Account allowed : List.of(me, captain, admin)) {
                assertThat(claim(me, sam)).isEqualTo(CLAIMED);

                assertThat(namesToGiveBack(somebodyElse, me)).isEmpty();
                assertThat(release(somebodyElse, sam)).isEqualTo(REFUSED);
                assertThat(namesToGiveBack(allowed, me)).containsExactly("Sam true");
                assertThat(release(allowed, sam)).isEqualTo(RELEASED);
                assertThat(namesToGiveBack(allowed, me)).isEmpty();
            }
        }

        @Test
        void aSeasonThatIsOver_keepsThePlace_whichShowsMe() {
            Sides played = playedWithNumbers();
            does(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");
            assertThat(jdbcTemplate.queryForObject(
                            "select ended_at is null from league_team_player where id = ?",
                            Boolean.class,
                            Long.valueOf(samsPlace)))
                    .isTrue();
            assertThat(teamsOf(me)).containsExactly("Home");
            assertThat(memberIdsOnTeam(homeTeamId)).containsExactlyInAnyOrder(memberId(captain), memberId(me));
            assertThat(rosters.membersOfTeam(played.first())).contains(me.id());

            does(me, MemberTestFixtures.leave("leagueId", leagueId));

            assertThat(onTeam(homeTeamId)).containsExactly("captain");
        }

        @Test
        void givenBackAfterTheSeason_samIsAMemberAgain_butNotOnTheTeam() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            does(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));

            assertThat(release(me, sam)).isEqualTo(RELEASED);

            assertThat(listedMemberIds(admin)).contains(sam);
            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");
        }

        @ParameterizedTest
        @CsvSource({"true, true", "true, false", "false, true", "false, false"})
        void givenBackAfterTheAccountIsOut_samIsOnLastSeasonsTeamAgain(boolean takenOut, boolean takenInTheSeason) {
            jdbcTemplate.update("update league_team_player set number = '07' where id = ?", Long.valueOf(samsPlace));
            Sides played = playedWithNumbers();
            List<Map<String, Object>> rows = savedStats();
            if (takenInTheSeason) {
                assertThat(claim(me, sam)).isEqualTo(CLAIMED);
                endTheSeason();
            } else {
                endTheSeason();
                assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            }
            assertThat(mayReport(me, played)).isTrue();

            if (takenOut) {
                does(admin, MemberTestFixtures.remove(memberId(me)));
            } else {
                does(me, MemberTestFixtures.leave("leagueId", leagueId));
            }

            assertThat(shownOnTeam(homeTeamId)).containsExactly("thats-me-captain null");
            assertThat(mayReport(me, played)).isFalse();
            assertThat(mutationTypename(
                            me, LeagueTestFixtures.report(played.gameId(), played.first(), 3, played.second(), 1)))
                    .isEqualTo(REFUSED);

            assertThat(release(takenOut ? admin : captain, sam)).isEqualTo(RELEASED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "Sam 07");
            assertThat(shownOnTeam(homeTeamId)).containsExactlyInAnyOrder("thats-me-captain null", "Sam 07");
            assertThat(rosters.membersOfTeam(played.first())).containsExactly(captain.id());
            assertThat(rosters.guestNamesOnTeam(played.first())).containsExactly("Sam");
            assertThat(numbersOnTheFirstSide(played)).containsExactlyInAnyOrder(null, "07");
            assertThat(savedStats()).isEqualTo(rows);
            assertThat(gameIds(me, "myGames: true")).isEmpty();
            assertThat(gamesWithNumbersOf(me)).isEmpty();
            assertThat(mayReport(me, played)).isFalse();
        }

        @Test
        void givenBackAfterTheAccountIsOut_samIsCopiedWithTheTeams() {
            endTheSeason();
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            does(admin, MemberTestFixtures.remove(memberId(me)));
            assertThat(release(admin, sam)).isEqualTo(RELEASED);
            String autumn = leagues.createSeason(leagueId, "Autumn");

            does(admin, "copyTeams(fromSeasonId: %s, toSeasonId: %s)".formatted(seasonId, autumn));

            String copiedHome = jdbcTemplate.queryForObject(
                    "select id from league_team where season_id = ? and name = 'Home'",
                    String.class,
                    Long.valueOf(autumn));
            assertThat(onTeam(copiedHome)).containsExactlyInAnyOrder("captain", "Sam");
        }

        @Test
        void givenBackAfterTheSeason_whileIPlayForAnotherTeam_samIsOnHisOldTeamAgain() {
            leagues.addPlayerToTeam(awayTeamId, memberId(me));
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            endTheSeason();

            assertThat(release(me, sam)).isEqualTo(RELEASED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "Sam");
            assertThat(onTeam(awayTeamId)).containsExactly("me");
        }

        @Test
        void givenBackAfterTheSeason_whileIHaveMyOwnPlaceOnTheTeam_onlyMineIsLeft() {
            leagues.addPlayerToTeam(homeTeamId, memberId(me));
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            endTheSeason();

            assertThat(release(admin, sam)).isEqualTo(RELEASED);

            assertThat(onTeam(homeTeamId)).containsExactlyInAnyOrder("captain", "me");
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void givenBackASecondTime_samIsOnlyOnTheTeamHeWasLastOn(boolean onTheSameTeam) {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            endTheSeason();
            assertThat(release(admin, sam)).isEqualTo(RELEASED);
            does(admin, "setSeasonStatus(input: { seasonId: %s, status: ACTIVE })".formatted(seasonId));
            leagues.addPlayerToTeam(onTheSameTeam ? homeTeamId : awayTeamId, sam);
            assertThat(claim(somebodyElse, sam)).isEqualTo(CLAIMED);

            assertThat(release(admin, sam)).isEqualTo(RELEASED);

            assertThat(Stream.of(homeTeamId, awayTeamId)
                            .filter(teamId -> onTeam(teamId).contains("Sam")))
                    .containsExactly(onTheSameTeam ? homeTeamId : awayTeamId);
        }

        @Test
        void whoMayNotTakeTheName_isRefused_andHasNoButton() {
            String organizer = "thats-me-organizer";
            Account notAMember = account(organizer);
            leagues.addOrgAdmin(organizationId, notAMember.tester(), notAMember.id());
            Account stranger = account("thats-me-stranger");

            assertThat(can(me, sam, "CLAIM")).isTrue();
            assertThat(can(notAMember, sam, "CLAIM")).isFalse();
            assertThat(can(me, memberId(captain), "CLAIM")).isFalse();
            assertThat(claim(notAMember, sam)).isEqualTo(REFUSED);
            assertThat(claim(stranger, sam)).isEqualTo(REFUSED);
            assertThat(claim(me, memberId(captain))).isEqualTo(REFUSED);
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(claim(captain, sam)).isEqualTo(REFUSED);
            assertThat(release(me, memberId(me))).isEqualTo(REFUSED);
        }

        @Test
        void onceTheLeagueIsArchived_nothingChangesAnyMore() {
            String kim = leagues.addTypedName(leagueId, "Kim");
            assertThat(claim(me, kim)).isEqualTo(CLAIMED);
            does(admin, "archiveLeague(leagueId: %s)".formatted(leagueId));

            assertThat(can(me, sam, "CLAIM")).isFalse();
            assertThat(claim(me, sam)).isEqualTo(REFUSED);
            assertThat(namesToGiveBack(me, me)).isEmpty();
            assertThat(release(me, kim)).isEqualTo(REFUSED);
        }

        @Test
        void aNameThatWasErased_isNotGivenBack() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            jdbcTemplate.update("update person set name = null where name = 'Sam'");

            assertThat(namesToGiveBack(admin, me)).isEmpty();
            assertThat(release(admin, sam)).isEqualTo(REFUSED);
        }

        @Test
        void inABlock_theNameThatWasTypedIsNotShown() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(typedNamesShownTo(admin)).containsExactly("Sam");

            block(admin, me);

            assertThat(typedNamesShownTo(admin)).containsExactly((Object) null);
        }

        @Test
        void theCaptainOfTheName_isToldOnce_andNobodyElse() {
            assertThat(claim(account("thats-me-stranger"), sam)).isEqualTo(REFUSED);
            assertThat(toldWith("NAME_TAKEN")).isEmpty();

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(toldWith("NAME_TAKEN")).containsExactly(captain.id());
            Map<String, Object> notice = nameTaken(captain);
            assertThat(notice.get("community")).hasToString("{name=That's Me League}");
            assertThat(notice.get("member")).isEqualTo(Map.of("id", sam, "typedName", "Sam", "release", true));
            assertThat(userIdOf(notice.get("by"))).isEqualTo(me.id().toString());
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void withoutACaptain_theOrganizersAreTold(boolean onATeam) {
            String kim = leagues.addTypedName(leagueId, "Kim");
            if (onATeam) {
                leagues.addPlayerToTeam(awayTeamId, kim);
            }

            assertThat(claim(me, kim)).isEqualTo(CLAIMED);

            assertThat(toldWith("NAME_TAKEN")).containsExactly(admin.id());
        }

        @Test
        void aCaptainWhoTakesTheNameThemselves_tellsNobody() {
            assertThat(claim(captain, sam)).isEqualTo(CLAIMED);

            assertThat(toldWith("NAME_TAKEN")).isEmpty();
        }

        @Test
        void whoIsTold_seesNoNameInABlock_norTheMemberOnceOutOfTheLeague() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            block(captain, me);

            Map<String, Object> inABlock = nameTaken(captain);
            assertThat(inABlock.get("by")).hasToString("{name=null, user=null}");
            assertThat(map(inABlock.get("member")).get("typedName")).isNull();

            does(captain, MemberTestFixtures.leave("leagueId", leagueId));

            assertThat(nameTaken(captain).get("member")).isNull();
        }

        private Map<String, Object> nameTaken(Account viewer) {
            awaitEventPublicationsDrained();
            return viewer.tester()
                    .document("""
                            { notifications(first: 20) { edges { node { ... on NameTakenNotification {
                              community { name } member { id typedName release: can(action: RELEASE) }
                              by { name user { id } }
                            } } } } }
                            """)
                    .execute()
                    .path("notifications.edges[?(@.node.by)].node")
                    .entityList(MAP)
                    .hasSize(1)
                    .get()
                    .getFirst();
        }

        private static Object userIdOf(Object person) {
            return map(map(person).get("user")).get("id");
        }

        private List<Object> typedNamesShownTo(Account viewer) {
            return members(viewer).stream()
                    .flatMap(member -> listOf(member.get("takenNames")).stream())
                    .map(name -> name.get("typedName"))
                    .toList();
        }

        @Test
        void eachGameOfTheName_tellsItsOpenPagesOnce() {
            Sides played = playedWithNumbers();
            Sides coming = game();
            Sides withoutSam = sidesOf(
                    leagues.scheduleGame(seasonId, awayTeamId, leagues.createTeam(seasonId, "Third"), "PUBLIC"));
            Map<String, Long> before = revisions(played, coming, withoutSam);

            try (GameEventFeed feed = GameEventFeed.listening(
                    authenticatedWsTester("thats-me-watcher"),
                    played.gameId(),
                    "... on GameChangedEvent { game { sides { athletes { person { user { id } } } } } }")) {
                assertThat(claim(me, sam)).isEqualTo(CLAIMED);

                assertThat(userIdsOf(listOf(map(feed.next().get("game")).get("sides"))
                                .getFirst()))
                        .contains(me.id().toString());
            }
            Map<String, Long> claimed = revisions(played, coming, withoutSam);
            assertThat(release(me, sam)).isEqualTo(RELEASED);
            Map<String, Long> released = revisions(played, coming, withoutSam);

            for (Sides changed : List.of(played, coming)) {
                String gameId = changed.gameId();
                assertThat(claimed.get(gameId) - before.get(gameId)).isEqualTo(1);
                assertThat(released.get(gameId) - claimed.get(gameId)).isEqualTo(1);
            }
            assertThat(released.get(withoutSam.gameId())).isEqualTo(before.get(withoutSam.gameId()));
        }

        @Test
        void theStatements_growNeitherWithTheGamesNorWithWhoPlaysInThem() {
            playedWithNumbers();
            long ofOneGame = statementsToTake(me, sam);
            assertThat(release(me, sam)).isEqualTo(RELEASED);
            leagues.removeTeamPlayer(placeOf(me));
            for (int i = 0; i < 4; i++) {
                leagues.addPlayerToTeam(homeTeamId, leagues.addTypedName(leagueId, "Home " + i));
                leagues.addPlayerToTeam(awayTeamId, leagues.addTypedName(leagueId, "Away " + i));
            }
            for (int i = 1; i < 30; i++) {
                playedWithNumbers();
            }

            long ofThirtyFullGames = statementsToTake(me, sam);

            assertThat(gamesWithNumbersOf(me)).hasSize(30);
            assertThat(ofThirtyFullGames).isEqualTo(ofOneGame);
        }

        private long statementsToTake(Account account, String memberId) {
            List<Statement> statements = StatementCounter.preparedStatements(
                            () -> assertThat(claim(account, memberId)).isEqualTo(CLAIMED))
                    .statements();
            String changingThread = statements.stream()
                    .filter(statement -> statement.sql().startsWith("update person"))
                    .findFirst()
                    .orElseThrow()
                    .thread();
            return statements.stream()
                    .filter(statement -> statement.thread().equals(changingThread))
                    .count();
        }

        private Sides game() {
            return sidesOf(leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC"));
        }

        private Sides playedWithNumbers() {
            Sides sides = game();
            Long place = jdbcTemplate.queryForObject(
                    "select a.id from game_athlete a join person p on p.id = a.person_id"
                            + " where a.game_id = ? and p.name = 'Sam'",
                    Long.class,
                    Long.valueOf(sides.gameId()));
            rosters.enterAssists(place, 4);
            rosters.letTheStartPass(sides.gameId());
            return sides;
        }

        private List<Map<String, Object>> savedStats() {
            return jdbcTemplate.queryForList(
                    "select xmin::text as written_by, s.* from basketball_stats s order by id");
        }

        private List<String> gamesWithNumbersOf(Account account) {
            return statGameIds(
                    admin.tester(),
                    "basketballStats",
                    null,
                    List.of(account.id().toString()),
                    null);
        }

        private Map<String, Long> revisions(Sides... games) {
            awaitEventPublicationsDrained();
            Map<String, Long> revisions = new HashMap<>();
            for (Sides game : games) {
                revisions.put(
                        game.gameId(),
                        jdbcTemplate.queryForObject(
                                "select coalesce(max(revision), 0) from game_revision where game_id = ?",
                                Long.class,
                                Long.valueOf(game.gameId())));
            }
            return revisions;
        }

        private String memberId(Account account) {
            return leagues.memberId(leagueId, account.id());
        }

        private String placeOf(Account account) {
            return jdbcTemplate.queryForObject(
                    "select l.id from league_team_player l join person p on p.id = l.person_id"
                            + " where p.user_id = ? and l.ended_at is null",
                    String.class,
                    account.id());
        }

        private List<String> onTeam(String teamId) {
            return jdbcTemplate.queryForList(
                    "select concat_ws(' ', case p.user_id when ? then 'me' when ? then 'captain' else p.name end, l.number)"
                            + " from league_team_player l join person p on p.id = l.person_id"
                            + " where l.team_id = ? and l.ended_at is null",
                    String.class,
                    me.id(),
                    captain.id(),
                    Long.valueOf(teamId));
        }

        private void endTheSeason() {
            does(admin, "setSeasonStatus(input: { seasonId: %s, status: COMPLETED })".formatted(seasonId));
        }

        private List<String> shownOnTeam(String teamId) {
            return admin
                    .tester()
                    .document("{ league(idOrSlug: %s) { team(id: %s) { players { number person { name } } } } }"
                            .formatted(leagueId, teamId))
                    .execute()
                    .path("league.team.players[*]")
                    .entityList(MAP)
                    .get()
                    .stream()
                    .map(player -> map(player.get("person")).get("name") + " " + player.get("number"))
                    .toList();
        }

        private boolean mayReport(Account viewer, Sides game) {
            return viewer.tester()
                    .document("{ game(id: %s) { report: can(action: REPORT_RESULT) } }".formatted(game.gameId()))
                    .execute()
                    .path("game.report")
                    .entity(Boolean.class)
                    .get();
        }

        private List<String> numbersOnTheFirstSide(Sides game) {
            return admin.tester()
                    .document("{ game(id: %s) { sides { athletes { number } } } }".formatted(game.gameId()))
                    .execute()
                    .path("game.sides[0].athletes[*].number")
                    .entityList(String.class)
                    .get();
        }

        private List<String> placesInGame(Sides sides) {
            return jdbcTemplate.queryForList(
                    "select case p.user_id when ? then 'me' when ? then 'captain' else p.name end"
                            + " from game_athlete a join person p on p.id = a.person_id where a.game_id = ?",
                    String.class,
                    me.id(),
                    captain.id(),
                    Long.valueOf(sides.gameId()));
        }

        private List<String> memberIdsOnTeam(String teamId) {
            return admin.tester()
                    .document("{ league(idOrSlug: %s) { team(id: %s) { players { member { id } } } } }"
                            .formatted(leagueId, teamId))
                    .execute()
                    .path("league.team.players[*].member.id")
                    .entityList(String.class)
                    .get();
        }

        private List<String> teamsOf(Account account) {
            return account.tester()
                    .document("{ league(idOrSlug: %s) { viewerMember { teams(seasonId: %s) { name } } } }"
                            .formatted(leagueId, seasonId))
                    .execute()
                    .path("league.viewerMember.teams[*].name")
                    .entityList(String.class)
                    .get();
        }

        private List<String> listedMemberIds(Account viewer) {
            return members(viewer).stream()
                    .map(member -> (String) member.get("id"))
                    .toList();
        }

        private boolean can(Account viewer, String memberId, String action) {
            return members(viewer).stream()
                    .filter(member -> member.get("id").equals(memberId))
                    .map(member -> (Boolean) member.get(action.toLowerCase()))
                    .findFirst()
                    .orElseThrow();
        }

        private List<String> namesToGiveBack(Account viewer, Account whoTookThem) {
            return members(viewer).stream()
                    .filter(member -> {
                        Object user = map(member.get("person")).get("user");
                        return user != null
                                && map(user).get("id").equals(whoTookThem.id().toString());
                    })
                    .flatMap(member -> listOf(member.get("takenNames")).stream())
                    .map(name -> name.get("typedName") + " " + name.get("release"))
                    .toList();
        }

        private List<Map<String, Object>> members(Account viewer) {
            return viewer.tester()
                    .document("""
                            { league(idOrSlug: %s) { members(first: 50) { edges { node {
                              id person { user { id } } claim: can(action: CLAIM)
                              takenNames { typedName release: can(action: RELEASE) }
                            } } } } }
                            """.formatted(leagueId))
                    .execute()
                    .path("league.members.edges[*].node")
                    .entityList(MAP)
                    .get();
        }
    }

    @Nested
    class InAGroup {

        private GroupTestFixtures groups;
        private String groupId;
        private String sam;

        @BeforeEach
        void aGroupWithSam() {
            groups = new GroupTestFixtures(admin.tester());
            groupId = groups.createGroup("That's Me Group");
            for (Account account : List.of(me, somebodyElse)) {
                groups.addMember(groupId, account.tester(), account.id());
            }
            sam = groups.addTypedName(groupId, "Sam");
        }

        @Test
        void gamesBeforeAndAhead_areMine_andTheOneBeforeReturns() {
            String before = gameWithSam(4);
            String ahead = gameWithSam(4);
            rosters.letTheStartPass(before);

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(answersOf(before)).containsOnlyKeys(admin.id(), me.id());
            assertThat(answersOf(ahead)).containsOnlyKeys(admin.id(), me.id());

            assertThat(release(me, sam)).isEqualTo(RELEASED);

            assertThat(answersOf(before)).containsOnlyKeys(admin.id());
            assertThat(rosters.guestIdsIn(Long.valueOf(before))).containsExactly(rosters.guestNamed("Sam"));
            assertThat(answersOf(ahead)).containsOnlyKeys(admin.id(), me.id());
        }

        @ParameterizedTest
        @CsvSource({"IN, IN", "OUT, OUT", "WAITING, IN", "INVITED, IN"})
        void inAComingGameOfBoth_myOwnAnswerCounts_andWithoutOneSamsPlace(String mine, String then) {
            String gameId = gameWithSam(mine.equals("IN") ? 3 : 2);
            if (mine.equals("WAITING")) {
                does(somebodyElse, RosterMutations.sayIn(gameId));
            }
            switch (mine) {
                case "IN", "WAITING" -> does(me, RosterMutations.sayIn(gameId));
                case "OUT" -> does(me, RosterMutations.sayCannot(gameId));
                default -> invite(me, gameId);
            }
            does(somebodyElse, RosterMutations.sayIn(gameId));
            assertThat(answersOf(gameId))
                    .containsEntry(me.id(), mine.equals("INVITED") ? null : mine)
                    .containsEntry(somebodyElse.id(), "WAITING");

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            boolean samsPlaceIsFree = mine.equals("IN") || mine.equals("OUT");
            assertThat(answersOf(gameId))
                    .containsEntry(me.id(), then)
                    .containsEntry(somebodyElse.id(), samsPlaceIsFree ? "IN" : "WAITING")
                    .hasSize(3);
            assertThat(rosters.guestIdsIn(Long.valueOf(gameId))).isEmpty();
            assertThat(toldWith("YOUR_ANSWER_CHANGED"))
                    .isEqualTo(samsPlaceIsFree ? List.of(somebodyElse.id()) : List.of());
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void inComingSinglesOfBoth_noSideStaysWithoutAPerson(boolean iPlay) {
            String gameId = createdGame(admin, createGroupGame(TENNIS_SINGLES, 2));
            does(admin, RosterMutations.sayCannot(gameId));
            assertThat(mutationTypename(
                            admin, RosterMutations.addAthlete(UUID.randomUUID(), gameId, null, "memberId: " + sam)))
                    .isEqualTo(RosterMutations.ATHLETE_ADDED);
            does(me, iPlay ? RosterMutations.sayIn(gameId) : RosterMutations.sayCannot(gameId));
            does(somebodyElse, RosterMutations.sayIn(gameId));
            assertThat(answersOf(gameId)).containsEntry(somebodyElse.id(), iPlay ? "WAITING" : "IN");

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(rosters.accountOrNullOnEachSinglesSide(Long.valueOf(gameId)))
                    .containsExactlyElementsOf(
                            iPlay ? List.of(me.id(), somebodyElse.id()) : List.of(somebodyElse.id()));
        }

        @Test
        void aPlayedGameTakenOutOfTheGroup_isSeenOnlyWhileIHaveTheName() {
            String gameId = gameWithSam(4);
            rosters.letTheStartPass(gameId);
            jdbcTemplate.update("update game set group_id = null where id = ?", Long.valueOf(gameId));
            assertThat(gameIds(me, "myGames: true")).isEmpty();
            assertThat(sees(me, gameId)).isFalse();

            assertThat(claim(me, sam)).isEqualTo(CLAIMED);
            assertThat(sees(me, gameId)).isTrue();

            assertThat(release(admin, sam)).isEqualTo(RELEASED);
            assertThat(sees(me, gameId)).isFalse();
        }

        private static boolean sees(Account viewer, String gameId) {
            return viewer.tester()
                    .document("{ game(id: %s) { id } }".formatted(gameId))
                    .execute()
                    .returnResponse()
                    .getErrors()
                    .isEmpty();
        }

        @Test
        void whoeverRunsTheGroup_isTold() {
            assertThat(claim(me, sam)).isEqualTo(CLAIMED);

            assertThat(toldWith("NAME_TAKEN")).containsExactly(admin.id());
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        void aPlayedGameIsAddedWithSam_whileITakeTheName(boolean theGameIsFirst) throws Exception {
            Callable<String> log = () -> (String) logGameRaw(
                            admin,
                            input(
                                    BASKETBALL,
                                    yesterdayInChicago(),
                                    "{ athletes: [{ memberId: %s }] }".formatted(sam),
                                    "{ athletes: [], name: \"Them\" }",
                                    "groupId: " + groupId))
                    .get("__typename");
            Callable<String> take = () -> claim(me, sam);

            List<String> answers = theGameIsFirst
                    ? inQueue(groupId, log, take)
                    : inQueue(groupId, take, log).reversed();

            assertThat(answers).containsExactly(theGameIsFirst ? "LogGameResponse" : REFUSED, CLAIMED);
            assertThat(gameIds(me, "myGames: true")).hasSize(theGameIsFirst ? 1 : 0);
            assertThat(jdbcTemplate.queryForObject(
                            "select count(*) from game_athlete a join person p on p.id = a.person_id"
                                    + " where p.user_id is null",
                            Integer.class))
                    .isZero();
        }

        private String gameWithSam(int places) {
            String gameId = createdGame(admin, createGroupGame(BASKETBALL, places));
            String sideId = RosterMutations.sideFrom(admin.tester(), RosterMutations.addSide(gameId, "Home"));
            assertThat(mutationTypename(
                            admin, RosterMutations.addAthlete(UUID.randomUUID(), gameId, sideId, "memberId: " + sam)))
                    .isEqualTo(RosterMutations.ATHLETE_ADDED);
            does(admin, RosterMutations.sayIn(gameId));
            return gameId;
        }

        private String createGroupGame(String sport, int places) {
            return """
                    createGame(input: {
                      sport: %s, requestId: "%s", localStart: "2030-04-01T18:00", timeZone: "UTC", visibility: PRIVATE,
                      groupId: %s, places: %d
                    })""".formatted(sport, UUID.randomUUID(), groupId, places);
        }

        private void invite(Account account, String gameId) {
            jdbcTemplate.update(
                    "insert into game_athlete (game_id, person_id, invited_by_id)"
                            + " select ?, id, ? from person where user_id = ? and source is null",
                    Long.valueOf(gameId),
                    admin.id(),
                    account.id());
        }
    }

    private List<String> inQueue(String communityId, Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate =
                GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(communityId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private static String claim(Account account, String memberId) {
        return mutationTypename(account, "claimMember(memberId: %s)".formatted(memberId));
    }

    private static String release(Account account, String memberId) {
        return mutationTypename(account, "releaseMember(memberId: %s)".formatted(memberId));
    }

    private static void does(Account account, String call) {
        MemberTestFixtures.does(account.tester(), call);
    }

    private static List<String> gameIds(Account viewer, String filter) {
        return viewer.tester()
                .document("query { games(input: { %s }, first: 50) { edges { node { id } } } }".formatted(filter))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .get();
    }
}
