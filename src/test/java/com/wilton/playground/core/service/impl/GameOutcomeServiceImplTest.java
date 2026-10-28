package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import com.wilton.playground.core.domain.sport.FootballTeamMetadata;
import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import com.wilton.playground.core.domain.sport.TennisTeamMetadata;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.sport.baseball.BaseballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballTeamMetadataRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameOutcomeServiceImplTest {

    private static final Long GAME_1 = 10L;
    private static final Long GAME_2 = 20L;

    private static final Long TI_1 = 100L;
    private static final Long TI_2 = 200L;
    private static final Long TI_3 = 300L;
    private static final Long TI_4 = 400L;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private BasketballTeamMetadataRepository basketballRepo;

    @Mock
    private FootballTeamMetadataRepository footballRepo;

    @Mock
    private BaseballTeamMetadataRepository baseballRepo;

    @Mock
    private TennisTeamMetadataRepository tennisRepo;

    @Mock
    private VolleyballTeamMetadataRepository volleyballRepo;

    @Mock
    private PickleballTeamMetadataRepository pickleballRepo;

    private GameOutcomeServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameOutcomeServiceImpl(
                gameRepository,
                teamInstanceRepository,
                basketballRepo,
                footballRepo,
                baseballRepo,
                tennisRepo,
                volleyballRepo,
                pickleballRepo);
    }

    private Game game(Long id, SportType sport) {
        Game g = new Game(id);
        g.setSportType(sport);
        return g;
    }

    private TeamInstance teamInstance(Long tiId, Game game) {
        TeamInstance ti = new TeamInstance();
        ti.setId(tiId);
        ti.setGame(game);
        return ti;
    }

    private BasketballTeamMetadata basketballMeta(Long tiId, int score) {
        BasketballTeamMetadata meta = new BasketballTeamMetadata();
        meta.setId(tiId);
        meta.setScore(score);
        return meta;
    }

    private FootballTeamMetadata footballMeta(Long tiId, int score) {
        FootballTeamMetadata meta = new FootballTeamMetadata();
        meta.setId(tiId);
        meta.setScore(score);
        return meta;
    }

    private BaseballTeamMetadata baseballMeta(Long tiId, int score) {
        BaseballTeamMetadata meta = new BaseballTeamMetadata();
        meta.setId(tiId);
        meta.setScore(score);
        return meta;
    }

    private TennisTeamMetadata tennisMeta(Long tiId, int setsWon) {
        TennisTeamMetadata meta = new TennisTeamMetadata();
        meta.setId(tiId);
        meta.setSetsWon(setsWon);
        return meta;
    }

    private VolleyballTeamMetadata volleyballMeta(Long tiId, int setsWon) {
        VolleyballTeamMetadata meta = new VolleyballTeamMetadata();
        meta.setId(tiId);
        meta.setSetsWon(setsWon);
        return meta;
    }

    private PickleballTeamMetadata pickleballMeta(Long tiId, int gamesWon) {
        PickleballTeamMetadata meta = new PickleballTeamMetadata();
        meta.setId(tiId);
        meta.setGamesWon(gamesWon);
        return meta;
    }

    @Nested
    class GetGameWinners {

        @Test
        void emptyInput_returnsEmptyMap() {
            Map<Long, Optional<Long>> result = service.getGameWinners(List.of());

            assertThat(result).isEmpty();
        }

        @Test
        void noGamesFound_returnsEmptyMap() {
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of());

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).isEmpty();
        }

        @Test
        void basketballHigherScoreWins() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 100), basketballMeta(TI_2, 80)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void basketballEqualScores_returnsEmpty() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 50), basketballMeta(TI_2, 50)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).isEmpty();
        }

        @Test
        void basketballOneTI_returnsEmpty() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1));
            when(basketballRepo.findAllById(Set.of(TI_1))).thenReturn(List.of(basketballMeta(TI_1, 90)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).isEmpty();
        }

        @Test
        void footballHigherScoreWins() {
            Game g = game(GAME_1, SportType.FOOTBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(footballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(footballMeta(TI_1, 21), footballMeta(TI_2, 14)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void baseballHigherScoreWins() {
            Game g = game(GAME_1, SportType.BASEBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(baseballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(baseballMeta(TI_1, 5), baseballMeta(TI_2, 3)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void tennisMoreSetsWonWins() {
            Game g = game(GAME_1, SportType.TENNIS);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(tennisRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(tennisMeta(TI_1, 2), tennisMeta(TI_2, 1)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void volleyballMoreSetsWonWins() {
            Game g = game(GAME_1, SportType.VOLLEYBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(volleyballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(volleyballMeta(TI_1, 3), volleyballMeta(TI_2, 1)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void pickleballMoreGamesWonWins() {
            Game g = game(GAME_1, SportType.PICKLEBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(pickleballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(pickleballMeta(TI_1, 2), pickleballMeta(TI_2, 1)));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
        }

        @Test
        void softballSport_returnsEmpty() {
            Game g = game(GAME_1, SportType.SOFTBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).isEmpty();
        }

        @Test
        void swimSport_returnsEmpty() {
            Game g = game(GAME_1, SportType.SWIM);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));

            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).isEmpty();
        }

        @Test
        void multipleGames_resolveIndependently() {
            // GAME_1: basketball, TI_1 wins. GAME_2: football, TI_4 wins.
            Game g1 = game(GAME_1, SportType.BASKETBALL);
            Game g2 = game(GAME_2, SportType.FOOTBALL);
            when(gameRepository.findAllById(Set.of(GAME_1, GAME_2))).thenReturn(List.of(g1, g2));
            TeamInstance ti1 = teamInstance(TI_1, g1);
            TeamInstance ti2 = teamInstance(TI_2, g1);
            TeamInstance ti3 = teamInstance(TI_3, g2);
            TeamInstance ti4 = teamInstance(TI_4, g2);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1, GAME_2)))
                    .thenReturn(List.of(ti1, ti2, ti3, ti4));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 110), basketballMeta(TI_2, 95)));
            when(footballRepo.findAllById(Set.of(TI_3, TI_4)))
                    .thenReturn(List.of(footballMeta(TI_3, 17), footballMeta(TI_4, 28)));

            Map<Long, Optional<Long>> result = service.getGameWinners(Set.of(GAME_1, GAME_2));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_1);
            assertThat(result).containsKey(GAME_2);
            assertThat(result.get(GAME_2)).contains(TI_4);
        }

        @Test
        void nullIdOnMetadata_skipsRow() {
            // A metadata row with a null id should be skipped — the other TI still resolves.
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));

            // Concrete instance with id left as null — collectScores skips it
            BasketballTeamMetadata metaWithNullId = new BasketballTeamMetadata();
            metaWithNullId.setScore(999);
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(metaWithNullId, basketballMeta(TI_2, 80)));

            // TI_1 score defaults to 0 (not in map), TI_2 = 80 → TI_2 wins
            Map<Long, Optional<Long>> result = service.getGameWinners(List.of(GAME_1));

            assertThat(result).containsKey(GAME_1);
            assertThat(result.get(GAME_1)).contains(TI_2);
        }
    }

    @Nested
    class GetTeamScores {

        @Test
        void missingGame_returnsEmpty() {
            when(gameRepository.findById(GAME_1)).thenReturn(Optional.empty());

            assertThat(service.getTeamScores(GAME_1)).isEmpty();
        }

        @Test
        void basketball_returnsAggregateScoreByTeamInstance() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findById(GAME_1)).thenReturn(Optional.of(g));
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1)))
                    .thenReturn(List.of(teamInstance(TI_1, g), teamInstance(TI_2, g)));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 100), basketballMeta(TI_2, 80)));

            assertThat(service.getTeamScores(GAME_1)).containsExactlyInAnyOrderEntriesOf(Map.of(TI_1, 100, TI_2, 80));
        }

        @Test
        void tennis_usesSetsWon() {
            Game g = game(GAME_1, SportType.TENNIS);
            when(gameRepository.findById(GAME_1)).thenReturn(Optional.of(g));
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1)))
                    .thenReturn(List.of(teamInstance(TI_1, g), teamInstance(TI_2, g)));
            when(tennisRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(tennisMeta(TI_1, 2), tennisMeta(TI_2, 1)));

            assertThat(service.getTeamScores(GAME_1)).containsExactlyInAnyOrderEntriesOf(Map.of(TI_1, 2, TI_2, 1));
        }

        @Test
        void sportWithoutTeamMetadata_defaultsEveryTeamInstanceToZero() {
            Game g = game(GAME_1, SportType.SWIM);
            when(gameRepository.findById(GAME_1)).thenReturn(Optional.of(g));
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(teamInstance(TI_1, g)));

            assertThat(service.getTeamScores(GAME_1)).containsExactlyInAnyOrderEntriesOf(Map.of(TI_1, 0));
        }

        @Test
        void teamInstanceWithoutMetadataRow_defaultsToZero() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findById(GAME_1)).thenReturn(Optional.of(g));
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1)))
                    .thenReturn(List.of(teamInstance(TI_1, g), teamInstance(TI_2, g)));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2))).thenReturn(List.of(basketballMeta(TI_1, 9)));

            assertThat(service.getTeamScores(GAME_1)).containsExactlyInAnyOrderEntriesOf(Map.of(TI_1, 9, TI_2, 0));
        }
    }

    @Nested
    class GetGameWinner {

        @Test
        void delegatesToGetGameWinners_returnsWinner() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 75), basketballMeta(TI_2, 60)));

            Optional<Long> result = service.getGameWinner(GAME_1);

            assertThat(result).contains(TI_1);
        }

        @Test
        void delegatesToGetGameWinners_returnsEmptyWhenNoWinner() {
            Game g = game(GAME_1, SportType.BASKETBALL);
            when(gameRepository.findAllById(List.of(GAME_1))).thenReturn(List.of(g));
            TeamInstance ti1 = teamInstance(TI_1, g);
            TeamInstance ti2 = teamInstance(TI_2, g);
            when(teamInstanceRepository.findByGame_IdIn(Set.of(GAME_1))).thenReturn(List.of(ti1, ti2));
            when(basketballRepo.findAllById(Set.of(TI_1, TI_2)))
                    .thenReturn(List.of(basketballMeta(TI_1, 55), basketballMeta(TI_2, 55)));

            Optional<Long> result = service.getGameWinner(GAME_1);

            assertThat(result).isEmpty();
        }
    }
}
