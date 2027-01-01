package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.security.service.PermissionService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

class DeleteSeasonIntegrationTest extends AbstractFollowIntegrationTest {

    @Autowired
    private S3Client s3Client;

    @MockitoSpyBean
    private PermissionService permissionService;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String seasonId;
    private String homeTeamId;
    private String awayTeamId;

    enum GameIs {
        PLANNED,
        CANCELLED,
        STARTED,
        ENDED,
        FORFEITED,
        WITH_A_RESULT,
        REOPENED,
        REOPENED_AFTER_AN_OBJECTION
    }

    enum Person {
        ADMIN,
        ADMIN_OF_THE_ORGANIZATION,
        MEMBER,
        STRANGER
    }

    @BeforeEach
    void aSeasonWithTwoTeams() {
        admin = account("delete-season-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "PUBLIC");
        seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
    }

    @ParameterizedTest
    @CsvSource({
        "PLANNED,                        true",
        "CANCELLED,                      true",
        "STARTED,                        false",
        "ENDED,                          false",
        "FORFEITED,                      false",
        "WITH_A_RESULT,                  false",
        "REOPENED,                       true",
        "REOPENED_AFTER_AN_OBJECTION,    false"
    })
    void aSeasonIsDeletedWithItsGames_onlyWhileNoneWasPlayed_andThePageIsToldTheSame(GameIs state, boolean deletable) {
        List<String> games = List.of(scheduledGame(), gameThatIs(state));

        assertThat(canDelete(admin.tester())).isEqualTo(deletable);
        assertThat(deleteSeason(admin)).isEqualTo(deletable ? "DeleteSeasonResponse" : REFUSED);

        assertThat(seasonRows()).isEqualTo(deletable ? 0 : 1);
        assertThat(games).allSatisfy(game -> assertThat(gameRows(game)).isEqualTo(deletable ? 0 : 1));
    }

    @Test
    void theNumbersOfItsGames_goWithTheSeason() {
        Long home = Long.valueOf(leagues.sideId(scheduledGame(), "Home"));
        rosters.putOnTeam(admin.id(), home);
        rosters.enterAssists(rosters.placeOn(home, admin.id()), 2);

        assertThat(deleteSeason(admin)).isEqualTo("DeleteSeasonResponse");

        assertThat(jdbcTemplate.queryForObject("select count(*) from basketball_stats", Long.class))
                .isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "'volleyball: { format: INDOOR, bestOf: 3 }', '{ sets: [{ points: 25 }] }',      '{ sets: [{ points: 20 }] }'",
        "'tennis: { format: DOUBLES, bestOf: 3 }',    '{ tennisSets: [{ games: 6 }] }',  '{ tennisSets: [{ games: 4 }] }'"
    })
    void aScoreInSets_keepsTheSeasonToo(String sport, String home, String away) {
        leagueId = leagues.createLeague(organizationId(), "Sets", "PUBLIC", sport);
        seasonId = leagues.createSeason(leagueId);
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
        String game = scheduledGame();
        assertThat(canDelete(admin.tester())).isTrue();
        rosters.letTheStartPass(game);
        MemberTestFixtures.does(admin.tester(), "startGame(input: { id: %s })".formatted(game));
        assertThat(mutation(admin, score(game, home, away), "")).containsEntry("__typename", "SaveGameScoreResponse");
        jdbcTemplate.update(
                "update game set game_status = 'SCHEDULED', started_at = null where id = ?", Long.valueOf(game));

        assertThat(canDelete(admin.tester())).isFalse();
        assertThat(deleteSeason(admin)).isEqualTo(REFUSED);
        assertThat(gameRows(game)).isOne();
    }

    @ParameterizedTest
    @CsvSource({"ADMIN, true", "ADMIN_OF_THE_ORGANIZATION, true", "MEMBER, false", "STRANGER, false"})
    void onlyAnAdministratorDeletesASeason_andThePageIsToldTheSame(Person person, boolean allowed) {
        Account viewer =
                switch (person) {
                    case ADMIN -> admin;
                    case ADMIN_OF_THE_ORGANIZATION -> {
                        Account orgAdmin = account("delete-season-org-admin");
                        leagues.addOrgAdmin(organizationId(), orgAdmin.tester(), orgAdmin.id());
                        yield orgAdmin;
                    }
                    case MEMBER -> {
                        Account member = account("delete-season-member");
                        leagues.addMember(leagueId, member.tester(), member.id());
                        yield member;
                    }
                    case STRANGER -> account("delete-season-stranger");
                };

        assertThat(canDelete(viewer.tester())).isEqualTo(allowed);
        assertThat(deleteSeason(viewer)).isEqualTo(allowed ? "DeleteSeasonResponse" : REFUSED);
        assertThat(seasonRows()).isEqualTo(allowed ? 0 : 1);
    }

    @Test
    void aVisitor_isToldNo() {
        assertThat(canDelete(graphQlTester)).isFalse();
    }

    @Test
    void aSeasonOfAnArchivedLeague_isNotDeleted_andThePageIsToldTheSame() {
        assertThat(mutation(admin, "archiveLeague(leagueId: %s)".formatted(leagueId), ""))
                .containsEntry("__typename", "ArchiveLeagueResponse");

        assertThat(canDelete(admin.tester())).isFalse();
        assertThat(deleteSeason(admin)).isEqualTo(REFUSED);
        assertThat(seasonRows()).isOne();
    }

    @Test
    void theDatabaseKeepsASeasonThatHasAGame() {
        scheduledGame();

        assertThatThrownBy(() -> jdbcTemplate.update("delete from season where id = ?", Long.valueOf(seasonId)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theFilesOfItsGamesGo_andThoseOfAnotherSeasonStay() {
        String first = scheduledGame();
        String second = scheduledGame();
        String otherSeason = leagues.createSeason(leagueId, "Autumn");
        String kept = leagues.scheduleGame(
                otherSeason,
                leagues.createTeam(otherSeason, "Home"),
                leagues.createTeam(otherSeason, "Away"),
                "PUBLIC");
        String keyOfFirst = photoOf(first);
        String keyOfSecond = photoOf(second);
        String keptKey = photoOf(kept);

        assertThat(deleteSeason(admin)).isEqualTo("DeleteSeasonResponse");

        awaitEventPublicationsDrained();
        assertThat(jdbcTemplate.queryForList("select key from resource_metadata", String.class))
                .containsExactly(keptKey);
        verify(s3Client).deleteObject(theFile(keyOfFirst));
        verify(s3Client).deleteObject(theFile(keyOfSecond));
        verify(s3Client, never()).deleteObject(theFile(keptKey));
        assertThat(gameRows(kept)).isOne();
    }

    @Test
    void aSeasonWithManyGames_costsNoMoreStatementsThanOneWithOne() {
        scheduledGame();
        StatementCounter.Statements forOne = StatementCounter.preparedStatements(
                () -> assertThat(deleteSeason(admin)).isEqualTo("DeleteSeasonResponse"));

        seasonId = leagues.createSeason(leagueId, "Autumn");
        homeTeamId = leagues.createTeam(seasonId, "Home");
        awayTeamId = leagues.createTeam(seasonId, "Away");
        for (int number = 0; number < 20; number++) {
            scheduledGame();
        }
        StatementCounter.Statements forTwenty = StatementCounter.preparedStatements(
                () -> assertThat(deleteSeason(admin)).isEqualTo("DeleteSeasonResponse"));

        assertThat(forTwenty.count()).as("%s", forTwenty).isEqualTo(forOne.count());
    }

    @Test
    void aListOfSeasons_isAskedAtOnce() {
        Cost forTwo = costOfAskingEverySeason();
        for (int number = 0; number < 4; number++) {
            leagues.createSeason(leagueId, "Season " + number);
        }

        assertThat(costOfAskingEverySeason()).isEqualTo(forTwo);
    }

    private record Cost(long statements, long policyRequests) {}

    private Cost costOfAskingEverySeason() {
        Function<String, Cost> cost = selection -> {
            clearInvocations(permissionService);
            long statements = StatementCounter.preparedStatements(() -> admin.tester()
                            .document("query { league(idOrSlug: %s) { seasons(first: 10) { edges { node { %s } } } } }"
                                    .formatted(leagueId, selection))
                            .execute()
                            .path("league.seasons.edges")
                            .hasValue())
                    .count();
            return new Cost(
                    statements,
                    mockingDetails(permissionService).getInvocations().size());
        };
        Cost plain = cost.apply("id");
        Cost withTheActions = cost.apply(
                "id delete: can(action: DELETE) update: can(action: UPDATE) addTeams: can(action: ADD_TEAMS)");
        return new Cost(
                withTheActions.statements() - plain.statements(),
                withTheActions.policyRequests() - plain.policyRequests());
    }

    private String gameThatIs(GameIs state) {
        String game = scheduledGame();
        rosters.letTheStartPass(game);
        List<String> calls = new ArrayList<>();
        switch (state) {
            case PLANNED -> {}
            case CANCELLED -> calls.add("cancelGame(input: { gameId: %s })".formatted(game));
            case STARTED -> calls.add("startGame(input: { id: %s })".formatted(game));
            case ENDED ->
                calls.addAll(List.of(
                        "startGame(input: { id: %s })".formatted(game), "endGame(input: { id: %s })".formatted(game)));
            case FORFEITED -> calls.add(LeagueTestFixtures.forfeit(game, leagues.sideId(game, "Home")));
            case WITH_A_RESULT -> calls.add(report(game));
            case REOPENED -> calls.addAll(List.of(report(game), LeagueTestFixtures.reopen(game)));
            case REOPENED_AFTER_AN_OBJECTION -> {
                MemberTestFixtures.does(playerOf(homeTeamId, "home").tester(), report(game));
                MemberTestFixtures.does(playerOf(awayTeamId, "away").tester(), LeagueTestFixtures.dispute(game));
                calls.addAll(List.of(report(game), LeagueTestFixtures.reopen(game)));
            }
        }
        for (String call : calls) {
            assertThat((String) mutation(admin, call, "").get("__typename"))
                    .as(call)
                    .endsWith("Response");
        }
        return game;
    }

    private Account playerOf(String teamId, String name) {
        Account player = account("delete-season-player-" + name);
        leagues.addMember(leagueId, player.tester(), player.id());
        leagues.addPlayerToTeam(teamId, leagues.memberId(leagueId, player.id()));
        return player;
    }

    private String report(String game) {
        return LeagueTestFixtures.report(game, leagues.sideId(game, "Home"), 21, leagues.sideId(game, "Away"), 15);
    }

    private String score(String game, String home, String away) {
        return "saveGameScore(input: { gameId: %s, sides: [{ sideId: %s, score: %s }, { sideId: %s, score: %s }] })"
                .formatted(game, leagues.sideId(game, "Home"), home, leagues.sideId(game, "Away"), away);
    }

    private String scheduledGame() {
        return leagues.scheduleGame(seasonId, homeTeamId, awayTeamId, "PUBLIC");
    }

    private String photoOf(String gameId) {
        String key = UUID.randomUUID().toString();
        Long resourceId = jdbcTemplate.queryForObject(
                "insert into resource_metadata (purpose, owner_entity_id, user_id, created_by, key, size, format,"
                        + " resource_status, created_date)"
                        + " values ('GAME_MEDIA', ?, ?, ?, ?, 1024, 'PNG', 'PERMANENT', now()) returning id",
                Long.class,
                Long.valueOf(gameId),
                admin.id(),
                admin.id(),
                key);
        jdbcTemplate.update(
                "insert into game_media (game_id, user_id, created_by, media_type, media_source, url, resource_id)"
                        + " values (?, ?, ?, 'IMAGE', 'UPLOAD', ?, ?)",
                Long.valueOf(gameId),
                admin.id(),
                admin.id(),
                key,
                resourceId);
        return key;
    }

    private static DeleteObjectRequest theFile(String key) {
        return argThat((DeleteObjectRequest request) ->
                request != null && request.key().equals(key));
    }

    private boolean canDelete(GraphQlTester viewer) {
        return viewer.document("query { league(idOrSlug: %s) { season(id: %s) { can(action: DELETE) } } }"
                        .formatted(leagueId, seasonId))
                .execute()
                .path("league.season.can")
                .entity(Boolean.class)
                .get();
    }

    private String deleteSeason(Account caller) {
        return (String) mutation(caller, "deleteSeason(seasonId: %s)".formatted(seasonId), "")
                .get("__typename");
    }

    private String organizationId() {
        return jdbcTemplate.queryForObject(
                "select organization_id::text from league where id = ?", String.class, Long.valueOf(leagueId));
    }

    private int seasonRows() {
        return jdbcTemplate.queryForObject(
                "select count(*) from season where id = ?", Integer.class, Long.valueOf(seasonId));
    }

    private int gameRows(String gameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game where id = ?", Integer.class, Long.valueOf(gameId));
    }
}
