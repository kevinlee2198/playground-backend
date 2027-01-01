package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import com.wilton.playground.league.exception.BatchCapExceededException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class LeagueScheduleServiceImplTest {

    private static final Long CREATOR_ID = 7L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;
    private static final Long HOME_TEAM_ID = 50L;
    private static final Long AWAY_TEAM_ID = 51L;
    private static final Long GAME_ID = 300L;
    private static final LocalDateTime LOCAL_START = LocalDateTime.parse("2026-06-01T11:00");

    @Mock
    private ScheduledGameCreator scheduledGameCreator;

    private LeagueScheduleServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueScheduleServiceImpl(scheduledGameCreator);
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                CREATOR_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private Game game(Long id, Long leagueId, Long seasonId, GameStatus status) {
        Game g = new Game();
        g.setId(id);
        LeagueOfGame.setLeagueId(g, leagueId);
        g.setSeasonId(seasonId);
        g.setGameStatus(status);
        g.setSportType(SportType.BASKETBALL);
        g.setVisibility(GameVisibility.PUBLIC);
        return g;
    }

    private static CreateScheduledGameRequest anyRequest() {
        return new CreateScheduledGameRequest(
                SEASON_ID, HOME_TEAM_ID, AWAY_TEAM_ID, LOCAL_START, null, null, GameVisibility.PUBLIC, null);
    }

    @Nested
    class CreateScheduledGame {

        @Test
        void delegatesToCreator() {
            CreateScheduledGameRequest request = anyRequest();
            PlaygroundPrincipal principal = principal();
            Game created = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(request, principal)).thenReturn(created);

            Game result = service.createScheduledGame(request, principal);

            assertThat(result).isSameAs(created);
            verify(scheduledGameCreator).create(request, principal);
        }

        @Test
        void creatorFailure_propagates() {
            when(scheduledGameCreator.create(any(), any())).thenThrow(new SeasonNotFoundException(SEASON_ID));

            assertThatThrownBy(() -> service.createScheduledGame(anyRequest(), principal()))
                    .isInstanceOf(SeasonNotFoundException.class);
        }
    }

    @Nested
    class CreateScheduledGames {

        @Test
        void emptyBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(List.of(), principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void nullBatch_throwsBatchCapExceeded_withZeroCount() {
            assertThatThrownBy(() -> service.createScheduledGames(null, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isZero());
        }

        @Test
        void overCap_throwsBatchCapExceeded_with51Count() {
            List<CreateScheduledGameRequest> overCap = new ArrayList<>();
            for (int i = 0; i < 51; i++) {
                overCap.add(anyRequest());
            }
            assertThatThrownBy(() -> service.createScheduledGames(overCap, principal()))
                    .isInstanceOf(BatchCapExceededException.class)
                    .satisfies(ex -> assertThat(((BatchCapExceededException) ex).getSubmittedCount())
                            .isEqualTo(51));
        }

        @Test
        void happyPath_twoSuccessItemsInOrder() {
            Game game1 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 1, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(any(), any())).thenReturn(game1).thenReturn(game2);

            CreateScheduledGamesServiceResult result =
                    service.createScheduledGames(List.of(anyRequest(), anyRequest()), principal());

            assertThat(result.results()).hasSize(2);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Success s0 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(0);
            CreateScheduledGamesServiceResult.Item.Success s1 = (CreateScheduledGamesServiceResult.Item.Success)
                    result.results().get(1);
            assertThat(s0.rowIndex()).isZero();
            assertThat(s0.game().getId()).isEqualTo(GAME_ID);
            assertThat(s1.rowIndex()).isEqualTo(1);
            assertThat(s1.game().getId()).isEqualTo(GAME_ID + 1);
        }

        @Test
        void mixedSuccessAndFailure_middleRowFailureDoesNotLeakToSiblings() {
            Game game0 = game(GAME_ID, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            Game game2 = game(GAME_ID + 2, LEAGUE_ID, SEASON_ID, GameStatus.SCHEDULED);
            when(scheduledGameCreator.create(any(), any()))
                    .thenReturn(game0)
                    .thenThrow(new SeasonNotFoundException(SEASON_ID))
                    .thenReturn(game2);

            List<CreateScheduledGameRequest> requests = List.of(anyRequest(), anyRequest(), anyRequest());
            CreateScheduledGamesServiceResult result = service.createScheduledGames(requests, principal());

            assertThat(result.results()).hasSize(3);
            assertThat(result.results().get(0)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);
            assertThat(result.results().get(1)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Failure.class);
            assertThat(result.results().get(2)).isInstanceOf(CreateScheduledGamesServiceResult.Item.Success.class);

            CreateScheduledGamesServiceResult.Item.Failure failure = (CreateScheduledGamesServiceResult.Item.Failure)
                    result.results().get(1);
            assertThat(failure.rowIndex()).isEqualTo(1);
            assertThat(failure.error()).isInstanceOf(SeasonNotFoundException.class);
        }
    }
}
