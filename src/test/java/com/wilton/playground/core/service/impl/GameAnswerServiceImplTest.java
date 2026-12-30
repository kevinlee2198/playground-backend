package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameAuthRow;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.repository.SideIdRow;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.dto.GivenAnswer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameAnswerServiceImplTest {

    private static final long GAME = 1L;
    private static final long LEAGUE_GAME = 2L;
    private static final long SIDE = 30L;
    private static final long OTHER_SIDE = 31L;
    private static final long TEAM = 60L;
    private static final GivenAnswer IN = new GivenAnswer(10L, GAME, null, 100L, GameAnswer.IN);
    private static final GivenAnswer FIRST_IN_LINE = new GivenAnswer(11L, GAME, null, 101L, GameAnswer.WAITING);
    private static final GivenAnswer SECOND_IN_LINE = new GivenAnswer(12L, GAME, null, 102L, GameAnswer.WAITING);
    private static final GivenAnswer CANNOT = new GivenAnswer(13L, GAME, null, 103L, GameAnswer.OUT);
    private static final GivenAnswer SILENT = new GivenAnswer(14L, GAME, null, 104L, null);
    private static final GivenAnswer IN_A_LEAGUE = new GivenAnswer(20L, LEAGUE_GAME, SIDE, 100L, GameAnswer.IN);
    private static final GivenAnswer ON_THE_OTHER_SIDE =
            new GivenAnswer(21L, LEAGUE_GAME, OTHER_SIDE, 105L, GameAnswer.OUT);
    private static final List<GivenAnswer> ALL =
            List.of(IN, FIRST_IN_LINE, SECOND_IN_LINE, CANNOT, SILENT, IN_A_LEAGUE);

    private final PlaygroundPrincipal stranger = TestConstants.principal(900L);
    private final PlaygroundPrincipal organizer = TestConstants.principal(901L);
    private final PlaygroundPrincipal secondInLine = TestConstants.principal(SECOND_IN_LINE.userId());

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameInvitationRepository gameInvitationRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameAccessSql gameAccessSql;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameLeagueTeams gameLeagueTeams;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameGroupMembers gameGroupMembers;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private GameAnswerServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameAnswerServiceImpl(
                gameRepository,
                gameAthleteRepository,
                gameInvitationRepository,
                gameWriteGate,
                gameActions,
                gameAnswers,
                new AnswerReaders(
                        gameAccessSql,
                        gameSideRepository,
                        new GamePermissionPrincipals(
                                _ -> new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of()),
                                gameLeagueTeams),
                        permissionService),
                gameGroupMembers,
                gameEventPublisher);
        List<GameAuthRow> games = List.of(authRow(GAME, null), authRow(LEAGUE_GAME, 5L));
        when(gameRepository.findAuthRowsByIdIn(any())).thenReturn(games);
        when(gameAccessSql.findAnswersReadable(any(), eq(organizer))).thenReturn(Set.of(GAME, LEAGUE_GAME));
        List<GameAthlete> waiting = List.of(
                waiting(SECOND_IN_LINE, Instant.parse("2026-12-01T18:00:01Z")),
                waiting(FIRST_IN_LINE, Instant.parse("2026-12-01T18:00:00Z")));
        when(gameAthleteRepository.findByGame_IdInAndAnswer(anyCollection(), eq(GameAnswer.WAITING)))
                .thenReturn(waiting);
    }

    @Test
    void aStrangerAndAVisitor_knowOnlyWhoIsIn_andNotInALeague() {
        assertThat(service.findKnownAnswers(ALL, stranger)).containsExactly(IN);
        assertThat(service.findKnownAnswers(ALL, null)).containsExactly(IN);
    }

    @Test
    void whoRunsTheGame_knowsEveryAnswer() {
        assertThat(service.findKnownAnswers(ALL, organizer))
                .containsExactlyInAnyOrder(IN, FIRST_IN_LINE, SECOND_IN_LINE, CANNOT, IN_A_LEAGUE);
    }

    @Test
    void somebodyOfALeagueTeam_knowsTheAnswersOfTheirOwnSide() {
        when(gameSideRepository.findIdRowsByGameIdIn(Set.of(LEAGUE_GAME)))
                .thenReturn(List.of(
                        new SideIdRow(LEAGUE_GAME, SIDE, TEAM), new SideIdRow(LEAGUE_GAME, OTHER_SIDE, TEAM + 1)));
        when(permissionService.hasPermission(any(PermissionPrincipal.class), anyList()))
                .thenAnswer(invocation -> invocation.<List<PermissionActionsOnResource>>getArgument(1).stream()
                        .collect(Collectors.toMap(
                                PermissionActionsOnResource::getResource,
                                asked -> Map.of(PlaygroundResourceAction.READ_ANSWERS, isOfTheTeam(asked)))));

        assertThat(service.findKnownAnswers(List.of(IN, CANNOT, IN_A_LEAGUE, ON_THE_OTHER_SIDE), stranger))
                .containsExactlyInAnyOrder(IN, IN_A_LEAGUE);
    }

    private static boolean isOfTheTeam(PermissionActionsOnResource asked) {
        return String.valueOf(TEAM)
                .equals(asked.getResource()
                        .getAttributes()
                        .get("side_league_team_id")
                        .getAttributeValue()
                        .toValue()
                        .getStringValue());
    }

    @Test
    void somebodyWhoWaits_knowsTheirOwnAnswer_andNobodyElsesPlaceInLine() {
        assertThat(service.findKnownAnswers(ALL, secondInLine)).containsExactlyInAnyOrder(IN, SECOND_IN_LINE);
        assertThat(service.waitingPositions(ALL, secondInLine)).isEqualTo(Map.of(SECOND_IN_LINE.athleteId(), 2));
    }

    @Test
    void aPlaceInLine_isKnownToWhoKnowsTheAnswer() {
        assertThat(service.waitingPositions(ALL, organizer))
                .isEqualTo(Map.of(FIRST_IN_LINE.athleteId(), 1, SECOND_IN_LINE.athleteId(), 2));
        assertThat(service.waitingPositions(ALL, stranger)).isEmpty();
        assertThat(service.waitingPositions(ALL, null)).isEmpty();
    }

    private static GameAuthRow authRow(Long id, Long leagueId) {
        GameAuthRow row = mock(GameAuthRow.class);
        when(row.getId()).thenReturn(id);
        when(row.getLeagueId()).thenReturn(leagueId);
        return row;
    }

    private static GameAthlete waiting(GivenAnswer given, Instant since) {
        Game game = mock(Game.class);
        when(game.getId()).thenReturn(given.gameId());
        GameAthlete athlete = mock(GameAthlete.class);
        when(athlete.getId()).thenReturn(given.athleteId());
        when(athlete.getGame()).thenReturn(game);
        when(athlete.getWaitingSince()).thenReturn(since);
        return athlete;
    }
}
