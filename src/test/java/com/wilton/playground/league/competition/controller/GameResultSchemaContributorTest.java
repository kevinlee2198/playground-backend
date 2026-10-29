package com.wilton.playground.league.competition.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.league.competition.controller.dto.GameResultGraphQLDto;
import com.wilton.playground.league.competition.domain.GameOutcome;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueGameRole;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueService;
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
    private LeagueService leagueService;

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
                leagueService,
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

    /** A TeamInstance in {@code GAME_ID} sourced from league team {@code TEAM_ID}. */
    private static TeamInstance sourceTeamInstance() {
        TeamInstance ti = new TeamInstance();
        ti.setId(TI_ID);
        ti.setSourceTeamId(TEAM_ID);
        Game coreGame = new Game();
        coreGame.setId(GAME_ID);
        ti.setGame(coreGame);
        return ti;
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

        @BeforeEach
        void leagueReadable() {
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of(LEAGUE_ID));
        }

        @Test
        void unreadableLeague_unconfirmedResult_returnsSCORE_ENTEREDAsForNonLeagueGame() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(unconfirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(GAME_ID, Optional.of(TI_ID)));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), null);

            assertThat(result).containsEntry(game, GameOutcome.SCORE_ENTERED);
        }

        @Test
        void unreadableLeague_confirmedResult_returnsNOT_REPORTEDWhenNoScores() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(confirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.NOT_REPORTED);
        }

        @Test
        void unreadableLeague_forfeitStillComesFromStatus() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.FORFEITED, LEAGUE_ID);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            assertThat(contributor.outcome(List.of(game), principal())).containsEntry(game, GameOutcome.FORFEITED);
        }

        @Test
        void mixedBatch_asksReadableLeagueIdsOnce_andLoadsRowsOnlyForReadableGames() {
            Long otherGameId = 101L;
            Long otherLeagueId = 201L;
            GameGraphQLDto readable = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            GameGraphQLDto hidden = game(otherGameId, GameStatus.COMPLETE, otherLeagueId);
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID, otherLeagueId)), any()))
                    .thenReturn(Set.of(LEAGUE_ID));
            when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(unconfirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(otherGameId, Optional.of(TI_ID)));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(readable, hidden), principal());

            assertThat(result)
                    .containsEntry(readable, GameOutcome.REPORTED_AWAITING_CONFIRM)
                    .containsEntry(hidden, GameOutcome.SCORE_ENTERED);
            verify(leagueService).readableLeagueIds(any(), any());
        }

        @Test
        void forfeit_returnsFORFEITED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.FORFEITED, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.FORFEITED);
        }

        @Test
        void cancelled_returnsCANCELLED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.CANCELLED, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.CANCELLED);
        }

        @Test
        void noResult_noScores_returnsNOT_REPORTED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(GAME_ID, Optional.empty()));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.NOT_REPORTED);
        }

        @Test
        void noResult_scoresEntered_returnsSCORE_ENTERED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of());
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of(GAME_ID, Optional.of(TI_ID)));

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.SCORE_ENTERED);
        }

        @Test
        void unconfirmedResult_returnsREPORTED_AWAITING_CONFIRM() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(unconfirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.REPORTED_AWAITING_CONFIRM);
        }

        @Test
        void confirmedResult_returnsCONFIRMED() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(confirmedResult(GAME_ID)));
            when(gameOutcomeService.getGameWinners(any())).thenReturn(Map.of());

            Map<GameGraphQLDto, GameOutcome> result = contributor.outcome(List.of(game), principal());

            assertThat(result).containsEntry(game, GameOutcome.CONFIRMED);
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
    class ViewerLeagueRole {

        @Test
        void anonymous_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            Map<GameGraphQLDto, LeagueGameRole> result =
                    contributor.viewerLeagueRole(List.of(game), anonymousPrincipal());

            assertThat(result).containsEntry(game, null);
            verifyNoInteractions(leagueService);
        }

        @Test
        void nullPrincipal_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), null);

            assertThat(result).containsEntry(game, null);
            verifyNoInteractions(leagueService);
        }

        @Test
        void nonLeagueGame_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, null);

            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, null);
        }

        @Test
        void unreadableLeague_returnsNull_evenForRosteredCaptainWithMembership() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of(sourceTeamInstance()));
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of());
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of(GAME_ID));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.MEMBER));
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of(TEAM_ID));

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, null);
        }

        @Test
        void orgAdmin_returnsADMIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of(ORG_ID));
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, LeagueGameRole.ADMIN);
        }

        @Test
        void leagueAdmin_returnsADMIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.ADMIN));
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, LeagueGameRole.ADMIN);
        }

        @Test
        void captain_returnsCAPTAIN() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of(sourceTeamInstance()));
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.MEMBER));
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of(TEAM_ID));

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, LeagueGameRole.CAPTAIN);
        }

        @Test
        void participant_returnsPARTICIPANT() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of(GAME_ID));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.MEMBER));
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, LeagueGameRole.PARTICIPANT);
        }

        @Test
        void rosteredWithoutActiveMembership_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of(sourceTeamInstance()));
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of(GAME_ID));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of(TEAM_ID));

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, null);
        }

        @Test
        void memberWithNoRelationshipToGame_returnsNull() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.SCHEDULED, LEAGUE_ID);

            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(LEAGUE_ID, ORG_ID)));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID)), any())).thenReturn(Set.of(LEAGUE_ID));
            when(teamInstanceRepository.findGameIdsWhereUserIsRosterMember(any(), eq(USER_ID)))
                    .thenReturn(Set.of());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.MEMBER));
            when(principalAttributes.loadCaptainOfLeagueTeamIds(USER_ID)).thenReturn(Set.of());

            Map<GameGraphQLDto, LeagueGameRole> result = contributor.viewerLeagueRole(List.of(game), principal());

            assertThat(result).containsEntry(game, null);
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
        void leagueGame_delegatesResourceToPermissionContext_andReturnsCerbosVerdict() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            League l = league(LEAGUE_ID, ORG_ID);
            // Resource construction now lives in LeaguePermissionContext.gameResultResource (covered by
            // LeaguePermissionContextTest); here we only verify the contributor delegates and forwards
            // the resulting resource into the Cerbos check.
            PermissionResource resource = PermissionResource.builder()
                    .kind("game_result")
                    .id(GAME_ID.toString())
                    .build();

            when(leagueRepository.findAllById(any())).thenReturn(List.of(l));
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(permissionContext.gameResultResource(eq(GAME_ID), any(), any()))
                    .thenReturn(resource);
            when(permissionContext.isAllowed(any(), eq(resource), eq(PlaygroundResourceAction.REPORT)))
                    .thenReturn(true);

            Map<GameGraphQLDto, Boolean> result = contributor.viewerCanReportResult(List.of(game), principal());

            assertThat(result).containsEntry(game, true);
            verify(permissionContext).isAllowed(any(), eq(resource), eq(PlaygroundResourceAction.REPORT));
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

            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of(LEAGUE_ID));
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(List.of(result1));
            when(conversionService.convert(result1, GameResultGraphQLDto.class)).thenReturn(dto1);

            Map<GameGraphQLDto, GameResultGraphQLDto> result = contributor.result(List.of(game1, game2), principal());

            assertThat(result).containsEntry(game1, dto1);
            assertThat(result).containsEntry(game2, null);
        }

        @Test
        void unreadableLeague_returnsNull_andNeverLoadsRows() {
            GameGraphQLDto game = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());

            Map<GameGraphQLDto, GameResultGraphQLDto> result = contributor.result(List.of(game), null);

            assertThat(result).containsEntry(game, null);
            verifyNoInteractions(gameResultRepository);
        }

        @Test
        void mixedBatch_onlyReadableLeagueGameKeepsResult() {
            Long hiddenGameId = 101L;
            Long hiddenLeagueId = 201L;
            GameGraphQLDto readable = game(GAME_ID, GameStatus.COMPLETE, LEAGUE_ID);
            GameGraphQLDto hidden = game(hiddenGameId, GameStatus.COMPLETE, hiddenLeagueId);
            GameResult row = confirmedResult(GAME_ID);
            GameResultGraphQLDto dto = new GameResultGraphQLDto(
                    GAME_ID, USER_ID, row.getReportedAt(), USER_ID, row.getConfirmedAt(), null);
            when(leagueService.readableLeagueIds(eq(Set.of(LEAGUE_ID, hiddenLeagueId)), any()))
                    .thenReturn(Set.of(LEAGUE_ID));
            when(gameResultRepository.findAllByIdIn(Set.of(GAME_ID))).thenReturn(List.of(row));
            when(conversionService.convert(row, GameResultGraphQLDto.class)).thenReturn(dto);

            Map<GameGraphQLDto, GameResultGraphQLDto> result =
                    contributor.result(List.of(readable, hidden), principal());

            assertThat(result).containsEntry(readable, dto).containsEntry(hidden, null);
            verify(leagueService).readableLeagueIds(any(), any());
        }
    }

    @Nested
    class WinnerTeamInstance {

        private static final Long OTHER_GAME_ID = 101L;
        private static final Long OTHER_TI_ID = 501L;

        private TeamInstanceGraphQLDto stubTeamInstance(Long id) {
            TeamInstance ti = new TeamInstance();
            ti.setId(id);
            ti.setName("Team " + id);
            TeamInstanceGraphQLDto tiDto = new TeamInstanceGraphQLDto();
            tiDto.setId(id);
            tiDto.setName("Team " + id);
            when(conversionService.convert(ti, TeamInstanceGraphQLDto.class)).thenReturn(tiDto);
            when(teamInstanceRepository.findAllById(Set.of(id))).thenReturn(List.of(ti));
            return tiDto;
        }

        @Test
        void tiedScores_returnsNullEntry() {
            GameResultGraphQLDto source = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, null);
            when(gameOutcomeService.getGameWinners(Set.of(GAME_ID))).thenReturn(Map.of(GAME_ID, Optional.empty()));

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result = contributor.winnerTeamInstance(List.of(source));

            assertThat(result).containsEntry(source, null);
        }

        @Test
        void forfeitWinner_isTheStoredColumn_andScoresAreNotConsulted() {
            GameResultGraphQLDto source = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, TI_ID);
            TeamInstanceGraphQLDto tiDto = stubTeamInstance(TI_ID);

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result = contributor.winnerTeamInstance(List.of(source));

            assertThat(result).containsEntry(source, tiDto);
            verifyNoInteractions(gameOutcomeService);
        }

        @Test
        void nonForfeit_isDerivedFromCurrentScores() {
            GameResultGraphQLDto source = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, null);
            TeamInstanceGraphQLDto tiDto = stubTeamInstance(TI_ID);
            when(gameOutcomeService.getGameWinners(Set.of(GAME_ID))).thenReturn(Map.of(GAME_ID, Optional.of(TI_ID)));

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result = contributor.winnerTeamInstance(List.of(source));

            assertThat(result).containsEntry(source, tiDto);
        }

        @Test
        void mixedBatch_derivesOnlyNonForfeitRows_andLoadsTeamInstancesOnce() {
            GameResultGraphQLDto forfeit = new GameResultGraphQLDto(GAME_ID, USER_ID, Instant.now(), null, null, TI_ID);
            GameResultGraphQLDto scored =
                    new GameResultGraphQLDto(OTHER_GAME_ID, USER_ID, Instant.now(), null, null, null);
            when(gameOutcomeService.getGameWinners(Set.of(OTHER_GAME_ID)))
                    .thenReturn(Map.of(OTHER_GAME_ID, Optional.of(OTHER_TI_ID)));
            TeamInstance forfeitTi = new TeamInstance();
            forfeitTi.setId(TI_ID);
            TeamInstance scoredTi = new TeamInstance();
            scoredTi.setId(OTHER_TI_ID);
            TeamInstanceGraphQLDto forfeitDto = new TeamInstanceGraphQLDto();
            TeamInstanceGraphQLDto scoredDto = new TeamInstanceGraphQLDto();
            when(teamInstanceRepository.findAllById(Set.of(TI_ID, OTHER_TI_ID)))
                    .thenReturn(List.of(forfeitTi, scoredTi));
            when(conversionService.convert(forfeitTi, TeamInstanceGraphQLDto.class))
                    .thenReturn(forfeitDto);
            when(conversionService.convert(scoredTi, TeamInstanceGraphQLDto.class))
                    .thenReturn(scoredDto);

            Map<GameResultGraphQLDto, TeamInstanceGraphQLDto> result =
                    contributor.winnerTeamInstance(List.of(forfeit, scored));

            assertThat(result).containsEntry(forfeit, forfeitDto).containsEntry(scored, scoredDto);
            verify(teamInstanceRepository).findAllById(any());
        }
    }

    // GameResultGraphQLDto is keyed in @BatchMapping maps; value equality would let the DataLoader cache serve a
    // stale winner across gameEvents pushes (design O6).
    @Nested
    class DtoIdentity {

        @Test
        void equalFieldValues_areDistinctKeys_soBatchMappingsAreNotCachedAcrossPushes() {
            Instant reportedAt = Instant.parse("2026-01-01T12:00:00Z");
            GameResultGraphQLDto first = new GameResultGraphQLDto(GAME_ID, USER_ID, reportedAt, null, null, null);
            GameResultGraphQLDto second = new GameResultGraphQLDto(GAME_ID, USER_ID, reportedAt, null, null, null);

            assertThat(first).isNotEqualTo(second);
            assertThat(Map.of(first, 1, second, 2)).hasSize(2);
        }
    }
}
