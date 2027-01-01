package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Answer.ALLOWED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Answer.REFUSED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.BLOCKED_BY_AN_EDITOR;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.BLOCKED_THE_OWNER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.EDITOR;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.EDITOR_BLOCKED_BY_AN_EDITOR;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.GROUP_ADMIN;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.GROUP_MEMBER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.GROUP_PLAYER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.INVITED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.LEAGUE_ADMIN;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.LEAGUE_MEMBER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.ON_THE_OTHER_TEAM;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.OWNER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.PLAYER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Person.STRANGER;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_LEAGUE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_LEAGUE_WITH_A_SENT_SCORE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_ONE_TEAM;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_PLANNED_IN_A_GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ARCHIVED_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.FOOTBALL;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.FULL_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.FULL_TEAM;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.HALF_FULL_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LEAGUE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LEAGUE_TOMORROW;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LEAGUE_WITH_A_SENT_SCORE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.LOGGED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.MANAGER_ONLY;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.MEMBER_AND_GUEST;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.ONE_TEAM;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PICKUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PLANNED_IN_A_GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PROTECTED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PROTECTED_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.PUBLIC_GROUP;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.SELF_REPORT;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.STARTED_YESTERDAY;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.TOMORROW;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.TOMORROW_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.TWO_DAYS_AGO;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Place.TWO_DAYS_AGO_SINGLES;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.CANCELLED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.COMPLETE;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.CONFIRMED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.FORFEITED;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.IN_PROGRESS;
import static com.wilton.playground.integration.GameActionsMatchTheChecksIntegrationTest.Stage.SCHEDULED;
import static com.wilton.playground.integration.RosterMutations.addSide;
import static com.wilton.playground.integration.RosterMutations.addToSingles;
import static com.wilton.playground.integration.RosterMutations.removeAthletes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameSideAction;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.resource.domain.FileFormat;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class GameActionsMatchTheChecksIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String UPDATE = "updateGame(input: { id: %1$s, description: \"Later\" })";
    private static final String SET_VISIBILITY = "updateGame(input: { id: %1$s, visibility: PRIVATE })";
    private static final String TAKE_OUT = "updateGame(input: { id: %1$s, groupId: null })";
    private static final String DELETE = "deleteGame(input: { id: %1$s })";
    private static final String START = "startGame(input: { id: %1$s })";
    private static final String END = "endGame(input: { id: %1$s })";
    private static final String CANCEL = "cancelGame(input: { gameId: %1$s, note: \"Rain\" })";
    private static final String RESUME = "resumeGame(input: { gameId: %1$s })";
    private static final String FINALIZE = "finalizeGameResults(input: { id: %1$s })";
    private static final String UNFINALIZE = "unfinalizeGameResults(input: { id: %1$s })";
    private static final String TOTALS = "totals: [{ sideId: %10$d, total: 21 }, { sideId: %11$d, total: 15 }]";
    private static final String REPORT = "reportGameResult(input: { gameId: %1$s, " + TOTALS + " })";
    private static final String CONFIRM = "confirmGameResult(input: { gameId: %1$s, " + TOTALS + " })";
    private static final String DISPUTE = "disputeGameResult(input: { gameId: %1$s })";
    private static final String WITHDRAW = "withdrawGameResult(input: { gameId: %1$s })";
    private static final String REOPEN = "reopenGameResult(input: { gameId: %1$s, reason: \"Wrong\" })";
    private static final String FORFEIT = "forfeitGame(input: { gameId: %1$s, winnerSideId: %10$d })";
    private static final String STATE_THE_WINNER =
            "recordGameWithoutScore(input: { gameId: %1$s, winnerSideId: %10$d })";
    private static final String ADD_EDITOR = "addGameEditor(input: { gameId: %1$s, userId: %2$d })";
    private static final String REMOVE_EDITOR = "removeGameEditor(input: { gameId: %1$s, userId: %3$d })";
    private static final String TRANSFER = "transferGameOwnership(input: { gameId: %1$s, userId: %2$d })";
    private static final String INVITE = "sendGameInvitations(input: { gameId: %1$s, userIds: [%2$d] })";

    private static final String TO_TEAM =
            "addAthlete(input: { requestId: \"%7$s\", gameId: %1$s, sideId: %4$d, athlete: ";
    private static final String TO_SINGLES = "addAthlete(input: { requestId: \"%7$s\", gameId: %1$s, athlete: ";
    private static final String JOIN_TEAM = TO_TEAM + "{ userId: %5$d } })";
    private static final String ADD_TO_TEAM = TO_TEAM + "{ userId: %2$d } })";
    private static final String ADD_GUEST = TO_TEAM + "{ guestName: \"Dave\" } })";
    private static final String BRING_GUEST = TO_TEAM + "{ guestName: \"Ed\" } })";
    private static final String BRING_GUEST_TO_SINGLES = TO_SINGLES + "{ guestName: \"Ed\" } })";
    private static final String JOIN_SINGLES = TO_SINGLES + "{ userId: %5$d } })";
    private static final String ADD_TO_SINGLES = TO_SINGLES + "{ userId: %2$d } })";
    private static final String ADD_TEAM = "addSide(input: { requestId: \"%7$s\", gameId: %1$s, name: \"New\" })";
    private static final String REMOVE_TEAM = "removeSide(input: { id: %4$d })";
    private static final String LEAVE = "removeAthletes(input: { gameId: %1$s, athleteIds: [%6$d] })";
    private static final String MOVE_ONESELF = "moveAthlete(input: { athleteId: %6$d, sideId: %4$d })";
    private static final String MOVE_ANOTHER = "moveAthlete(input: { athleteId: %12$d, sideId: %4$d })";
    private static final String TAKE_ANOTHER_OFF = "removeAthletes(input: { gameId: %1$s, athleteIds: [%12$d] })";
    private static final String SAY_IN = "answerGame(input: { gameId: %1$s, answer: IN })";
    private static final String SAY_IN_ON_THE_TEAM = "answerGame(input: { gameId: %1$s, answer: IN, sideId: %4$d })";

    private static final String SAVE_OWN_STATS =
            "saveBasketballStats(input: { gameId: %1$s, requestId: \"%7$s\", stats: [{ athleteId: %6$d, set: { assists: 2 } }] })";
    private static final String SAVE_ANOTHERS_STATS =
            "saveBasketballStats(input: { gameId: %1$s, requestId: \"%7$s\", stats: [{ athleteId: %12$d, set: { assists: 2 } }] })";
    private static final String SAVE_OWN_AND_ANOTHERS_STATS =
            "saveBasketballStats(input: { gameId: %1$s, requestId: \"%7$s\", stats: [{ athleteId: %6$d, set: { assists: 2 } }, { athleteId: %12$d, set: { assists: 2 } }] })";
    private static final String SAVE_OWN_DEFENSIVE_STATS =
            "saveFootballDefensiveStats(input: { gameId: %1$s, requestId: \"%7$s\", stats: [{ athleteId: %6$d, set: { soloTackles: 2 } }] })";

    private static final String SAVE_POINTS = "saveGameScore(input: { gameId: %1$s, sides: ["
            + "{ sideId: %10$d, score: { points: 21 } }, { sideId: %11$d, score: { points: 15 } }] })";
    private static final String SAVE_SETS = "saveGameScore(input: { gameId: %1$s, sides: ["
            + "{ sideId: %10$d, score: { tennisSets: [{ games: 6 }] } },"
            + " { sideId: %11$d, score: { tennisSets: [{ games: 3 }] } }] })";

    private static final String LINK = "https://example.com/clip";
    private static final String ADD_LINK = "addGameMediaLink(input: { gameId: %1$s, url: \"" + LINK + "\" })";
    private static final String REQUEST_UPLOAD =
            "requestUpload(input: { mimeType: \"image/png\", size: 1024, context: { gameMedia: { gameId: %1$s } } })";
    private static final String CONFIRM_UPLOAD = "confirmGameMediaUpload(input: { resourceId: %8$d })";
    private static final String DELETE_ANOTHERS_MEDIA = "deleteGameMedia(input: { id: %9$d })";

    private static final Set<GameAction> JOINING = Set.of(GameAction.JOIN, GameAction.ADD_PARTICIPANTS);
    private static final Set<GameAction> LEAVING = Set.of(GameAction.LEAVE, GameAction.ADD_PARTICIPANTS);
    private static final Set<GameAction> ENTERING_OWN_STATS =
            Set.of(GameAction.ENTER_OWN_STATS, GameAction.ENTER_STATS);

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @MockitoBean
    private UrlResolutionService urlResolutionService;

    private UploadTestFixtures uploads;

    @BeforeEach
    void stubTheStorageAndTheLink() {
        uploads = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        uploads.stubPresign();
        uploads.stubObjectPresent();
        when(urlResolutionService.resolve(any()))
                .thenReturn(
                        new UrlResolutionResult(MediaType.LINK, MediaSource.CUSTOM_URL, LINK, null, null, null, null));
    }

    enum Person {
        OWNER,
        EDITOR,
        PLAYER,
        LEAGUE_ADMIN,
        LEAGUE_MEMBER,
        GROUP_ADMIN,
        GROUP_MEMBER,
        GROUP_PLAYER,
        STRANGER,
        INVITED,
        ON_THE_OTHER_TEAM,
        BLOCKED_THE_OWNER,
        BLOCKED_BY_AN_EDITOR,
        EDITOR_BLOCKED_BY_AN_EDITOR
    }

    enum Place {
        PICKUP,
        ONE_TEAM,
        SELF_REPORT,
        MANAGER_ONLY,
        FOOTBALL,
        PROTECTED,
        FULL_TEAM,
        MEMBER_AND_GUEST,
        SINGLES,
        HALF_FULL_SINGLES,
        FULL_SINGLES,
        PROTECTED_SINGLES,
        TOMORROW,
        TOMORROW_SINGLES,
        TWO_DAYS_AGO,
        TWO_DAYS_AGO_SINGLES,
        STARTED_YESTERDAY,
        LOGGED,
        LEAGUE,
        LEAGUE_TOMORROW,
        LEAGUE_WITH_A_SENT_SCORE,
        ARCHIVED_LEAGUE,
        ARCHIVED_LEAGUE_WITH_A_SENT_SCORE,
        GROUP,
        PUBLIC_GROUP,
        PLANNED_IN_A_GROUP,
        ARCHIVED_GROUP,
        ARCHIVED_PLANNED_IN_A_GROUP,
        ARCHIVED_ONE_TEAM,
        ARCHIVED_SINGLES
    }

    enum Stage {
        SCHEDULED,
        IN_PROGRESS,
        COMPLETE,
        CONFIRMED,
        CANCELLED,
        FORFEITED
    }

    enum Answer {
        ALLOWED,
        REFUSED
    }

    private record Row(
            String mutation, Set<GameAction> anyOf, Person person, Place place, Stage stage, Answer expected) {

        String field() {
            return mutation.substring(0, mutation.indexOf('('));
        }

        Set<String> expectedAnswers() {
            return Set.of(expected == ALLOWED ? StringUtils.capitalize(field()) + "Response" : "RefusedError");
        }

        @Override
        public String toString() {
            return "%s by %s, %s %s: %s".formatted(field(), person, place, stage, expected);
        }
    }

    private record Scene(String gameId, Map<Person, Account> people, Account otherEditor, Account newcomer) {}

    @ParameterizedTest(name = "{0}")
    @MethodSource({
        "changingTheGame",
        "playingTheGame",
        "callingTheGameOff",
        "theResults",
        "theResultOfALeaguesGame",
        "theEditors",
        "invitations",
        "joiningATeam",
        "joiningSingles",
        "joiningAfterTheGame",
        "addingOthers",
        "addingGuestsAndTakingOthersOff",
        "bringingAGuest",
        "movingOneself",
        "movingOthers",
        "leaving",
        "answering",
        "enteringStats",
        "theScore",
        "theWinnerWithoutAScore",
        "addingMedia",
        "deletingAnothersMedia"
    })
    void theButtonAndTheMutation_giveTheExpectedAnswer(Row row) {
        Scene scene = scene(row);
        String gameId = scene.gameId();
        Account person = scene.people().get(row.person());
        Long teamId = teamOf(gameId);
        List<Long> sides = rosters.sidesOf(Long.valueOf(gameId));
        awaitEventPublicationsDrained();
        List<Map<String, Object>> before = stored(gameId);

        boolean offered = row.mutation().equals(SAY_IN_ON_THE_TEAM)
                ? offeredOnTeam(person, gameId, teamId, GameSideAction.ANSWER)
                : offered(person, gameId, teamId, row.anyOf());
        String answer = mutationTypename(
                person,
                row.mutation()
                        .formatted(
                                gameId,
                                scene.newcomer().id(),
                                scene.otherEditor().id(),
                                teamId,
                                person.id(),
                                placeOf(person, gameId),
                                UUID.randomUUID(),
                                uploadFor(gameId),
                                mediaOf(gameId),
                                firstOrNull(sides),
                                firstOrNull(sides.reversed()),
                                placeOf(scene.otherEditor(), gameId)));

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(offered ? ALLOWED : REFUSED).as("the button").isEqualTo(row.expected());
            softly.assertThat(answer).as("the mutation").isIn(row.expectedAnswers());
            softly.assertThat(stored(gameId).equals(before))
                    .as("what is stored is unchanged")
                    .isEqualTo(row.expected() == REFUSED);
        });
    }

    @Test
    void anAdminTakesOthersOffAForfeitedGame_thoughThePageOffersNothing() {
        Scene scene =
                scene(row(TAKE_ANOTHER_OFF, GameAction.ADD_PARTICIPANTS, LEAGUE_ADMIN, LEAGUE, FORFEITED, ALLOWED));
        String gameId = scene.gameId();
        Account admin = scene.people().get(LEAGUE_ADMIN);

        assertThat(offered(admin, gameId, null, Set.of(GameAction.ADD_PARTICIPANTS)))
                .isFalse();
        change(admin, removeAthletes(gameId, placeOf(scene.otherEditor(), gameId)));

        assertThat(placeOf(scene.otherEditor(), gameId)).isNull();
        assertThat(stageOf(gameId)).isEqualTo(FORFEITED);
    }

    @Test
    void aPlayerOfAClosedGame_entersAScoreAndAWinnerWithoutOne_onceItIsOpenedAgain() {
        Scene scene = scene(row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, GROUP, CONFIRMED, REFUSED));
        String gameId = scene.gameId();
        Account player = scene.people().get(PLAYER);
        Sides sides = sidesOf(gameId);
        assertThat(offered(player, gameId, null, Set.of(GameAction.ENTER_RESULT)))
                .isFalse();
        assertThat(offered(player, gameId, null, Set.of(GameAction.RECORD_WITHOUT_SCORE)))
                .isFalse();

        change(scene.people().get(OWNER), UNFINALIZE.formatted(gameId));

        assertThat(offered(player, gameId, null, Set.of(GameAction.ENTER_RESULT)))
                .isTrue();
        assertThat(offered(player, gameId, null, Set.of(GameAction.RECORD_WITHOUT_SCORE)))
                .isTrue();
        change(player, saveGameScore(sides, "{ points: 21 }", "{ points: 15 }"));
        change(
                player,
                "recordGameWithoutScore(input: { gameId: %s, winnerSideId: %d })".formatted(gameId, sides.first()));
    }

    private static Stream<Row> changingTheGame() {
        return Stream.of(
                row(UPDATE, GameAction.UPDATE, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(UPDATE, GameAction.UPDATE, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(UPDATE, GameAction.UPDATE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(UPDATE, GameAction.UPDATE, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(UPDATE, GameAction.UPDATE, OWNER, GROUP, SCHEDULED, ALLOWED),
                row(UPDATE, GameAction.UPDATE, EDITOR, GROUP, SCHEDULED, REFUSED),
                row(UPDATE, GameAction.UPDATE, EDITOR, LEAGUE, SCHEDULED, REFUSED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, GROUP_ADMIN, PUBLIC_GROUP, SCHEDULED, ALLOWED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, OWNER, PUBLIC_GROUP, SCHEDULED, REFUSED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, OWNER, PICKUP, CANCELLED, REFUSED),
                row(SET_VISIBILITY, GameAction.SET_VISIBILITY, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(TAKE_OUT, GameAction.CHANGE_GROUP, GROUP_ADMIN, PLANNED_IN_A_GROUP, SCHEDULED, ALLOWED),
                row(TAKE_OUT, GameAction.CHANGE_GROUP, OWNER, PLANNED_IN_A_GROUP, SCHEDULED, REFUSED),
                row(TAKE_OUT, GameAction.CHANGE_GROUP, GROUP_ADMIN, PLANNED_IN_A_GROUP, CANCELLED, REFUSED),
                row(TAKE_OUT, GameAction.CHANGE_GROUP, GROUP_ADMIN, GROUP, SCHEDULED, REFUSED),
                row(TAKE_OUT, GameAction.CHANGE_GROUP, GROUP_ADMIN, ARCHIVED_PLANNED_IN_A_GROUP, SCHEDULED, REFUSED),
                row(UPDATE, GameAction.UPDATE, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(UPDATE, GameAction.UPDATE, OWNER, PICKUP, CANCELLED, REFUSED),
                row(UPDATE, GameAction.UPDATE, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(UPDATE, GameAction.UPDATE, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(UPDATE, GameAction.UPDATE, GROUP_ADMIN, ARCHIVED_GROUP, SCHEDULED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(DELETE, GameAction.DELETE, OWNER, PICKUP, CANCELLED, ALLOWED),
                row(DELETE, GameAction.DELETE, OWNER, PICKUP, CONFIRMED, ALLOWED),
                row(DELETE, GameAction.DELETE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(DELETE, GameAction.DELETE, LEAGUE_ADMIN, LEAGUE, CANCELLED, ALLOWED),
                row(DELETE, GameAction.DELETE, GROUP_ADMIN, PLANNED_IN_A_GROUP, SCHEDULED, ALLOWED),
                row(DELETE, GameAction.DELETE, GROUP_ADMIN, PLANNED_IN_A_GROUP, CONFIRMED, ALLOWED),
                row(DELETE, GameAction.DELETE, GROUP_ADMIN, GROUP, SCHEDULED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, GROUP, CANCELLED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, GROUP, IN_PROGRESS, ALLOWED),
                row(DELETE, GameAction.DELETE, GROUP_ADMIN, GROUP, CONFIRMED, ALLOWED),
                row(DELETE, GameAction.DELETE, GROUP_PLAYER, GROUP, IN_PROGRESS, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, ARCHIVED_GROUP, CANCELLED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, ARCHIVED_LEAGUE, CANCELLED, ALLOWED),
                row(DELETE, GameAction.DELETE, OWNER, ARCHIVED_PLANNED_IN_A_GROUP, CANCELLED, ALLOWED),
                row(DELETE, GameAction.DELETE, EDITOR, PICKUP, SCHEDULED, REFUSED),
                row(DELETE, GameAction.DELETE, LEAGUE_ADMIN, LEAGUE, CONFIRMED, REFUSED),
                row(DELETE, GameAction.DELETE, LEAGUE_ADMIN, LEAGUE, FORFEITED, REFUSED),
                row(DELETE, GameAction.DELETE, EDITOR, LEAGUE, SCHEDULED, REFUSED),
                row(DELETE, GameAction.DELETE, GROUP_PLAYER, PLANNED_IN_A_GROUP, SCHEDULED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, ARCHIVED_LEAGUE, FORFEITED, REFUSED),
                row(DELETE, GameAction.DELETE, OWNER, ARCHIVED_PLANNED_IN_A_GROUP, SCHEDULED, REFUSED));
    }

    private static Stream<Row> playingTheGame() {
        return Stream.of(
                row(START, GameAction.START, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(START, GameAction.START, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(START, GameAction.START, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(START, GameAction.START, GROUP_PLAYER, GROUP, SCHEDULED, ALLOWED),
                row(START, GameAction.START, PLAYER, GROUP, SCHEDULED, REFUSED),
                row(START, GameAction.START, GROUP_MEMBER, GROUP, SCHEDULED, REFUSED),
                row(START, GameAction.START, GROUP_PLAYER, ARCHIVED_GROUP, SCHEDULED, REFUSED),
                row(START, GameAction.START, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(START, GameAction.START, OWNER, PICKUP, IN_PROGRESS, REFUSED),
                row(START, GameAction.START, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(END, GameAction.END, OWNER, PICKUP, IN_PROGRESS, ALLOWED),
                row(END, GameAction.END, GROUP_PLAYER, GROUP, IN_PROGRESS, ALLOWED),
                row(END, GameAction.END, PLAYER, GROUP, IN_PROGRESS, REFUSED),
                row(END, GameAction.END, PLAYER, PICKUP, IN_PROGRESS, REFUSED),
                row(END, GameAction.END, OWNER, PICKUP, SCHEDULED, REFUSED),
                row(END, GameAction.END, OWNER, ARCHIVED_LEAGUE, IN_PROGRESS, REFUSED));
    }

    private static Stream<Row> callingTheGameOff() {
        return Stream.of(
                row(CANCEL, GameAction.CANCEL, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(CANCEL, GameAction.CANCEL, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(CANCEL, GameAction.CANCEL, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(CANCEL, GameAction.CANCEL, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(CANCEL, GameAction.CANCEL, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(CANCEL, GameAction.CANCEL, GROUP_MEMBER, GROUP, SCHEDULED, REFUSED),
                row(CANCEL, GameAction.CANCEL, OWNER, PICKUP, IN_PROGRESS, REFUSED),
                row(CANCEL, GameAction.CANCEL, OWNER, PICKUP, CANCELLED, REFUSED),
                row(CANCEL, GameAction.CANCEL, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(CANCEL, GameAction.CANCEL, GROUP_ADMIN, ARCHIVED_GROUP, SCHEDULED, REFUSED),
                row(RESUME, GameAction.RESUME, OWNER, PICKUP, CANCELLED, ALLOWED),
                row(RESUME, GameAction.RESUME, EDITOR, PICKUP, CANCELLED, ALLOWED),
                row(RESUME, GameAction.RESUME, LEAGUE_ADMIN, LEAGUE, CANCELLED, ALLOWED),
                row(RESUME, GameAction.RESUME, GROUP_ADMIN, GROUP, CANCELLED, ALLOWED),
                row(RESUME, GameAction.RESUME, PLAYER, PICKUP, CANCELLED, REFUSED),
                row(RESUME, GameAction.RESUME, GROUP_MEMBER, GROUP, CANCELLED, REFUSED),
                row(RESUME, GameAction.RESUME, OWNER, PICKUP, SCHEDULED, REFUSED),
                row(RESUME, GameAction.RESUME, OWNER, ARCHIVED_LEAGUE, CANCELLED, REFUSED),
                row(RESUME, GameAction.RESUME, GROUP_ADMIN, ARCHIVED_GROUP, CANCELLED, REFUSED));
    }

    private static Stream<Row> theResults() {
        return Stream.of(
                row(FINALIZE, GameAction.FINALIZE_RESULTS, EDITOR, PICKUP, COMPLETE, ALLOWED),
                row(FINALIZE, GameAction.FINALIZE_RESULTS, PLAYER, PICKUP, COMPLETE, REFUSED),
                row(FINALIZE, GameAction.FINALIZE_RESULTS, EDITOR, PICKUP, IN_PROGRESS, REFUSED),
                row(FINALIZE, GameAction.FINALIZE_RESULTS, OWNER, LOGGED, COMPLETE, REFUSED),
                row(FINALIZE, GameAction.FINALIZE_RESULTS, OWNER, LEAGUE, COMPLETE, REFUSED),
                row(FINALIZE, GameAction.FINALIZE_RESULTS, OWNER, ARCHIVED_GROUP, COMPLETE, REFUSED),
                row(UNFINALIZE, GameAction.UNFINALIZE_RESULTS, EDITOR, PICKUP, CONFIRMED, ALLOWED),
                row(UNFINALIZE, GameAction.UNFINALIZE_RESULTS, PLAYER, PICKUP, CONFIRMED, REFUSED),
                row(UNFINALIZE, GameAction.UNFINALIZE_RESULTS, EDITOR, PICKUP, COMPLETE, REFUSED),
                row(UNFINALIZE, GameAction.UNFINALIZE_RESULTS, OWNER, LEAGUE, CONFIRMED, REFUSED),
                row(UNFINALIZE, GameAction.UNFINALIZE_RESULTS, OWNER, ARCHIVED_GROUP, CONFIRMED, REFUSED));
    }

    private static Stream<Row> theResultOfALeaguesGame() {
        return Stream.of(
                row(REPORT, GameAction.REPORT_RESULT, OWNER, LEAGUE, SCHEDULED, ALLOWED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, LEAGUE, COMPLETE, ALLOWED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_MEMBER, LEAGUE, COMPLETE, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, EDITOR, LEAGUE, COMPLETE, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, LEAGUE, CANCELLED, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, LEAGUE, CONFIRMED, ALLOWED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, LEAGUE, FORFEITED, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, LEAGUE_TOMORROW, SCHEDULED, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, LEAGUE_ADMIN, ARCHIVED_LEAGUE, COMPLETE, REFUSED),
                row(REPORT, GameAction.REPORT_RESULT, OWNER, PICKUP, COMPLETE, REFUSED),
                row(REPORT, GameAction.SETTLE_RESULT, LEAGUE_ADMIN, LEAGUE, COMPLETE, ALLOWED),
                row(REPORT, GameAction.SETTLE_RESULT, LEAGUE_MEMBER, LEAGUE, COMPLETE, REFUSED),
                row(REPORT, GameAction.SETTLE_RESULT, LEAGUE_ADMIN, LEAGUE, CANCELLED, REFUSED),
                row(REPORT, GameAction.SETTLE_RESULT, LEAGUE_ADMIN, ARCHIVED_LEAGUE, COMPLETE, REFUSED),
                row(CONFIRM, GameAction.CONFIRM_RESULT, LEAGUE_ADMIN, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, ALLOWED),
                row(CONFIRM, GameAction.CONFIRM_RESULT, PLAYER, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, REFUSED),
                row(CONFIRM, GameAction.CONFIRM_RESULT, LEAGUE_ADMIN, LEAGUE, COMPLETE, REFUSED),
                row(
                        CONFIRM,
                        GameAction.CONFIRM_RESULT,
                        LEAGUE_ADMIN,
                        ARCHIVED_LEAGUE_WITH_A_SENT_SCORE,
                        COMPLETE,
                        REFUSED),
                row(DISPUTE, GameAction.DISPUTE_RESULT, ON_THE_OTHER_TEAM, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, ALLOWED),
                row(DISPUTE, GameAction.DISPUTE_RESULT, PLAYER, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, REFUSED),
                row(DISPUTE, GameAction.DISPUTE_RESULT, LEAGUE_ADMIN, LEAGUE, COMPLETE, REFUSED),
                row(
                        DISPUTE,
                        GameAction.DISPUTE_RESULT,
                        ON_THE_OTHER_TEAM,
                        ARCHIVED_LEAGUE_WITH_A_SENT_SCORE,
                        COMPLETE,
                        REFUSED),
                row(WITHDRAW, GameAction.WITHDRAW_RESULT, PLAYER, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, ALLOWED),
                row(
                        WITHDRAW,
                        GameAction.WITHDRAW_RESULT,
                        ON_THE_OTHER_TEAM,
                        LEAGUE_WITH_A_SENT_SCORE,
                        COMPLETE,
                        REFUSED),
                row(WITHDRAW, GameAction.WITHDRAW_RESULT, OWNER, LEAGUE, CONFIRMED, REFUSED),
                row(WITHDRAW, GameAction.WITHDRAW_RESULT, PLAYER, ARCHIVED_LEAGUE_WITH_A_SENT_SCORE, COMPLETE, REFUSED),
                row(REOPEN, GameAction.REOPEN_RESULT, LEAGUE_ADMIN, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, ALLOWED),
                row(REOPEN, GameAction.REOPEN_RESULT, LEAGUE_ADMIN, LEAGUE, CONFIRMED, ALLOWED),
                row(REOPEN, GameAction.REOPEN_RESULT, LEAGUE_ADMIN, LEAGUE, FORFEITED, ALLOWED),
                row(REOPEN, GameAction.REOPEN_RESULT, PLAYER, LEAGUE_WITH_A_SENT_SCORE, COMPLETE, REFUSED),
                row(REOPEN, GameAction.REOPEN_RESULT, LEAGUE_ADMIN, LEAGUE, CANCELLED, REFUSED),
                row(REOPEN, GameAction.REOPEN_RESULT, LEAGUE_ADMIN, ARCHIVED_LEAGUE, CONFIRMED, REFUSED),
                row(FORFEIT, GameAction.FORFEIT, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(FORFEIT, GameAction.FORFEIT, OWNER, LEAGUE, IN_PROGRESS, ALLOWED),
                row(FORFEIT, GameAction.FORFEIT, LEAGUE_MEMBER, LEAGUE, SCHEDULED, REFUSED),
                row(FORFEIT, GameAction.FORFEIT, EDITOR, LEAGUE, SCHEDULED, REFUSED),
                row(FORFEIT, GameAction.FORFEIT, LEAGUE_ADMIN, LEAGUE, CANCELLED, REFUSED),
                row(FORFEIT, GameAction.FORFEIT, LEAGUE_ADMIN, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(FORFEIT, GameAction.FORFEIT, OWNER, PICKUP, SCHEDULED, REFUSED));
    }

    private static Stream<Row> theEditors() {
        return Stream.of(ADD_EDITOR, REMOVE_EDITOR, TRANSFER)
                .flatMap(mutation -> Stream.of(
                        row(mutation, GameAction.MANAGE_EDITORS, OWNER, PICKUP, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.MANAGE_EDITORS, OWNER, ARCHIVED_GROUP, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.MANAGE_EDITORS, EDITOR, PICKUP, SCHEDULED, REFUSED),
                        row(mutation, GameAction.MANAGE_EDITORS, STRANGER, PICKUP, SCHEDULED, REFUSED),
                        row(mutation, GameAction.MANAGE_EDITORS, OWNER, LEAGUE, SCHEDULED, REFUSED),
                        row(mutation, GameAction.MANAGE_EDITORS, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                        row(mutation, GameAction.MANAGE_EDITORS, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.MANAGE_EDITORS, GROUP_PLAYER, GROUP, SCHEDULED, REFUSED)));
    }

    private static Stream<Row> invitations() {
        return Stream.of(
                row(INVITE, GameAction.INVITE, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(INVITE, GameAction.INVITE, EDITOR, PICKUP, IN_PROGRESS, ALLOWED),
                row(INVITE, GameAction.INVITE, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                row(INVITE, GameAction.INVITE, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(INVITE, GameAction.INVITE, EDITOR, LEAGUE, SCHEDULED, REFUSED),
                row(INVITE, GameAction.INVITE, GROUP_MEMBER, GROUP, SCHEDULED, REFUSED),
                row(INVITE, GameAction.INVITE, EDITOR, PICKUP, COMPLETE, REFUSED),
                row(INVITE, GameAction.INVITE, EDITOR, PICKUP, CANCELLED, REFUSED),
                row(INVITE, GameAction.INVITE, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(INVITE, GameAction.INVITE, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED));
    }

    private static Stream<Row> joiningATeam() {
        return Stream.of(
                row(JOIN_TEAM, JOINING, STRANGER, PICKUP, SCHEDULED, ALLOWED),
                row(JOIN_TEAM, JOINING, STRANGER, TOMORROW, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, INVITED, TOMORROW, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, MEMBER_AND_GUEST, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, INVITED, PROTECTED, SCHEDULED, ALLOWED),
                row(JOIN_TEAM, JOINING, EDITOR, PICKUP, CONFIRMED, ALLOWED),
                row(JOIN_TEAM, JOINING, EDITOR_BLOCKED_BY_AN_EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(JOIN_TEAM, JOINING, STRANGER, PROTECTED, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, FULL_TEAM, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, PICKUP, CANCELLED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, LEAGUE, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, LEAGUE_MEMBER, LEAGUE, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(JOIN_TEAM, JOINING, LEAGUE_ADMIN, LEAGUE, FORFEITED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, PICKUP, CONFIRMED, REFUSED),
                row(JOIN_TEAM, JOINING, LEAGUE_ADMIN, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, BLOCKED_THE_OWNER, PICKUP, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, BLOCKED_BY_AN_EDITOR, PICKUP, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(JOIN_TEAM, JOINING, GROUP_ADMIN, ARCHIVED_GROUP, SCHEDULED, REFUSED));
    }

    private static Stream<Row> joiningSingles() {
        return Stream.of(
                row(JOIN_SINGLES, JOINING, STRANGER, SINGLES, SCHEDULED, ALLOWED),
                row(JOIN_SINGLES, JOINING, STRANGER, TOMORROW_SINGLES, SCHEDULED, REFUSED),
                row(JOIN_SINGLES, JOINING, STRANGER, HALF_FULL_SINGLES, SCHEDULED, ALLOWED),
                row(JOIN_SINGLES, JOINING, STRANGER, FULL_SINGLES, SCHEDULED, REFUSED),
                row(JOIN_SINGLES, JOINING, STRANGER, PROTECTED_SINGLES, SCHEDULED, REFUSED),
                row(JOIN_SINGLES, JOINING, BLOCKED_THE_OWNER, SINGLES, SCHEDULED, REFUSED),
                row(JOIN_SINGLES, JOINING, STRANGER, SINGLES, CANCELLED, REFUSED),
                row(JOIN_SINGLES, JOINING, INVITED, PROTECTED_SINGLES, SCHEDULED, ALLOWED),
                row(JOIN_SINGLES, JOINING, BLOCKED_BY_AN_EDITOR, SINGLES, SCHEDULED, REFUSED));
    }

    private static Stream<Row> joiningAfterTheGame() {
        return Stream.of(
                row(JOIN_TEAM, JOINING, STRANGER, PICKUP, COMPLETE, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, PICKUP, IN_PROGRESS, ALLOWED),
                row(JOIN_TEAM, JOINING, STRANGER, TWO_DAYS_AGO, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, TWO_DAYS_AGO, IN_PROGRESS, ALLOWED),
                row(JOIN_TEAM, JOINING, STRANGER, STARTED_YESTERDAY, IN_PROGRESS, REFUSED),
                row(JOIN_TEAM, JOINING, STRANGER, PUBLIC_GROUP, COMPLETE, REFUSED),
                row(JOIN_TEAM, JOINING, GROUP_MEMBER, PUBLIC_GROUP, COMPLETE, ALLOWED),
                row(JOIN_TEAM, JOINING, INVITED, PICKUP, COMPLETE, REFUSED),
                row(JOIN_TEAM, JOINING, INVITED, PICKUP, IN_PROGRESS, ALLOWED),
                row(JOIN_TEAM, JOINING, INVITED, PROTECTED, COMPLETE, REFUSED),
                row(JOIN_TEAM, JOINING, INVITED, PROTECTED, IN_PROGRESS, ALLOWED),
                row(JOIN_TEAM, JOINING, INVITED, TWO_DAYS_AGO, SCHEDULED, REFUSED),
                row(JOIN_TEAM, JOINING, EDITOR, PICKUP, COMPLETE, ALLOWED),
                row(JOIN_SINGLES, JOINING, STRANGER, SINGLES, COMPLETE, REFUSED),
                row(JOIN_SINGLES, JOINING, STRANGER, TWO_DAYS_AGO_SINGLES, SCHEDULED, REFUSED),
                row(JOIN_SINGLES, JOINING, INVITED, SINGLES, COMPLETE, REFUSED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, EDITOR, PICKUP, COMPLETE, ALLOWED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, EDITOR, TWO_DAYS_AGO, SCHEDULED, ALLOWED),
                row(ADD_TO_SINGLES, GameAction.ADD_PARTICIPANTS, OWNER, SINGLES, COMPLETE, ALLOWED));
    }

    private static Stream<Row> addingOthers() {
        return Stream.of(
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, EDITOR, PICKUP, CANCELLED, REFUSED),
                row(ADD_TEAM, GameAction.ADD_TEAM, OWNER, ONE_TEAM, SCHEDULED, ALLOWED),
                row(ADD_TEAM, GameAction.ADD_TEAM, EDITOR, ONE_TEAM, SCHEDULED, ALLOWED),
                row(ADD_TEAM, GameAction.ADD_TEAM, PLAYER, ONE_TEAM, SCHEDULED, REFUSED),
                row(ADD_TO_TEAM, GameAction.ADD_PARTICIPANTS, GROUP_PLAYER, GROUP, SCHEDULED, REFUSED),
                row(REMOVE_TEAM, GameAction.ADD_PARTICIPANTS, GROUP_PLAYER, GROUP, SCHEDULED, REFUSED),
                row(ADD_TEAM, GameAction.ADD_TEAM, OWNER, ONE_TEAM, CANCELLED, REFUSED),
                row(ADD_TEAM, GameAction.ADD_TEAM, OWNER, PICKUP, SCHEDULED, REFUSED),
                row(ADD_TEAM, GameAction.ADD_TEAM, OWNER, SINGLES, SCHEDULED, REFUSED),
                row(ADD_TEAM, GameAction.ADD_TEAM, OWNER, ARCHIVED_ONE_TEAM, SCHEDULED, REFUSED),
                row(REMOVE_TEAM, GameAction.ADD_PARTICIPANTS, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(REMOVE_TEAM, GameAction.ADD_PARTICIPANTS, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(REMOVE_TEAM, GameAction.ADD_PARTICIPANTS, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(REMOVE_TEAM, GameAction.ADD_PARTICIPANTS, OWNER, LEAGUE, FORFEITED, REFUSED));
    }

    private static Stream<Row> addingGuestsAndTakingOthersOff() {
        return Stream.of(ADD_GUEST, TAKE_ANOTHER_OFF)
                .flatMap(mutation -> Stream.of(
                        row(mutation, GameAction.ADD_PARTICIPANTS, OWNER, PICKUP, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, EDITOR, PICKUP, CONFIRMED, ALLOWED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, PLAYER, PICKUP, SCHEDULED, REFUSED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, STRANGER, PICKUP, SCHEDULED, REFUSED),
                        row(mutation, GameAction.ADD_PARTICIPANTS, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED)));
    }

    private static Stream<Row> bringingAGuest() {
        return Stream.of(
                row(BRING_GUEST, GameAction.BRING_GUEST, PLAYER, PICKUP, SCHEDULED, ALLOWED),
                row(BRING_GUEST, GameAction.BRING_GUEST, STRANGER, PICKUP, SCHEDULED, REFUSED),
                row(BRING_GUEST, GameAction.BRING_GUEST, INVITED, PROTECTED, SCHEDULED, REFUSED),
                row(BRING_GUEST, GameAction.BRING_GUEST, PLAYER, PICKUP, IN_PROGRESS, REFUSED),
                row(BRING_GUEST, GameAction.BRING_GUEST, PLAYER, LEAGUE, SCHEDULED, REFUSED),
                row(BRING_GUEST_TO_SINGLES, GameAction.BRING_GUEST, PLAYER, SINGLES, SCHEDULED, ALLOWED),
                row(BRING_GUEST_TO_SINGLES, GameAction.BRING_GUEST, PLAYER, SINGLES, IN_PROGRESS, REFUSED),
                row(BRING_GUEST_TO_SINGLES, GameAction.BRING_GUEST, PLAYER, ARCHIVED_SINGLES, SCHEDULED, REFUSED));
    }

    private static Stream<Row> movingOneself() {
        return Stream.of(
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PICKUP, SCHEDULED, ALLOWED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, TOMORROW, SCHEDULED, REFUSED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PICKUP, COMPLETE, ALLOWED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PICKUP, CONFIRMED, REFUSED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PICKUP, CANCELLED, REFUSED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, FULL_TEAM, SCHEDULED, REFUSED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PROTECTED, SCHEDULED, ALLOWED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, LEAGUE, SCHEDULED, REFUSED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, PUBLIC_GROUP, SCHEDULED, ALLOWED),
                row(MOVE_ONESELF, JOINING, ON_THE_OTHER_TEAM, ARCHIVED_GROUP, SCHEDULED, REFUSED));
    }

    private static Stream<Row> movingOthers() {
        return Stream.of(
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, EDITOR, PICKUP, CONFIRMED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, EDITOR, FULL_TEAM, SCHEDULED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, LEAGUE_ADMIN, LEAGUE, SCHEDULED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, GROUP_ADMIN, GROUP, SCHEDULED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, GROUP_PLAYER, GROUP, SCHEDULED, ALLOWED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, GROUP_PLAYER, GROUP, CONFIRMED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, PLAYER, GROUP, SCHEDULED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, GROUP_MEMBER, GROUP, SCHEDULED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, GROUP_PLAYER, ARCHIVED_GROUP, SCHEDULED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, STRANGER, PICKUP, SCHEDULED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, OWNER, PICKUP, CANCELLED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(MOVE_ANOTHER, GameAction.MANAGE_SIDES, OWNER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED));
    }

    private static Stream<Row> leaving() {
        return Stream.of(
                row(LEAVE, LEAVING, PLAYER, PICKUP, SCHEDULED, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, PICKUP, CANCELLED, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, PICKUP, IN_PROGRESS, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, PICKUP, COMPLETE, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, GROUP, COMPLETE, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE_TOMORROW, IN_PROGRESS, REFUSED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE, SCHEDULED, REFUSED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE, IN_PROGRESS, REFUSED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE, COMPLETE, REFUSED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE, FORFEITED, REFUSED),
                row(LEAVE, LEAVING, PLAYER, LEAGUE, CANCELLED, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, PICKUP, CONFIRMED, REFUSED),
                row(LEAVE, LEAVING, PLAYER, ARCHIVED_LEAGUE, SCHEDULED, REFUSED),
                row(LEAVE, LEAVING, PLAYER, SINGLES, SCHEDULED, ALLOWED),
                row(LEAVE, LEAVING, PLAYER, SINGLES, CONFIRMED, REFUSED),
                row(LEAVE, LEAVING, PLAYER, ARCHIVED_SINGLES, SCHEDULED, REFUSED));
    }

    private static Stream<Row> answering() {
        Stream<Row> onlyTheGame = Stream.of(
                row(SAY_IN, GameAction.ANSWER, STRANGER, PROTECTED, SCHEDULED, REFUSED),
                row(SAY_IN, GameAction.ANSWER, STRANGER, FULL_TEAM, SCHEDULED, ALLOWED),
                row(SAY_IN, GameAction.ANSWER, LEAGUE_ADMIN, LEAGUE, SCHEDULED, REFUSED),
                row(SAY_IN, GameAction.ANSWER, STRANGER, SINGLES, SCHEDULED, ALLOWED),
                row(SAY_IN_ON_THE_TEAM, GameAction.ANSWER, STRANGER, FULL_TEAM, SCHEDULED, REFUSED),
                row(SAY_IN_ON_THE_TEAM, GameAction.ANSWER, ON_THE_OTHER_TEAM, PICKUP, SCHEDULED, ALLOWED));
        return Stream.concat(
                onlyTheGame,
                Stream.of(SAY_IN, SAY_IN_ON_THE_TEAM)
                        .flatMap(mutation -> Stream.of(
                                row(mutation, GameAction.ANSWER, STRANGER, PICKUP, SCHEDULED, ALLOWED),
                                row(mutation, GameAction.ANSWER, INVITED, PROTECTED, SCHEDULED, ALLOWED),
                                row(mutation, GameAction.ANSWER, GROUP_MEMBER, GROUP, SCHEDULED, ALLOWED),
                                row(mutation, GameAction.ANSWER, OWNER, PICKUP, SCHEDULED, ALLOWED),
                                row(mutation, GameAction.ANSWER, LEAGUE_MEMBER, LEAGUE, SCHEDULED, REFUSED),
                                row(mutation, GameAction.ANSWER, STRANGER, PICKUP, IN_PROGRESS, REFUSED),
                                row(mutation, GameAction.ANSWER, STRANGER, PICKUP, CANCELLED, REFUSED),
                                row(mutation, GameAction.ANSWER, BLOCKED_THE_OWNER, PICKUP, SCHEDULED, REFUSED),
                                row(mutation, GameAction.ANSWER, BLOCKED_BY_AN_EDITOR, PICKUP, SCHEDULED, REFUSED),
                                row(mutation, GameAction.ANSWER, GROUP_MEMBER, ARCHIVED_GROUP, SCHEDULED, REFUSED))));
    }

    private static Stream<Row> enteringStats() {
        return Stream.of(
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, PICKUP, IN_PROGRESS, ALLOWED),
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, SELF_REPORT, IN_PROGRESS, ALLOWED),
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, LEAGUE, IN_PROGRESS, ALLOWED),
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, MANAGER_ONLY, IN_PROGRESS, REFUSED),
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, PICKUP, SCHEDULED, REFUSED),
                row(SAVE_OWN_STATS, ENTERING_OWN_STATS, PLAYER, ARCHIVED_LEAGUE, IN_PROGRESS, REFUSED),
                row(SAVE_OWN_DEFENSIVE_STATS, ENTERING_OWN_STATS, PLAYER, FOOTBALL, IN_PROGRESS, ALLOWED),
                row(SAVE_OWN_DEFENSIVE_STATS, ENTERING_OWN_STATS, PLAYER, FOOTBALL, CONFIRMED, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, OWNER, PICKUP, IN_PROGRESS, ALLOWED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, LEAGUE_ADMIN, LEAGUE, IN_PROGRESS, ALLOWED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, GROUP_ADMIN, GROUP, IN_PROGRESS, ALLOWED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, EDITOR, PICKUP, CANCELLED, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, LEAGUE_ADMIN, LEAGUE, FORFEITED, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, PLAYER, PICKUP, IN_PROGRESS, ALLOWED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, PLAYER, SELF_REPORT, IN_PROGRESS, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, PLAYER, LEAGUE, IN_PROGRESS, REFUSED),
                row(SAVE_OWN_AND_ANOTHERS_STATS, GameAction.ENTER_STATS, PLAYER, PICKUP, IN_PROGRESS, ALLOWED),
                row(SAVE_OWN_AND_ANOTHERS_STATS, GameAction.ENTER_STATS, PLAYER, SELF_REPORT, IN_PROGRESS, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, STRANGER, PICKUP, IN_PROGRESS, REFUSED),
                row(SAVE_ANOTHERS_STATS, GameAction.ENTER_STATS, OWNER, ARCHIVED_LEAGUE, IN_PROGRESS, REFUSED));
    }

    private static Stream<Row> theScore() {
        return Stream.of(
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, PICKUP, IN_PROGRESS, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, EDITOR, PICKUP, COMPLETE, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, PICKUP, SCHEDULED, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, PICKUP, CONFIRMED, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, EDITOR, PICKUP, CONFIRMED, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, PICKUP, CONFIRMED, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, GROUP, CONFIRMED, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, GROUP_ADMIN, GROUP, CONFIRMED, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, GROUP, CONFIRMED, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, LEAGUE_ADMIN, LEAGUE, IN_PROGRESS, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, GROUP_ADMIN, GROUP, IN_PROGRESS, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, GROUP, COMPLETE, ALLOWED),
                row(SAVE_SETS, GameAction.ENTER_RESULT, OWNER, LOGGED, COMPLETE, ALLOWED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, TOMORROW, SCHEDULED, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, PICKUP, IN_PROGRESS, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, PLAYER, LEAGUE, IN_PROGRESS, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, GROUP_MEMBER, GROUP, COMPLETE, REFUSED),
                row(SAVE_SETS, GameAction.ENTER_RESULT, PLAYER, SINGLES, IN_PROGRESS, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, STRANGER, PICKUP, IN_PROGRESS, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, PICKUP, CANCELLED, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, LEAGUE_ADMIN, LEAGUE, COMPLETE, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, LEAGUE, FORFEITED, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, OWNER, ARCHIVED_LEAGUE, IN_PROGRESS, REFUSED),
                row(SAVE_POINTS, GameAction.ENTER_RESULT, GROUP_ADMIN, ARCHIVED_GROUP, IN_PROGRESS, REFUSED));
    }

    private static Stream<Row> theWinnerWithoutAScore() {
        return Stream.of(
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, EDITOR, PICKUP, SCHEDULED, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, PICKUP, COMPLETE, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, PLAYER, GROUP, COMPLETE, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, PICKUP, CONFIRMED, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, PLAYER, PICKUP, CONFIRMED, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, GROUP, CONFIRMED, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, GROUP_ADMIN, GROUP, CONFIRMED, ALLOWED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, PLAYER, GROUP, CONFIRMED, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, PLAYER, PICKUP, COMPLETE, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, TOMORROW, SCHEDULED, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, PICKUP, CANCELLED, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, LEAGUE_ADMIN, LEAGUE, COMPLETE, REFUSED),
                row(STATE_THE_WINNER, GameAction.RECORD_WITHOUT_SCORE, OWNER, ARCHIVED_GROUP, COMPLETE, REFUSED));
    }

    private static Stream<Row> addingMedia() {
        return Stream.of(ADD_LINK, REQUEST_UPLOAD, CONFIRM_UPLOAD)
                .flatMap(mutation -> Stream.of(
                        row(mutation, GameAction.ADD_MEDIA, PLAYER, PICKUP, IN_PROGRESS, ALLOWED),
                        row(mutation, GameAction.ADD_MEDIA, PLAYER, ARCHIVED_LEAGUE, CONFIRMED, ALLOWED),
                        row(mutation, GameAction.ADD_MEDIA, LEAGUE_ADMIN, LEAGUE, IN_PROGRESS, ALLOWED),
                        row(mutation, GameAction.ADD_MEDIA, GROUP_ADMIN, GROUP, IN_PROGRESS, ALLOWED),
                        row(mutation, GameAction.ADD_MEDIA, EDITOR, LEAGUE, IN_PROGRESS, REFUSED),
                        row(mutation, GameAction.ADD_MEDIA, STRANGER, PICKUP, IN_PROGRESS, REFUSED),
                        row(mutation, GameAction.ADD_MEDIA, OWNER, PICKUP, SCHEDULED, REFUSED)));
    }

    private static Stream<Row> deletingAnothersMedia() {
        return Stream.of(
                row(DELETE_ANOTHERS_MEDIA, GameAction.MODERATE_MEDIA, OWNER, PICKUP, IN_PROGRESS, ALLOWED),
                row(DELETE_ANOTHERS_MEDIA, GameAction.MODERATE_MEDIA, PLAYER, PICKUP, IN_PROGRESS, REFUSED),
                row(DELETE_ANOTHERS_MEDIA, GameAction.MODERATE_MEDIA, EDITOR, LEAGUE, IN_PROGRESS, REFUSED),
                row(DELETE_ANOTHERS_MEDIA, GameAction.MODERATE_MEDIA, LEAGUE_ADMIN, LEAGUE, IN_PROGRESS, ALLOWED),
                row(DELETE_ANOTHERS_MEDIA, GameAction.MODERATE_MEDIA, GROUP_ADMIN, GROUP, IN_PROGRESS, ALLOWED));
    }

    private static Row row(
            String mutation, GameAction action, Person person, Place place, Stage stage, Answer expected) {
        return row(mutation, Set.of(action), person, place, stage, expected);
    }

    private static Row row(
            String mutation, Set<GameAction> anyOf, Person person, Place place, Stage stage, Answer expected) {
        return new Row(mutation, anyOf, person, place, stage, expected);
    }

    private static boolean offered(Account person, String gameId, Long teamId, Set<GameAction> actions) {
        String ofGame = actions.stream()
                .map(action -> "%1$s: can(action: %1$s)".formatted(action))
                .collect(Collectors.joining(" "));
        Map<String, Object> game =
                field(body(person, "query { game(id: %s) { %s } }".formatted(gameId, ofGame)), "game");
        return game.containsValue(true)
                || teamId != null
                        && actions.contains(GameAction.JOIN)
                        && offeredOnTeam(person, gameId, teamId, GameSideAction.JOIN);
    }

    private static boolean offeredOnTeam(Account person, String gameId, Long teamId, GameSideAction action) {
        Map<String, Object> game = field(body(person, """
                        query { game(id: %s) { sides { id can(action: %s) } } }
                        """.formatted(gameId, action)), "game");
        return listOf(game.get("sides")).stream()
                .filter(team -> teamId.toString().equals(team.get("id")))
                .anyMatch(team -> (boolean) team.get("can"));
    }

    private List<Map<String, Object>> stored(String gameId) {
        Stream<Map<String, Object>> ofTheGame = Stream.of(
                        "SELECT * FROM game WHERE id = ?",
                        "SELECT to_jsonb(result)::text AS result FROM game_result result WHERE id = ?",
                        "SELECT * FROM game_member WHERE game_id = ? ORDER BY id",
                        "SELECT * FROM stats_save_request WHERE game_id = ? ORDER BY id",
                        "SELECT * FROM game_media WHERE game_id = ? ORDER BY id",
                        "SELECT * FROM resource_metadata WHERE purpose = 'GAME_MEDIA' AND owner_entity_id = ? ORDER BY id")
                .flatMap(query -> jdbcTemplate.queryForList(query, Long.parseLong(gameId)).stream());
        Stream<Map<String, Object>> stats = Stream.of("basketball_stats", "football_defensive_stats")
                .flatMap(table -> rosters.statsIn(table, gameId).stream());
        return Stream.of(ofTheGame, stats, rosters.savedSidesAthletesAndScores().stream())
                .flatMap(Function.identity())
                .toList();
    }

    private Scene scene(Row row) {
        Place place = row.place();
        Account owner = account("match-owner");
        Map<Person, Account> people = new EnumMap<>(Person.class);
        people.put(OWNER, owner);
        return switch (place) {
            case PICKUP -> finished(teamGame(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC"), row, people);
            case ONE_TEAM -> {
                String gameId = game(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC");
                addTeam(owner, gameId, "Home");
                yield finished(gameId, row, people);
            }
            case SELF_REPORT, MANAGER_ONLY -> {
                String gameId = teamGame(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC");
                change(owner, "updateGame(input: { id: %s, statEntryMode: %s })".formatted(gameId, place));
                yield finished(gameId, row, people);
            }
            case FOOTBALL -> finished(teamGame(owner, "football", "FLAG_FOOTBALL", "PUBLIC"), row, people);
            case PROTECTED -> finished(teamGame(owner, "basketball", "FIVE_ON_FIVE", "PROTECTED"), row, people);
            case FULL_TEAM -> {
                String gameId = teamGame(owner, "tennis", "DOUBLES", "PUBLIC");
                change(owner, addTo(teamOf(gameId), account("match-first-teammate")));
                change(owner, addTo(teamOf(gameId), account("match-second-teammate")));
                yield finished(gameId, row, people);
            }
            case MEMBER_AND_GUEST -> {
                String gameId = teamGame(owner, "tennis", "DOUBLES", "PUBLIC");
                change(owner, addTo(teamOf(gameId), account("match-teammate")));
                change(owner, rosters.addGuestToTeam(teamOf(gameId), "Dave"));
                yield finished(gameId, row, people);
            }
            case SINGLES -> finished(game(owner, "tennis", "SINGLES", "PUBLIC"), row, people);
            case HALF_FULL_SINGLES, FULL_SINGLES -> {
                String gameId = game(owner, "tennis", "SINGLES", "PUBLIC");
                int players = place == FULL_SINGLES ? 2 : 1;
                for (int player = 0; player < players; player++) {
                    change(
                            owner,
                            addToSingles(
                                    gameId,
                                    account("match-singles-player-" + player).id()));
                }
                yield finished(gameId, row, people);
            }
            case PROTECTED_SINGLES -> finished(game(owner, "tennis", "SINGLES", "PROTECTED"), row, people);
            case TOMORROW, TOMORROW_SINGLES -> {
                String gameId = place == TOMORROW
                        ? teamGame(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC")
                        : game(owner, "tennis", "SINGLES", "PUBLIC");
                moveStart(gameId, Instant.now().plus(1, ChronoUnit.DAYS));
                yield finished(gameId, row, people);
            }
            case TWO_DAYS_AGO, TWO_DAYS_AGO_SINGLES -> {
                String gameId = place == TWO_DAYS_AGO
                        ? teamGame(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC")
                        : game(owner, "tennis", "SINGLES", "PUBLIC");
                moveStart(gameId, Instant.now().minus(2, ChronoUnit.DAYS));
                yield finished(gameId, row, people);
            }
            case STARTED_YESTERDAY -> {
                String gameId = teamGame(owner, "basketball", "FIVE_ON_FIVE", "PUBLIC");
                moveStart(gameId, Instant.now().minus(2, ChronoUnit.DAYS));
                change(
                        owner,
                        "startGame(input: { id: %s, startedAt: \"%s\" })"
                                .formatted(gameId, Instant.now().minus(25, ChronoUnit.HOURS)));
                yield finished(gameId, row, people);
            }
            case LOGGED -> finished(logTennisSingles(owner, me(), guest("Dave"), false), row, people);
            case LEAGUE,
                    LEAGUE_TOMORROW,
                    LEAGUE_WITH_A_SENT_SCORE,
                    ARCHIVED_LEAGUE,
                    ARCHIVED_LEAGUE_WITH_A_SENT_SCORE -> {
                LeagueTestFixtures leagues = new LeagueTestFixtures(owner.tester());
                String leagueId = leagues.createLeague(leagues.createOrganization("Match Org"), "Match", "PUBLIC");
                Account admin = account("match-league-admin");
                leagues.addMember(leagueId, admin.tester(), admin.id());
                leagues.changeRole(leagueId, admin.id(), "ADMIN");
                people.put(LEAGUE_ADMIN, admin);
                Account member = account("match-league-member");
                leagues.addMember(leagueId, member.tester(), member.id());
                people.put(LEAGUE_MEMBER, member);
                String seasonId = leagues.createSeason(leagueId);
                String homeId = leagues.createTeam(seasonId, "Home");
                String awayId = leagues.createTeam(seasonId, "Away");
                String gameId = leagues.scheduleGame(
                        seasonId,
                        homeId,
                        awayId,
                        "PUBLIC",
                        place == LEAGUE_TOMORROW ? lessThanADayAgo().plus(2, ChronoUnit.DAYS) : lessThanADayAgo());
                if (place == LEAGUE_WITH_A_SENT_SCORE || place == ARCHIVED_LEAGUE_WITH_A_SENT_SCORE) {
                    Account sender = account("match-sender");
                    Account opponent = account("match-opponent");
                    leagues.addMember(leagueId, sender.tester(), sender.id());
                    leagues.addMember(leagueId, opponent.tester(), opponent.id());
                    leagues.addPlayerToTeam(homeId, leagues.memberId(leagueId, sender.id()));
                    leagues.addPlayerToTeam(awayId, leagues.memberId(leagueId, opponent.id()));
                    people.put(PLAYER, sender);
                    people.put(ON_THE_OTHER_TEAM, opponent);
                    change(sender, report(gameId, 21, 15));
                }
                Scene scene = finished(gameId, row, people);
                if (place == ARCHIVED_LEAGUE || place == ARCHIVED_LEAGUE_WITH_A_SENT_SCORE) {
                    change(owner, "archiveLeague(leagueId: %s)".formatted(leagueId));
                }
                yield scene;
            }
            case GROUP,
                    PUBLIC_GROUP,
                    PLANNED_IN_A_GROUP,
                    ARCHIVED_GROUP,
                    ARCHIVED_PLANNED_IN_A_GROUP,
                    ARCHIVED_ONE_TEAM,
                    ARCHIVED_SINGLES -> {
                Account groupOwner = account("match-group-owner");
                GroupTestFixtures groups = new GroupTestFixtures(groupOwner.tester());
                String groupId = groups.createGroup("Match");
                Account admin = account("match-group-admin");
                groups.addMember(groupId, owner.tester(), owner.id());
                groups.addMember(groupId, admin.tester(), admin.id());
                groups.changeRole(groupId, admin.id(), "ADMIN");
                people.put(GROUP_ADMIN, admin);
                Account member = account("match-group-member");
                groups.addMember(groupId, member.tester(), member.id());
                people.put(GROUP_MEMBER, member);
                Account player = account("match-group-player");
                groups.addMember(groupId, player.tester(), player.id());
                people.put(GROUP_PLAYER, player);
                String gameId =
                        switch (place) {
                            case PLANNED_IN_A_GROUP, ARCHIVED_PLANNED_IN_A_GROUP ->
                                createdGame(
                                        owner,
                                        createGame(BASKETBALL, "PRIVATE", Duration.ofDays(1), null)
                                                .replace("places: null", "groupId: " + groupId));
                            case ARCHIVED_SINGLES ->
                                groups.firstGameOwnedBy(owner.id(), groups.createSinglesSeries(groupId));
                            default -> groups.firstGameOwnedBy(owner.id(), groups.createGameSeries(groupId));
                        };
                if (place == ARCHIVED_ONE_TEAM) {
                    addTeam(owner, gameId, "Home");
                } else if (place != ARCHIVED_SINGLES) {
                    addTeams(owner, gameId);
                }
                moveStart(gameId, lessThanADayAgo());
                if (place == PUBLIC_GROUP) {
                    change(groupOwner, "updateGame(input: { id: %s, visibility: PUBLIC })".formatted(gameId));
                }
                Scene scene = finished(gameId, row, people);
                if (place != GROUP && place != PUBLIC_GROUP && place != PLANNED_IN_A_GROUP) {
                    change(groupOwner, "archiveGroup(groupId: %s)".formatted(groupId));
                }
                yield scene;
            }
        };
    }

    private Scene finished(String gameId, Row row, Map<Person, Account> people) {
        Account owner = people.get(OWNER);
        Account editor = account("match-editor");
        Account otherEditor = account("match-other-editor");
        for (Account each : List.of(editor, otherEditor)) {
            if (people.containsKey(LEAGUE_ADMIN)) {
                GameRolesByHand.makeEditor(jdbcTemplate, gameId, each.id());
            } else {
                change(owner, ADD_EDITOR.formatted(gameId, each.id()));
            }
        }
        people.put(EDITOR, editor);
        if (!people.containsKey(row.person())) {
            people.put(row.person(), arrived(row.person(), gameId, people));
        }
        if (row.person() == GROUP_PLAYER) {
            change(owner, addTo(teamOf(gameId), people.get(GROUP_PLAYER)));
        }
        switch (row.mutation()) {
            case SAVE_ANOTHERS_STATS, SAVE_OWN_AND_ANOTHERS_STATS, TAKE_ANOTHER_OFF, MOVE_ANOTHER ->
                change(owner, addTo(otherTeamOf(gameId), otherEditor));
            case SAVE_SETS -> {
                if (row.place() == SINGLES) {
                    change(owner, addToSingles(gameId, otherEditor.id()));
                }
            }
            case CONFIRM_UPLOAD ->
                uploads.seedPendingUpload(
                        "GAME_MEDIA",
                        Long.parseLong(gameId),
                        people.get(row.person()).id(),
                        FileFormat.PNG);
            case DELETE_ANOTHERS_MEDIA -> storeLinkOf(otherEditor, gameId);
            default -> {}
        }
        if (row.stage() == CONFIRMED && people.containsKey(LEAGUE_ADMIN)) {
            change(owner, report(gameId, 1, 0));
        }
        bringTo(row.stage(), owner, gameId);
        boolean needsAGameAhead = row.field().equals("answerGame")
                || row.anyOf().contains(GameAction.BRING_GUEST)
                || row.anyOf().contains(GameAction.RESUME);
        if (needsAGameAhead && row.stage() != IN_PROGRESS) {
            moveStart(gameId, Instant.now().plus(2, ChronoUnit.DAYS));
        }
        return new Scene(gameId, people, otherEditor, account("match-newcomer"));
    }

    private Account arrived(Person person, String gameId, Map<Person, Account> people) {
        Account owner = people.get(OWNER);
        Account arrived = account("match-person");
        switch (person) {
            case STRANGER -> {}
            case PLAYER -> {
                if (teamOf(gameId) == null) {
                    change(owner, addToSingles(gameId, arrived.id()));
                } else {
                    change(owner, addTo(teamOf(gameId), arrived));
                }
            }
            case ON_THE_OTHER_TEAM -> change(owner, addTo(otherTeamOf(gameId), arrived));
            case INVITED -> change(owner, INVITE.formatted(gameId, arrived.id()));
            case BLOCKED_THE_OWNER -> block(arrived, owner);
            case BLOCKED_BY_AN_EDITOR -> block(people.get(EDITOR), arrived);
            case EDITOR_BLOCKED_BY_AN_EDITOR -> {
                change(owner, ADD_EDITOR.formatted(gameId, arrived.id()));
                block(people.get(EDITOR), arrived);
            }
            case OWNER, EDITOR, LEAGUE_ADMIN, LEAGUE_MEMBER, GROUP_ADMIN, GROUP_MEMBER, GROUP_PLAYER ->
                throw new IllegalStateException(person + " belongs to the place");
        }
        return arrived;
    }

    private String report(String gameId, int home, int away) {
        return LeagueTestFixtures.report(gameId, teamOf(gameId), home, otherTeamOf(gameId), away);
    }

    private void bringTo(Stage stage, Account owner, String gameId) {
        if (stage == stageOf(gameId)) {
            return;
        }
        List<String> steps =
                switch (stage) {
                    case SCHEDULED -> List.of();
                    case IN_PROGRESS -> List.of(START);
                    case COMPLETE -> List.of(START, END);
                    case CONFIRMED -> List.of(START, END, FINALIZE);
                    case CANCELLED -> List.of("cancelGame(input: { gameId: %1$s })");
                    case FORFEITED ->
                        List.of("forfeitGame(input: { gameId: %1$s, winnerSideId: " + teamOf(gameId) + " })");
                };
        steps.forEach(step -> change(owner, step.formatted(gameId)));
        assertThat(stageOf(gameId)).isEqualTo(stage);
    }

    private static String game(Account owner, String sport, String format, String visibility) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { sport: { %s: { format: %s } }, requestId: \"%s\", localStart: \"%s\", timeZone: \"UTC\", visibility: %s })"
                        .formatted(
                                sport,
                                format,
                                UUID.randomUUID(),
                                LocalDateTime.ofInstant(lessThanADayAgo(), ZoneOffset.UTC),
                                visibility),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private static String teamGame(Account owner, String sport, String format, String visibility) {
        String gameId = game(owner, sport, format, visibility);
        addTeams(owner, gameId);
        return gameId;
    }

    private static void addTeams(Account owner, String gameId) {
        addTeam(owner, gameId, "Home");
        addTeam(owner, gameId, "Away");
    }

    private static void addTeam(Account owner, String gameId, String name) {
        change(owner, addSide(gameId, name));
    }

    private String addTo(Long teamId, Account player) {
        return rosters.addToTeam(teamId, player.id());
    }

    private Long placeOf(Account person, String gameId) {
        Long side = rosters.sideOrNull(person.id(), Long.valueOf(gameId));
        return side == null ? null : rosters.placeOn(side, person.id());
    }

    private Stage stageOf(String gameId) {
        return Stage.valueOf(jdbcTemplate.queryForObject("""
                SELECT CASE WHEN r.stated = 'FORFEIT' THEN 'FORFEITED'
                            WHEN r.confirmed_at IS NOT NULL THEN 'CONFIRMED'
                            ELSE g.game_status END
                FROM game g LEFT JOIN game_result r ON r.id = g.id
                WHERE g.id = ?
                """, String.class, Long.parseLong(gameId)));
    }

    private Long teamOf(String gameId) {
        return firstOrNull(rosters.sidesOf(Long.valueOf(gameId)));
    }

    private Long otherTeamOf(String gameId) {
        return rosters.sidesOf(Long.valueOf(gameId)).getLast();
    }

    private static Long firstOrNull(List<Long> ids) {
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private void storeLinkOf(Account adder, String gameId) {
        jdbcTemplate.update("""
                INSERT INTO game_media (game_id, user_id, created_by, media_type, media_source, url)
                VALUES (?, ?, ?, 'LINK', 'CUSTOM_URL', ?)
                """, Long.parseLong(gameId), adder.id(), adder.id(), LINK);
    }

    private Long uploadFor(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT min(id) FROM resource_metadata WHERE purpose = 'GAME_MEDIA' AND owner_entity_id = ?",
                Long.class,
                Long.parseLong(gameId));
    }

    private Long mediaOf(String gameId) {
        return jdbcTemplate.queryForObject(
                "SELECT min(id) FROM game_media WHERE game_id = ?", Long.class, Long.parseLong(gameId));
    }

    private static void change(Account caller, String call) {
        assertThat(mutationTypename(caller, call)).endsWith("Response");
    }

    private void moveStart(String gameId, Instant start) {
        jdbcTemplate.update(
                "UPDATE game SET start_date = ? WHERE id = ?", Timestamp.from(start), Long.parseLong(gameId));
    }

    private static Instant lessThanADayAgo() {
        return Instant.now().minus(23, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    }
}
