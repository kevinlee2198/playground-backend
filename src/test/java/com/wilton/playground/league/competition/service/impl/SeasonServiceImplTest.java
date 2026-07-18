package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class SeasonServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long ORG_ID = 42L;
    private static final Long LEAGUE_ID = 100L;
    private static final Long SEASON_ID = 10L;

    @Mock
    private SeasonRepository seasonRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private SeasonServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new SeasonServiceImpl(
                seasonRepository, leagueRepository, gameRepository, permissionContext, eventPublisher);
    }

    @Nested
    class FindGamesForSeason {

        @Test
        void readDenied_returnsEmptyWindowAndSkipsGameRepository() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LeagueVisibility.UNLISTED)));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(false);

            Window<Game> result = service.findGamesForSeason(SEASON_ID, LEAGUE_ID, null, scrollable(), principal());

            assertThat(result.isEmpty()).isTrue();
            verifyNoInteractions(gameRepository);
        }

        @Test
        void readAllowed_noStatusFilter_delegatesToFindBySeasonId() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(true);
            Window<Game> games = Window.from(List.of(game(1L)), _ -> ScrollPosition.keyset(), false);
            when(gameRepository.findBySeasonId(eq(SEASON_ID), any(), any(), any()))
                    .thenReturn(games);

            Window<Game> result = service.findGamesForSeason(SEASON_ID, LEAGUE_ID, null, scrollable(), principal());

            assertThat(result.getContent()).hasSize(1);
            verify(gameRepository).findBySeasonId(eq(SEASON_ID), any(), any(), any());
            verify(gameRepository, never()).findBySeasonIdAndGameStatus(any(), any(), any(), any(), any());
        }

        @Test
        void readAllowed_withStatusFilter_delegatesToFindBySeasonIdAndStatus() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league(LeagueVisibility.PUBLIC)));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenReturn(true);
            Window<Game> games = Window.from(List.of(game(1L)), _ -> ScrollPosition.keyset(), false);
            when(gameRepository.findBySeasonIdAndGameStatus(
                            eq(SEASON_ID), eq(GameStatus.SCHEDULED), any(), any(), any()))
                    .thenReturn(games);

            Window<Game> result =
                    service.findGamesForSeason(SEASON_ID, LEAGUE_ID, GameStatus.SCHEDULED, scrollable(), principal());

            assertThat(result.getContent()).hasSize(1);
            verify(gameRepository)
                    .findBySeasonIdAndGameStatus(eq(SEASON_ID), eq(GameStatus.SCHEDULED), any(), any(), any());
            verify(gameRepository, never()).findBySeasonId(any(), any(), any(), any());
        }

        @Test
        void leagueNotFound_throws() {
            when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findGamesForSeason(SEASON_ID, LEAGUE_ID, null, scrollable(), principal()))
                    .isInstanceOf(LeagueNotFoundException.class);
            verifyNoInteractions(gameRepository);
        }
    }

    private static Scrollable scrollable() {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(20), Sort.by("id"));
    }

    private League league(LeagueVisibility visibility) {
        League l = new League();
        l.setId(LEAGUE_ID);
        l.setOrganizationId(ORG_ID);
        l.setSlug("league-" + LEAGUE_ID);
        l.setName("League " + LEAGUE_ID);
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(visibility);
        l.setTimezone("UTC");
        l.setCreatedByUserId(1L);
        return l;
    }

    private static Game game(Long id) {
        Game g = new Game();
        g.setId(id);
        g.setSeasonId(SEASON_ID);
        g.setLeagueId(LEAGUE_ID);
        return g;
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                USER_ID,
                "user7",
                "u7@example.com",
                "First",
                "Last",
                "User 7",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }
}
