package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
                volleyballGameMetadataRepository);
    }

    @Nested
    class UpdateGameMetadata {

        private static GameMetadataRequest[] everySetting() {
            return new GameMetadataRequest[] {
                new BaseballGameMetadataRequest(7),
                new BasketballGameMetadataRequest(null, 4),
                new FootballGameMetadataRequest(null, 4),
                new TennisGameMetadataRequest(null, 3, null),
                new TennisGameMetadataRequest(null, null, true),
                new PickleballGameMetadataRequest(null, 3, null, null, null),
                new PickleballGameMetadataRequest(null, null, 11, null, null),
                new PickleballGameMetadataRequest(null, null, null, true, null),
                new PickleballGameMetadataRequest(null, null, null, null, PickleballScoringType.values()[0]),
                new VolleyballGameMetadataRequest(null, 5, null, null, null),
                new VolleyballGameMetadataRequest(null, null, 25, null, null),
                new VolleyballGameMetadataRequest(null, null, null, 15, null),
                new VolleyballGameMetadataRequest(null, null, null, null, true)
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
        }

        @ParameterizedTest
        @MethodSource("everySetting")
        void aNewValueIsAChange_andTheSameValueAgainIsNot(GameMetadataRequest request) {
            assertThat(service.updateGameMetadata(game, request)).isTrue();
            assertThat(service.updateGameMetadata(game, request)).isFalse();
        }

        @Test
        void severalNewValues_areAllSet() {
            TennisGameMetadata tennis = new TennisGameMetadata();
            when(tennisGameMetadataRepository.findById(1L)).thenReturn(Optional.of(tennis));

            assertThat(service.updateGameMetadata(game, new TennisGameMetadataRequest(null, 5, false)))
                    .isTrue();

            assertThat(tennis.getBestOf()).isEqualTo(5);
            assertThat(tennis.getTiebreakFinalSet()).isFalse();
        }

        @Test
        void aFormatAlone_isNoChange_becauseAFormatIsNeverUpdated() {
            assertThat(service.updateGameMetadata(
                            game, new BasketballGameMetadataRequest(BasketballFormat.values()[0], null)))
                    .isFalse();
            assertThat(service.updateGameMetadata(
                            game, new FootballGameMetadataRequest(FootballFormat.values()[0], null)))
                    .isFalse();
            assertThat(service.updateGameMetadata(
                            game, new TennisGameMetadataRequest(TennisFormat.values()[0], null, null)))
                    .isFalse();
            assertThat(service.updateGameMetadata(
                            game,
                            new PickleballGameMetadataRequest(PickleballFormat.values()[0], null, null, null, null)))
                    .isFalse();
            assertThat(service.updateGameMetadata(
                            game,
                            new VolleyballGameMetadataRequest(VolleyballFormat.values()[0], null, null, null, null)))
                    .isFalse();
        }
    }
}
