package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameOutcome;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameViewerRole;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GameResultSchemaContributorTest {

    private static final Long USER_ID = 10L;
    private static final Long GAME_ID = 100L;
    private static final Long LEAGUE_ID = 200L;
    private static final Long ORG_ID = 300L;
    private static final Long TEAM_ID = 400L;
    private static final Long TI_ID = 500L;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private GameOutcomeService gameOutcomeService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private LeaguePrincipalAttributes principalAttributes;

    @Mock
    private com.wilton.playground.user.service.PlaygroundUserService playgroundUserService;

    @Mock
    private ConversionService conversionService;

    private GameResultSchemaContributor contributor;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        contributor = new GameResultSchemaContributor(
                gameResultRepository,
                leagueRepository,
                teamInstanceRepository,
                gameOutcomeService,
                permissionContext,
                principalAttributes,
                playgroundUserService,
                conversionService);
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                USER_ID,
                "user10",
                "u10@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static PlaygroundPrincipal anonymousPrincipal() {
        return new PlaygroundPrincipal(
                SecurityConstants.ANONYMOUS_USER_ID,
                "anon",
                "",
                "",
                "",
                "",
                Set.of(),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static GameGraphQLDto game(Long id, GameStatus status, Long leagueId) {
        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(id);
        dto.setGameStatus(status);
        dto.setLeagueId(leagueId);
        dto.setSportType(SportType.BASKETBALL);
        return dto;
    }

    private static League league(Long leagueId, Long orgId) {
        League l = new League();
        l.setId(leagueId);
        l.setOrganizationId(orgId);
        l.setSlug("league-" + leagueId);
        l.setName("League " + leagueId);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }

    private static GameResult confirmedResult(Long gameId) {
        GameResult r = new GameResult();
        r.setId(gameId);
        r.setReportedById(USER_ID);
        r.setReportedAt(Instant.parse("2026-01-01T12:00:00Z"));
        r.setConfirmedById(USER_ID);
        r.setConfirmedAt(Instant.parse("2026-01-01T13:00:00Z"));
        return r;
    }

    private static GameResult unconfirmedResult(Long gameId) {
        GameResult r = new GameResult();
        r.setId(gameId);
        r.setReportedById(USER_ID);
        r.setReportedAt(Instant.parse("2026-01-01T12:00:00Z"));
        return r;
    }

    @Nested
    class Outcome {

        @Test
        void forfeit_returnsFORFEITED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.FORFEITED, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.FORFEITED);
        }

        @Test
        void cancelled_returnsCANCELLED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.CANCELLED, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.CANCELLED);
        }

        @Test
        void noResult_noScores_returnsNOT_REPORTED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(GAME_ID, Optional.empty()));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.NOT_REPORTED);
        }

        @Test
        void noResult_scoresEntered_returnsSCORE_ENTERED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(GAME_ID, Optional.of(TI_ID)));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.SCORE_ENTERED);
        }

        @Test
        void unconfirmedResult_returnsREPORTED_AWAITING_CONFIRM() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(unconfirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.REPORTED_AWAITING_CONFIRM);
        }

        @Test
        void confirmedResult_returnsCONFIRMED_WIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(confirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game));

            assertThat(result).containsEntry(game, GameOutcome.CONFIRMED_WIN);
        }
    }

    @Nested
    class SportAllowsDraws {

        @Test
        void allCurrentSports_returnFalse() {
            List<SportType> sports = List.of(
                    SportType.BASKETBALL,
                    SportType.FOOTBALL,
                    SportType.BASEBALL,
                    SportType.TENNIS,
                    SportType.VOLLEYBALL,
                    SportType.PICKLEBALL,
                    SportType.SOFTBALL,
                    SportType.SWIM);
            for (SportType sport : sports) {
                GameGraphQLDto dto = new GameGraphQLDto();
                dto.setId(GAME_ID);
                dto.setSportType(sport);

                Map<GameGraphQLDto, Boolean> result = contributor.sportAllowsDraws(List.of(dto));

                assertThat(result.get(dto))
                        .as("sportAllowsDraws should be false for %s", sport)
                        .isFalse();
            }
        }
    }

    @Nested
    class ViewerGameRole {

        @Test
        void anonymous_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            Map<GameGraphQLDto, GameViewerRole> result =
                    contributor.viewerGameRole(List.of(game), anonymousPrincipal());

            assertThat(result).containsEntry(game, null);
        }

        @Test
        void nullPrincipal_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), null);

            assertThat(result).containsEntry(game, null);
        }

        @Test
        void nonLeagueGame_returnsSPECTATOR() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, null);

            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), principal());

            assertThat(result).containsEntry(game, GameViewerRole.SPECTATOR);
        }

        @Test
        void leagueAdmin_returnsADMIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of(ORG_ID));
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), principal());

            assertThat(result).containsEntry(game, GameViewerRole.ADMIN);
        }

        @Test
        void captain_returnsCAPTAIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            TeamInstance ti = new TeamInstance();
            ti.setId(TI_ID);
            ti.setSourceTeamId(TEAM_ID);
            com.wilton.playground.core.domain.Game coreGame = new com.wilton.playground.core.domain.Game();
            coreGame.setId(GAME_ID);
            ti.setGame(coreGame);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of(ti));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of(TEAM_ID));

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), principal());

            assertThat(result).containsEntry(game, GameViewerRole.CAPTAIN);
        }

        @Test
        void participant_returnsPARTICIPANT() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of(GAME_ID));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), principal());

            assertThat(result).containsEntry(game, GameViewerRole.PARTICIPANT);
        }

        @Test
        void spectator_default() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, GameViewerRole> result = contributor.viewerGameRole(List.of(game), principal());

            assertThat(result).containsEntry(game, GameViewerRole.SPECTATOR);
        }
    }

    @Nested
    class ViewerCanReportResult {

        @Test
        void anonymous_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);

            Map<GameGraphQLDto, Boolean> result =
                    contributor.viewerCanReportResult(List.of(game), anonymousPrincipal());

            assertThat(result).containsEntry(game, false);
        }

        @Test
        void nullPrincipal_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanReportResult(List.of(game), null);

            assertThat(result).containsEntry(game, false);
        }

        @Test
        void nonLeagueGame_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, null);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanReportResult(List.of(game), principal());

            assertThat(result).containsEntry(game, false);
        }

        @Test
        void leagueGame_callsCerbosWithCorrectAttrs_andReturnsTrue() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            League l = league(LEAGUE_ID, ORG_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(l));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.REPORT)))
                    .thenReturn(true);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanReportResult(List.of(game), principal());

            assertThat(result).containsEntry(game, true);

            ArgumentCaptor<PermissionResource> resourceCaptor = ArgumentCaptor.forClass(PermissionResource.class);
            verify(permissionContext).isAllowed(any(), resourceCaptor.capture(), eq(PlaygroundResourceAction.REPORT));
            PermissionResource captured = resourceCaptor.getValue();
            assertThat(captured.getKind()).isEqualTo("game_result");
            assertThat(captured.getId()).isEqualTo(GAME_ID.toString());
            assertThat(captured.getAttributes()).containsKey("leagueId");
            assertThat(captured.getAttributes()).containsKey("organizationId");
            assertThat(captured.getAttributes()).containsKey("leagueVisibility");
            assertThat(captured.getAttributes()).containsKey("teamIds");
        }

        @Test
        void cerbosReturnsFalse_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.REPORT)))
                    .thenReturn(false);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanReportResult(List.of(game), principal());

            assertThat(result).containsEntry(game, false);
        }
    }

    @Nested
    class ViewerCanConfirmResult {

        @Test
        void anonymous_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);

            Map<GameGraphQLDto, Boolean> result =
                    contributor.viewerCanConfirmResult(List.of(game), anonymousPrincipal());

            assertThat(result).containsEntry(game, false);
        }

        @Test
        void nullPrincipal_returnsFalse() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanConfirmResult(List.of(game), null);

            assertThat(result).containsEntry(game, false);
        }

        @Test
        void cerbosAllows_returnsTrue() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.CONFIRM)))
                    .thenReturn(true);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanConfirmResult(List.of(game), principal());

            assertThat(result).containsEntry(game, true);
        }
    }

    @Nested
    class ResultBatchMapping {

        @Test
        void returnsResultPerGame_nullWhenMissing() {
            Long gameId1 = 101L;
            Long gameId2 = 102L;
            GameGraphQLDto game1 = game(gameId1, GameStatus.COMPLETE, LEAGUE_ID);
            GameGraphQLDto game2 = game(gameId2, GameStatus.COMPLETE, LEAGUE_ID);

            GameResult result1 = confirmedResult(gameId1);
            GameResultGraphQLDto dto1 = new GameResultGraphQLDto(
                    gameId1, USER_ID, result1.getReportedAt(), USER_ID, result1.getConfirmedAt(), null);

            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(result1));
            when(conversionService.convert(result1, GameResultGraphQLDto.class)).thenReturn(dto1);

            Map<GameGraphQLDto, GameResultGraphQLDto> result = contributor.result(List.of(game1, game2));

            assertThat(result).containsEntry(game1, dto1);
            assertThat(result).containsEntry(game2, null);
        }
    }

    @Nested
    class ForfeitWinnerTeamInstance {

        @Test
        void nullForfeitWinner_returnsNullEntry() {
            GameResultGraphQLDto source = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, null);

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result =
                    contributor.forfeitWinnerTeamInstance(List.of(source));

            assertThat(result).containsEntry(source, null);
        }

        @Test
        void present_returnsConvertedDto() {
            GameResultGraphQLDto source = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, TI_ID);

            TeamInstance ti = new TeamInstance();
            ti.setId(TI_ID);
            ti.setName("Team A");
            TeamInstanceGraphQLDto tiDto = new TeamInstanceGraphQLDto();
            tiDto.setId(TI_ID);
            tiDto.setName("Team A");

            when(teamInstanceRepository.findAllById(Set.of(TI_ID))).thenReturn(List.of(ti));
            when(conversionService.convert(ti, TeamInstanceGraphQLDto.class)).thenReturn(tiDto);

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result =
                    contributor.forfeitWinnerTeamInstance(List.of(source));

            assertThat(result).containsEntry(source, tiDto);
        }
    }
}
