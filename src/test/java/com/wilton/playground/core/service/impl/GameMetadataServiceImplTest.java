package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.shared.SportType.BASEBALL;
import static com.wilton.playground.common.shared.SportType.BASKETBALL;
import static com.wilton.playground.common.shared.SportType.FOOTBALL;
import static com.wilton.playground.common.shared.SportType.PICKLEBALL;
import static com.wilton.playground.common.shared.SportType.SOCCER;
import static com.wilton.playground.common.shared.SportType.TENNIS;
import static com.wilton.playground.common.shared.SportType.VOLLEYBALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.when;
import static org.springframework.graphql.data.ArgumentValue.ofNullable;
import static org.springframework.graphql.data.ArgumentValue.omitted;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.SoccerFormat;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.soccer.SoccerGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameMetadataServiceImplTest {

    @Mock
    private BaseballGameMetadataRepository baseballGameMetadataRepository;

    @Mock
    private BasketballGameMetadataRepository basketballGameMetadataRepository;

    @Mock
    private TennisGameMetadataRepository tennisGameMetadataRepository;

    @Mock
    private FootballGameMetadataRepository footballGameMetadataRepository;

    @Mock
    private PickleballGameMetadataRepository pickleballGameMetadataRepository;

    @Mock
    private VolleyballGameMetadataRepository volleyballGameMetadataRepository;

    @Mock
    private SoccerGameMetadataRepository soccerGameMetadataRepository;

    private final Game game = new Game();
    private GameMetadataServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        game.setId(1L);
        service = new GameMetadataServiceImpl(
                baseballGameMetadataRepository,
                basketballGameMetadataRepository,
                tennisGameMetadataRepository,
                footballGameMetadataRepository,
                pickleballGameMetadataRepository,
                volleyballGameMetadataRepository,
                soccerGameMetadataRepository);
    }

    @Nested
    class UpdateGameMetadata {

        private static GameMetadataUpdate[] everySetting() {
            return new GameMetadataUpdate[] {
                new GameMetadataUpdate.Baseball(ofNullable(7)),
                new GameMetadataUpdate.Basketball(ofNullable(4)),
                new GameMetadataUpdate.Football(ofNullable(4)),
                new GameMetadataUpdate.Tennis(ofNullable(3), omitted()),
                new GameMetadataUpdate.Tennis(omitted(), ofNullable(true)),
                new GameMetadataUpdate.Pickleball(ofNullable(3), omitted(), omitted(), omitted()),
                new GameMetadataUpdate.Pickleball(omitted(), ofNullable(11), omitted(), omitted()),
                new GameMetadataUpdate.Pickleball(omitted(), omitted(), ofNullable(true), omitted()),
                new GameMetadataUpdate.Pickleball(
                        omitted(), omitted(), omitted(), ofNullable(PickleballScoringType.RALLY)),
                new GameMetadataUpdate.Volleyball(ofNullable(5), omitted(), omitted(), omitted()),
                new GameMetadataUpdate.Volleyball(omitted(), ofNullable(25), omitted(), omitted()),
                new GameMetadataUpdate.Volleyball(omitted(), omitted(), ofNullable(15), omitted()),
                new GameMetadataUpdate.Volleyball(omitted(), omitted(), omitted(), ofNullable(true)),
                new GameMetadataUpdate.Soccer(ofNullable(2), omitted()),
                new GameMetadataUpdate.Soccer(omitted(), ofNullable(25))
            };
        }

        private static Arguments[] everySettingThatCanBeCleared() {
            return new Arguments[] {
                arguments(BASEBALL, "innings", new GameMetadataUpdate.Baseball(ofNullable(null))),
                arguments(BASKETBALL, "periods", new GameMetadataUpdate.Basketball(ofNullable(null))),
                arguments(FOOTBALL, "periods", new GameMetadataUpdate.Football(ofNullable(null))),
                arguments(TENNIS, "bestOf", new GameMetadataUpdate.Tennis(ofNullable(null), omitted())),
                arguments(TENNIS, "tiebreakFinalSet", new GameMetadataUpdate.Tennis(omitted(), ofNullable(null))),
                arguments(
                        PICKLEBALL,
                        "bestOf",
                        new GameMetadataUpdate.Pickleball(ofNullable(null), omitted(), omitted(), omitted())),
                arguments(
                        PICKLEBALL,
                        "pointsPerGame",
                        new GameMetadataUpdate.Pickleball(omitted(), ofNullable(null), omitted(), omitted())),
                arguments(
                        PICKLEBALL,
                        "winByTwo",
                        new GameMetadataUpdate.Pickleball(omitted(), omitted(), ofNullable(null), omitted())),
                arguments(
                        PICKLEBALL,
                        "scoringType",
                        new GameMetadataUpdate.Pickleball(omitted(), omitted(), omitted(), ofNullable(null))),
                arguments(
                        VOLLEYBALL,
                        "bestOf",
                        new GameMetadataUpdate.Volleyball(ofNullable(null), omitted(), omitted(), omitted())),
                arguments(
                        VOLLEYBALL,
                        "pointsPerSet",
                        new GameMetadataUpdate.Volleyball(omitted(), ofNullable(null), omitted(), omitted())),
                arguments(
                        VOLLEYBALL,
                        "pointsPerFinalSet",
                        new GameMetadataUpdate.Volleyball(omitted(), omitted(), ofNullable(null), omitted())),
                arguments(
                        VOLLEYBALL,
                        "winByTwo",
                        new GameMetadataUpdate.Volleyball(omitted(), omitted(), omitted(), ofNullable(null))),
                arguments(SOCCER, "periods", new GameMetadataUpdate.Soccer(ofNullable(null), omitted())),
                arguments(SOCCER, "minutesPerPeriod", new GameMetadataUpdate.Soccer(omitted(), ofNullable(null)))
            };
        }

        @BeforeEach
        void storeEmptySettings() {
            when(baseballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new BaseballGameMetadata()));
            when(basketballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new BasketballGameMetadata()));
            when(tennisGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new TennisGameMetadata()));
            when(footballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new FootballGameMetadata()));
            when(pickleballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new PickleballGameMetadata()));
            when(volleyballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new VolleyballGameMetadata()));
            when(soccerGameMetadataRepository.findById(1L)).thenReturn(Optional.of(new SoccerGameMetadata()));
        }

        @ParameterizedTest
        @MethodSource("everySetting")
        void aNewValueIsAChange_andTheSameValueAgainIsNot(GameMetadataUpdate update) {
            assertThat(service.updateGameMetadata(game, update)).isTrue();
            assertThat(service.updateGameMetadata(game, update)).isFalse();
        }

        @ParameterizedTest
        @MethodSource("everySettingThatCanBeCleared")
        void nullClearsASetting_andAnOmittedOneStays(SportType sport, String setting, GameMetadataUpdate update) {
            game.setSportType(sport);
            storeEverySetting();
            GameMetadataEntity updated = service.getGameMetadata(game);

            assertThat(service.updateGameMetadata(game, update)).isTrue();
            assertThat(service.updateGameMetadata(game, update)).isFalse();

            storeEverySetting();
            GameMetadataEntity untouched = service.getGameMetadata(game);
            assertThat(updated)
                    .hasFieldOrPropertyWithValue(setting, null)
                    .usingRecursiveComparison()
                    .ignoringFields(setting, "createdDate", "lastModifiedDate")
                    .isEqualTo(untouched);
        }

        private void storeEverySetting() {
            BaseballGameMetadata baseball = new BaseballGameMetadata();
            baseball.setInnings(9);
            when(baseballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(baseball));

            BasketballGameMetadata basketball = new BasketballGameMetadata();
            basketball.setFormat(BasketballFormat.FIVE_ON_FIVE);
            basketball.setPeriods(4);
            when(basketballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(basketball));

            FootballGameMetadata football = new FootballGameMetadata();
            football.setFormat(FootballFormat.FLAG_FOOTBALL);
            football.setPeriods(2);
            when(footballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(football));

            TennisGameMetadata tennis = new TennisGameMetadata();
            tennis.setFormat(TennisFormat.SINGLES);
            tennis.setBestOf(3);
            tennis.setTiebreakFinalSet(true);
            when(tennisGameMetadataRepository.findById(1L)).thenReturn(Optional.of(tennis));

            PickleballGameMetadata pickleball = new PickleballGameMetadata();
            pickleball.setFormat(PickleballFormat.DOUBLES);
            pickleball.setBestOf(3);
            pickleball.setPointsPerGame(11);
            pickleball.setWinByTwo(true);
            pickleball.setScoringType(PickleballScoringType.RALLY);
            when(pickleballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(pickleball));

            VolleyballGameMetadata volleyball = new VolleyballGameMetadata();
            volleyball.setFormat(VolleyballFormat.BEACH);
            volleyball.setBestOf(5);
            volleyball.setPointsPerSet(25);
            volleyball.setPointsPerFinalSet(15);
            volleyball.setWinByTwo(true);
            when(volleyballGameMetadataRepository.findById(1L)).thenReturn(Optional.of(volleyball));

            SoccerGameMetadata soccer = new SoccerGameMetadata();
            soccer.setFormat(SoccerFormat.SEVEN_ON_SEVEN);
            soccer.setPeriods(2);
            soccer.setMinutesPerPeriod(25);
            when(soccerGameMetadataRepository.findById(1L)).thenReturn(Optional.of(soccer));
        }

        @Test
        void severalNewValues_areAllSet() {
            TennisGameMetadata tennis = new TennisGameMetadata();
            when(tennisGameMetadataRepository.findById(1L)).thenReturn(Optional.of(tennis));

            assertThat(service.updateGameMetadata(
                            game, new GameMetadataUpdate.Tennis(ofNullable(5), ofNullable(false))))
                    .isTrue();

            assertThat(tennis.getBestOf()).isEqualTo(5);
            assertThat(tennis.getTiebreakFinalSet()).isFalse();
        }
    }
}
